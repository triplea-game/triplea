package games.strategy.triplea.ui;

import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;

/**
 * Lets a player decide a whole sea zone's bombardment at once, while the game host asks about one
 * ship at a time.
 *
 * <p>The host's question stays per ship because hosts and clients of different versions play
 * together, and a client never replies to a remote method it does not know.
 */
@RequiredArgsConstructor
public class BombardmentPlan {

  /**
   * Asks the player to split ships between targets; ships absent from the result do not fire. The
   * chosen targets are those that still stand from an earlier question: of ships asked about again,
   * and of ships that already bombard.
   */
  @FunctionalInterface
  public interface Chooser {
    Map<Unit, Territory> choose(
        Territory seaZone,
        Collection<Unit> ships,
        Collection<Territory> targets,
        Map<Unit, Territory> chosenTargets);
  }

  private final Chooser chooser;
  private final Map<Unit, Optional<Territory>> planned = new HashMap<>();
  private final Set<Unit> answered = new HashSet<>();

  /** Forgets all decisions; to be called before the host asks about the ships of a sea zone. */
  public void clear() {
    planned.clear();
    answered.clear();
  }

  /**
   * Returns the ship's target, empty if it does not bombard. The player is asked only when there is
   * no decision for the ship yet, or when the host no longer offers the chosen target: it drops a
   * territory that has all the ships it may take, which can include ships from another sea zone.
   */
  public Optional<Territory> getTarget(
      final Unit ship,
      final Territory seaZone,
      final Collection<Unit> shipsInSeaZone,
      final Collection<Territory> targets) {
    final boolean decided =
        planned.containsKey(ship) && planned.get(ship).map(targets::contains).orElse(true);
    if (!decided) {
      final List<Unit> openShips =
          shipsInSeaZone.stream().filter(s -> !answered.contains(s)).toList();
      final Map<Unit, Territory> chosenBefore = new HashMap<>();
      planned.forEach(
          (s, target) -> target.filter(targets::contains).ifPresent(t -> chosenBefore.put(s, t)));
      final Map<Unit, Territory> chosen = chooser.choose(seaZone, openShips, targets, chosenBefore);
      openShips.forEach(s -> planned.put(s, Optional.ofNullable(chosen.get(s))));
    }
    answered.add(ship);
    return planned.getOrDefault(ship, Optional.empty());
  }
}
