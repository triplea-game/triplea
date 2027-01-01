package games.strategy.triplea.delegate;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonParser;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.data.serializer.GameDataOracle;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PlaceStateSaverTest {

  private final GameData gameData = TestMapGameData.REVISED.getGameData();

  private PlaceExtendedDelegateState sampleState() {
    final PlaceExtendedDelegateState s = new PlaceExtendedDelegateState();
    final BaseDelegateState base = new BaseDelegateState();
    base.startBaseStepsFinished = true;
    s.superState = base;

    // produced: territory -> units, exercising territory-by-name and unit-by-UUID references.
    final Unit unit = gameData.getUnits().getUnits().iterator().next();
    final Map<Territory, Collection<Unit>> produced = new LinkedHashMap<>();
    produced.put(gameData.getMap().getTerritories().get(0), List.of(unit));
    s.produced = produced;
    return s;
  }

  @Test
  void saverRoundTripsState() {
    GameDataOracle.assertStateRoundTrips(new PlaceStateSaver(), sampleState(), gameData);
  }

  @Test
  void everyFieldOfThePlacementsSurvives() {
    final Territory uk = gameData.getMap().getTerritoryOrNull("United Kingdom");
    final Territory seaZone = gameData.getMap().getTerritoryOrNull("6 Sea Zone");
    final List<Unit> units = List.copyOf(uk.getUnits());
    final UndoablePlacement fighter =
        new UndoablePlacement(new CompositeChange(), uk, uk, units.subList(0, 1));
    fighter.addChange(ChangeFactory.addUnits(uk, units.subList(0, 1)));
    final UndoablePlacement carrier =
        new UndoablePlacement(new CompositeChange(), uk, seaZone, units.subList(1, 3));
    carrier.setIndex(1);
    fighter.addDependent(carrier);
    final PlaceExtendedDelegateState state = new PlaceExtendedDelegateState();
    state.placements = new ArrayList<>(List.of(fighter, carrier));

    final PlaceExtendedDelegateState reloaded = reload(state);

    assertThat(ObjectGraphDiff.between(state, reloaded, "GameData.gameHistory")).isEmpty();
    assertThat(reloaded.placements.get(0).getDependents())
        .containsExactly(reloaded.placements.get(1));
  }

  /** Goes through text, as a save does. */
  private PlaceExtendedDelegateState reload(final PlaceExtendedDelegateState state) {
    final GameRefResolver refs = new GameRefResolver(gameData);
    final String json = SaverSupport.writeNested(state, refs).toString();
    return (PlaceExtendedDelegateState)
        SaverSupport.readNested(JsonParser.parseString(json).getAsJsonObject(), refs);
  }
}
