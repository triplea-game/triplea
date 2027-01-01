package games.strategy.triplea.delegate;

import com.google.gson.JsonObject;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.SaveFields;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.engine.data.serializer.TextSaver;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Text serializer for {@code PlaceExtendedDelegateState}: the units that each territory produced,
 * and the placements that can be undone.
 */
public final class PlaceStateSaver implements TextSaver<PlaceExtendedDelegateState> {

  @Override
  public Class<PlaceExtendedDelegateState> type() {
    return PlaceExtendedDelegateState.class;
  }

  @Override
  public JsonObject write(final PlaceExtendedDelegateState s, final GameRefResolver refs) {
    final SaveFields out = new SaveFields(refs);
    out.json().add("superState", SaverSupport.writeNested(s.superState, refs));
    out.putObjects(
        "produced",
        s.produced.entrySet(),
        (entry, entryOut) -> {
          entryOut.putEntity("territory", entry.getKey());
          entryOut.putEntities("units", entry.getValue());
        });
    final Map<UndoablePlacement, Integer> ids = new LinkedHashMap<>();
    s.placements.forEach(placement -> ids.put(placement, ids.size()));
    UndoableMovesJson.write(
        "placements", ids, PlaceStateSaver::writeFields, UndoablePlacement::getDependencies, out);
    return out.json();
  }

  private static void writeFields(final UndoablePlacement placement, final SaveFields out) {
    out.putEntity("placeTerritory", placement.getPlaceTerritory());
    out.putEntity("producerTerritory", placement.getProducerTerritory());
  }

  @Override
  public PlaceExtendedDelegateState read(final JsonObject json, final GameRefResolver refs) {
    final SaveFields in = new SaveFields(json, refs);
    final PlaceExtendedDelegateState s = new PlaceExtendedDelegateState();
    s.superState = SaverSupport.readNested(in.object("superState"), refs);
    in.forEach(
        "produced",
        entry ->
            s.produced.put(
                entry.entity("territory", Territory.class), entry.entities("units", Unit.class)));
    s.placements.addAll(
        UndoableMovesJson.read(
                "placements",
                in,
                PlaceStateSaver::readPlacement,
                (placement, dependency) -> dependency.addDependent(placement))
            .values());
    UndoableMovesJson.restoreIndexes(s.placements);
    return s;
  }

  private static UndoablePlacement readPlacement(final SaveFields in) {
    return new UndoablePlacement(
        new CompositeChange(),
        in.entity("producerTerritory", Territory.class),
        in.entity("placeTerritory", Territory.class),
        in.entities(UndoableMovesJson.UNITS, Unit.class));
  }
}
