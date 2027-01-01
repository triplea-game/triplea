package games.strategy.engine.data;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.triplea.java.RemoveOnNextMajorRelease;
import org.triplea.java.collections.IntegerMap;

/**
 * A game data change that captures the damage caused to a collection of units by a bombing attack.
 */
@Deprecated
@RemoveOnNextMajorRelease
public class BombingUnitDamageChange extends Change {
  private static final long serialVersionUID = -6425858423179501847L;
  private final IntegerMap<Unit> hits;
  private final IntegerMap<Unit> undoHits;

  private BombingUnitDamageChange(final IntegerMap<Unit> hits, final IntegerMap<Unit> undoHits) {
    this.hits = hits;
    this.undoHits = undoHits;
  }

  public BombingUnitDamageChange(final IntegerMap<Unit> hits) {
    this.hits = new IntegerMap<>(hits);
    undoHits = new IntegerMap<>();
    for (final Unit unit : this.hits.keySet()) {
      undoHits.put(unit, unit.getUnitDamage());
    }
  }

  @Override
  protected void perform(final GameState data) {
    for (final Unit item : hits.keySet()) {
      item.setUnitDamage(hits.getInt(item));
    }
    findTerritories(data).forEach(Territory::notifyChanged);
  }

  private List<Territory> findTerritories(final GameState data) {
    return data.getMap().getTerritories().stream()
        .filter(territory -> !Collections.disjoint(territory.getUnits(), hits.keySet()))
        .toList();
  }

  @Override
  public Change modernize(final GameState data) {
    return new games.strategy.engine.data.changefactory.units.BombingUnitDamageChange(
        getDamageById(hits),
        getDamageById(undoHits),
        findTerritories(data).stream().map(Territory::getName).toList());
  }

  private static IntegerMap<String> getDamageById(final IntegerMap<Unit> damage) {
    return new IntegerMap<>(
        damage.entrySet().stream()
            .collect(
                Collectors.toMap(entry -> entry.getKey().getId().toString(), Map.Entry::getValue)));
  }

  @Override
  public Change invert() {
    return new BombingUnitDamageChange(undoHits, hits);
  }

  @Override
  public String toString() {
    return "Bombing unit damage change. Hits: " + hits + " undoHits: " + undoHits;
  }
}
