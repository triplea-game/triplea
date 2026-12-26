package games.strategy.engine.data;

import games.strategy.engine.data.changefactory.units.UnitDamageReceivedChange;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;
import org.triplea.java.RemoveOnNextMajorRelease;
import org.triplea.java.collections.IntegerMap;

/** A game data change that captures the damage done to a collection of units. */
@Deprecated
@RemoveOnNextMajorRelease
public class UnitHitsChange extends Change {
  private static final long serialVersionUID = 2862726651812142713L;

  private final IntegerMap<Unit> hits;
  private final IntegerMap<Unit> undoHits;
  private final Collection<Territory> territoriesToNotify;

  private UnitHitsChange(
      final IntegerMap<Unit> hits,
      final IntegerMap<Unit> undoHits,
      final Collection<Territory> territoriesToNotify) {
    this.hits = hits;
    this.undoHits = undoHits;
    this.territoriesToNotify = territoriesToNotify;
  }

  public UnitHitsChange(
      final IntegerMap<Unit> hits, final Collection<Territory> territoriesToNotify) {
    this(new IntegerMap<>(hits), undoHits(hits), territoriesToNotify);
  }

  private static IntegerMap<Unit> undoHits(final IntegerMap<Unit> hits) {
    final var undoHits = new IntegerMap<Unit>();
    for (final Unit item : hits.keySet()) {
      undoHits.put(item, item.getHits());
    }
    return undoHits;
  }

  @Override
  public Change modernize(final GameState data) {
    return new UnitDamageReceivedChange(
        getHitsById(hits),
        getHitsById(undoHits),
        territoriesToNotify.stream().map(Territory::getName).toList());
  }

  private static Map<String, Integer> getHitsById(final IntegerMap<Unit> hits) {
    return hits.entrySet().stream()
        .collect(Collectors.toMap(entry -> entry.getKey().getId().toString(), Map.Entry::getValue));
  }

  @Override
  protected void perform(final GameState data) {
    for (final Unit item : hits.keySet()) {
      item.setHits(hits.getInt(item));
    }
    for (final Territory territory : territoriesToNotify) {
      territory.notifyChanged();
    }
  }

  @Override
  public Change invert() {
    return new UnitHitsChange(undoHits, hits, territoriesToNotify);
  }
}
