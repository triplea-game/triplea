package games.strategy.triplea.ai.weak;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.japanese;
import static games.strategy.triplea.delegate.GameDataTestUtil.japan;
import static games.strategy.triplea.delegate.GameDataTestUtil.japaneseInfantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import org.junit.jupiter.api.Test;

class WeakAiTest {
  /// The transports in 61 Sea Zone start the game loaded, 3 steps from an empty enemy territory.
  /// Those in 51 Sea Zone are only 2 steps from one, but come earlier in the list of territories.
  @Test
  void alternativeAmphibRouteIsTheShortestOne() {
    final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer japanese = japanese(gameData);
    addTo(territory("51 Sea Zone", gameData), infantry(gameData).create(1, japanese));

    final var route = WeakAi.getAlternativeAmphibRoute(japanese, gameData).orElseThrow();

    assertThat(route.getStart()).isEqualTo(territory("51 Sea Zone", gameData));
    assertThat(route.numberOfSteps()).isEqualTo(2);
  }

  @Test
  void loadsUnitsOntoShipsButNotOntoAirTransportAtSea() {
    final GameData gameData = TestMapGameData.TWW.getGameData();
    final GamePlayer japan = japan(gameData);
    final UnitType airTransport =
        gameData.getUnitTypeList().getUnitTypeOrThrow("japaneseAirTransport");
    // The sea zone next to the capital Tokyo, with one Japanese transport
    addTo(territory("99 Sea Zone", gameData), airTransport.create(1, japan));
    addTo(territory("Tokyo", gameData), japaneseInfantry(gameData).create(5, japan));

    final var moves = WeakAi.calculateTransportLoad(gameData, japan);

    assertThat(moves).hasSize(1);
    assertThat(moves.get(0).getUnitsToSeaTransports().values())
        .isNotEmpty()
        .allMatch(Matches.unitIsSeaTransport());
  }

  @Test
  void leavesUnitsThatCannotBeTransportedAshore() {
    final GameData gameData = TestMapGameData.TWW.getGameData();
    final GamePlayer japan = japan(gameData);
    final Territory tokyo = territory("Tokyo", gameData);
    final UnitType entrenchment =
        gameData.getUnitTypeList().getUnitTypeOrThrow("japaneseEntrenchment");
    final List<Unit> infantry = japaneseInfantry(gameData).create(1, japan);
    removeFrom(tokyo, tokyo.getUnits());
    addTo(tokyo, entrenchment.create(1, japan));
    addTo(tokyo, infantry);

    final var moves = WeakAi.calculateTransportLoad(gameData, japan);

    assertThat(moves).hasSize(1);
    assertThat(moves.get(0).getUnits()).containsExactlyElementsOf(infantry);
  }
}
