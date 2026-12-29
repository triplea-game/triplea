package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.Properties;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.delegate.data.CasualtyList;
import games.strategy.triplea.ui.CasualtySelection;
import games.strategy.triplea.util.UnitCategory;
import games.strategy.triplea.util.UnitSeparator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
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

  @Getter private final int hits;
  @Getter private final List<Row> rows = new ArrayList<>();
  private final List<Integer> picked = new ArrayList<>();
  private final Map<Unit, Collection<Unit>> dependents;
  @Getter private final Collection<Unit> selectFrom;
  private final CasualtyList suggested;
  private boolean pickedByHand;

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
    }
  }

  void pickLess(final int row) {
    if (picked.get(row) == 0) {
      return;
    }
    pickedByHand = true;
    picked.set(row, picked.get(row) - 1);
    for (int next = row + 1; next < rows.size() && rows.get(next).hit() > 0; next++) {
      picked.set(next, Math.min(picked.get(next), picked.get(next - 1)));
    }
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
