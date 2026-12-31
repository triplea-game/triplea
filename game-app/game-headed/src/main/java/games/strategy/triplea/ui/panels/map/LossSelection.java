package games.strategy.triplea.ui.panels.map;

import com.google.common.collect.Sets;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.Properties;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.delegate.data.CasualtyList;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.CasualtySelection;
import games.strategy.triplea.ui.panels.map.BattleCard.Support;
import games.strategy.triplea.ui.panels.map.BattleCard.UnitStrength;
import games.strategy.triplea.util.UnitCategory;
import games.strategy.triplea.util.UnitSeparator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.IntUnaryOperator;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

/**
 * The losses that a player picks on a battle card. Offers the same choices as the unit chooser of
 * the battle window: a unit that takes several hits has a row for each, and only a unit picked in
 * the row before can be picked in the next.
 */
public final class LossSelection {
  /** {@code hit} counts the hits on the same unit from 0; only the last one kills. */
  record Row(UnitCategory category, int hit, boolean kills) {}

  /**
   * How the units of a row and the others that are left help each other.
   *
   * @param bySupport how many units there are of each kind; those that boost others are the ones
   *     that can't be lost for free, and the ones in use where another row could replace them
   * @param boostLost the power that other units lose through the losses picked in the row
   */
  record RowSupport(Map<Support, Integer> bySupport, int boostLost, List<UnitStrength> strengths) {
    private static final RowSupport NONE = new RowSupport(Map.of(), 0, List.of());
  }

  @Getter private final int hits;
  @Getter private final List<Row> rows = new ArrayList<>();
  private final List<Integer> picked = new ArrayList<>();
  private final Map<Unit, Collection<Unit>> dependents;
  @Getter private final Collection<Unit> selectFrom;
  private final CasualtyList suggested;
  private boolean pickedByHand;
  private Function<Set<Unit>, Map<Unit, UnitStrength>> strengthsWithout = killed -> Map.of();
  // the card is drawn many times between two changes
  private final Map<Integer, RowSupport> supportOfRows = new HashMap<>();
  private final Map<Integer, Map<Support, Integer>> mostSupport = new HashMap<>();

  /** The first line in view of a list that is too long for the screen. */
  @Getter(AccessLevel.PACKAGE)
  @Setter(AccessLevel.PACKAGE)
  private int firstLine;

  public LossSelection(
      final Collection<Unit> selectFrom,
      final Map<Unit, Collection<Unit>> dependents,
      final int hits,
      final GamePlayer player,
      final CasualtyList suggested,
      final boolean allowMultipleHitsPerUnit) {
    this.hits = hits;
    this.dependents = dependents;
    this.selectFrom = selectFrom;
    this.suggested = suggested;
    final List<UnitCategory> categories =
        new ArrayList<>(
            UnitSeparator.categorize(
                selectFrom,
                UnitSeparator.SeparatorCategories.builder()
                    .dependents(dependents)
                    .retreatPossibility(
                        Properties.getPartialAmphibiousRetreat(player.getData().getProperties()))
                    .movementForAirUnitsOnly(
                        CasualtySelection
                            .playerMayChooseToDistributeHitsToUnitsWithDifferentMovement(
                                selectFrom))
                    .build()));
    UnitSeparator.sortUnitCategories(categories, player.getData());
    for (final UnitCategory category : categories) {
      addRows(category, allowMultipleHitsPerUnit);
    }
    pick(suggested);
  }

  /** For how strong all units of the side are that are left once some are killed. */
  public void setStrengthsWithout(
      final Function<Set<Unit>, Map<Unit, UnitStrength>> strengthsWithout) {
    this.strengthsWithout = strengthsWithout;
    supportOfRows.clear();
  }

  /** Suggests other units to kill, unless the player already picked some. */
  public void suggestKilled(final UnaryOperator<List<Unit>> change) {
    if (pickedByHand) {
      return;
    }
    pick(new CasualtyList(change.apply(suggested.getKilled()), suggested.getDamaged()));
    if (!isComplete()) {
      pick(suggested);
    }
  }

  private void pick(final CasualtyList casualties) {
    int hitsToPlace = 0;
    for (int row = 0; row < rows.size(); row++) {
      final UnitCategory category = rows.get(row).category();
      if (rows.get(row).hit() == 0) {
        hitsToPlace = countHits(casualties, category);
      }
      picked.set(row, Math.min(hitsToPlace, category.getUnits().size()));
      hitsToPlace -= picked.get(row);
    }
    supportOfRows.clear();
  }

  private static int countHits(final CasualtyList casualties, final UnitCategory category) {
    return (int)
        Stream.concat(casualties.getDamaged().stream(), casualties.getKilled().stream())
            .filter(category.getUnits()::contains)
            .count();
  }

  private void addRows(final UnitCategory category, final boolean allowMultipleHits) {
    final int hitPoints =
        allowMultipleHits ? Math.max(1, category.getHitPoints() - category.getDamaged()) : 1;
    for (int hit = 0; hit < Math.min(hitPoints, hits); hit++) {
      rows.add(new Row(category, hit, hit == hitPoints - 1));
      picked.add(0);
    }
  }

  int getPicked(final int row) {
    return picked.get(row);
  }

  int getHitsPicked() {
    return picked.stream().mapToInt(Integer::intValue).sum();
  }

  boolean isComplete() {
    return getHitsPicked() == hits;
  }

  /** How many units can take the hit of this row. */
  int getAvailable(final int row) {
    return rows.get(row).hit() == 0
        ? rows.get(row).category().getUnits().size()
        : picked.get(row - 1);
  }

  boolean canPickMore(final int row) {
    return !isComplete() && picked.get(row) < getAvailable(row);
  }

  void pickMore(final int row) {
    if (canPickMore(row)) {
      pickedByHand = true;
      picked.set(row, picked.get(row) + 1);
      supportOfRows.clear();
    }
  }

  void pickLess(final int row) {
    if (picked.get(row) == 0) {
      return;
    }
    pickedByHand = true;
    picked.set(row, picked.get(row) - 1);
    supportOfRows.clear();
    for (int next = row + 1; next < rows.size() && rows.get(next).hit() > 0; next++) {
      picked.set(next, Math.min(picked.get(next), picked.get(next - 1)));
    }
  }

  boolean isAnyBoosting(final int firstRow) {
    return IntStream.range(firstRow, rows.size())
        .mapToObj(this::getMostSupport)
        .anyMatch(support -> support.keySet().stream().anyMatch(Support::boosting));
  }

  /** Every kind that the row had with the picks so far, each for all of its units. */
  Map<Support, Integer> getMostSupport(final int row) {
    if (!ClientSetting.showBattleBoosts.getValueOrThrow()) {
      return Map.of();
    }
    final int units = rows.get(row).category().getUnits().size();
    final Map<Support, Integer> most = mostSupport.computeIfAbsent(row, key -> new TreeMap<>());
    if (rows.get(row).hit() == 0) {
      getSupport(row).bySupport().keySet().forEach(support -> most.put(support, units));
      if (!most.isEmpty()) {
        most.put(Support.NONE, units);
      }
    }
    return most;
  }

  RowSupport getSupport(final int row) {
    return ClientSetting.showBattleBoosts.getValueOrThrow()
        ? supportOfRows.computeIfAbsent(row, this::findSupport)
        : RowSupport.NONE;
  }

  private RowSupport findSupport(final int row) {
    final List<Unit> units = List.copyOf(rows.get(row).category().getUnits());
    final Set<Unit> killedOfOthers = new HashSet<>(pickedUnits(true));
    units.forEach(killedOfOthers::remove);
    final Map<Unit, UnitStrength> strengths = strengthsWithout.apply(killedOfOthers);
    final List<UnitStrength> strengthsOfRow =
        units.stream().filter(strengths::containsKey).map(strengths::get).toList();
    if (strengthsOfRow.stream().map(UnitStrength::support).allMatch(Support.NONE::equals)) {
      return RowSupport.NONE;
    }
    final boolean boosting =
        strengthsOfRow.stream().map(UnitStrength::support).anyMatch(Support::boosting);
    final IntUnaryOperator boostLost =
        lost -> boosting ? boostLost(strengths, killedOfOthers, units.subList(0, lost)) : 0;
    int free = boosting ? 0 : units.size();
    int most = units.size();
    while (free < most) {
      final int middle = (free + most + 1) / 2;
      if (boostLost.applyAsInt(middle) == 0) {
        free = middle;
      } else {
        most = middle - 1;
      }
    }
    final int inUse =
        (int) strengthsOfRow.stream().map(UnitStrength::support).filter(Support::boosting).count();
    final int firstBoosting = Math.min(free, strengthsOfRow.size() - inUse);
    final List<Integer> boosts =
        strengthsOfRow.stream().map(strength -> strength.support().boost()).sorted().toList();
    final Map<Support, Integer> bySupport = new TreeMap<>();
    for (int i = 0; i < boosts.size(); i++) {
      bySupport.merge(new Support(boosts.get(i), i >= firstBoosting), 1, Integer::sum);
    }
    return new RowSupport(
        bySupport,
        rows.get(row).kills() ? boostLost.applyAsInt(picked.get(row)) : 0,
        strengthsOfRow);
  }

  /** The power that the units left would still have if {@code lost} were not. */
  private int boostLost(
      final Map<Unit, UnitStrength> strengths,
      final Set<Unit> killedOfOthers,
      final List<Unit> lost) {
    final Map<Unit, UnitStrength> left =
        strengthsWithout.apply(Sets.union(killedOfOthers, Set.copyOf(lost)));
    return Math.max(
        0,
        left.entrySet().stream()
            .mapToInt(entry -> strengths.get(entry.getKey()).power() - entry.getValue().power())
            .sum());
  }

  public CasualtyDetails getCasualties() {
    return new CasualtyDetails(pickedUnits(true), pickedUnits(false), false);
  }

  private List<Unit> pickedUnits(final boolean killed) {
    final List<Unit> units = new ArrayList<>();
    for (int row = 0; row < rows.size(); row++) {
      if (rows.get(row).kills() == killed) {
        units.addAll(rows.get(row).category().getUnits().subList(0, picked.get(row)));
      }
    }
    return units;
  }

  /** The picked units that die, and what they carry. */
  Set<Unit> getKilledWithCargo() {
    final Set<Unit> killed = new LinkedHashSet<>(pickedUnits(true));
    List.copyOf(killed).forEach(unit -> killed.addAll(dependents.getOrDefault(unit, List.of())));
    return killed;
  }
}
