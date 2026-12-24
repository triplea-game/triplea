package games.strategy.triplea.odds.calculator.context.reference;

import games.strategy.triplea.odds.calculator.context.model.CombatProfile;
import games.strategy.triplea.odds.calculator.context.model.Force;
import games.strategy.triplea.odds.calculator.context.model.Lifecycle;
import games.strategy.triplea.odds.calculator.context.model.ProfileStats;
import games.strategy.triplea.odds.calculator.context.model.Side;
import games.strategy.triplea.odds.calculator.context.model.UnitTypeId;
import games.strategy.triplea.odds.calculator.context.seam.CasualtyOrder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Order-of-losses preference, falling back to the engine default order when the OOL runs out. */
public class OolCasualtyOrder implements CasualtyOrder {

  // Per type, the places its units take in the order of losses, lowest first.
  private final Map<UnitTypeId, List<Integer>> positions = new HashMap<>();
  private final Map<UnitTypeId, Integer> unlisted;

  /** An order that lists every unit of each type it names. */
  public OolCasualtyOrder(final List<UnitTypeId> orderedLosses) {
    this(orderedLosses, Map.of());
  }

  /**
   * @param orderedLosses the type of each unit in the order it is lost, one entry per unit
   * @param unlisted how many units of a listed type the order leaves out; they are lost by the
   *     default order, after the listed ones
   */
  public OolCasualtyOrder(
      final List<UnitTypeId> orderedLosses, final Map<UnitTypeId, Integer> unlisted) {
    for (int i = 0; i < orderedLosses.size(); i++) {
      positions.computeIfAbsent(orderedLosses.get(i), type -> new ArrayList<>()).add(i);
    }
    this.unlisted = Map.copyOf(unlisted);
  }

  @Override
  public CombatProfile next(
      final Set<CombatProfile> eligible,
      final Force force,
      final ProfileStats stats,
      final Side side) {
    CombatProfile first = null;
    int firstPosition = Integer.MAX_VALUE;
    for (final CombatProfile profile : eligible) {
      final int position = nextPosition(profile.type(), force);
      if (position < firstPosition) {
        first = profile;
        firstPosition = position;
      }
    }
    return first != null ? first : eligible.stream().min(defaultOrder(side, stats)).orElseThrow();
  }

  /**
   * Where the next unit of a type to be lost stands in the order, or MAX_VALUE when none of its
   * listed units are left. Units of a type are interchangeable and lost in listed order, so how
   * many are left tells which one is next.
   */
  private int nextPosition(final UnitTypeId type, final Force force) {
    final List<Integer> listed = positions.get(type);
    if (listed == null) {
      return Integer.MAX_VALUE;
    }
    final int listedLeft =
        Math.min(listed.size(), activeOf(type, force) - unlisted.getOrDefault(type, 0));
    return listedLeft <= 0 ? Integer.MAX_VALUE : listed.get(listed.size() - listedLeft);
  }

  private static int activeOf(final UnitTypeId type, final Force force) {
    return force.counts().entrySet().stream()
        .filter(entry -> entry.getKey().state() == Lifecycle.ACTIVE)
        .filter(entry -> entry.getKey().profile().type().equals(type))
        .mapToInt(Map.Entry::getValue)
        .sum();
  }

  /**
   * The engine default when no eligible type is in the OOL: weakest first by support-adjusted
   * power, cost as tiebreak — mirrors {@code DummyPlayer#selectCasualties}'s fall-through to {@code
   * CasualtyOrderOfLosses}, which ranks each unit by the power its force loses when it dies (the
   * support it receives and the support it gives others), not its raw stat. When {@link
   * ProfileStats#effectivePower()} carries no entry for a profile — no support in play, or a
   * damaged successor the exchange-start map never saw — it falls back to the profile's base
   * side-relative stat (attack on offense, defense on defense). A full tie keeps the first eligible
   * profile in force order.
   */
  private static Comparator<CombatProfile> defaultOrder(final Side side, final ProfileStats stats) {
    return Comparator.comparingInt((final CombatProfile p) -> effectivePower(p, side, stats))
        .thenComparingInt(p -> stats.cost().getOrDefault(p, 0));
  }

  private static int effectivePower(
      final CombatProfile profile, final Side side, final ProfileStats stats) {
    final Integer supported = stats.effectivePower().get(profile);
    if (supported != null) {
      return supported;
    }
    return side == Side.OFFENSE ? profile.attack() : profile.defense();
  }
}
