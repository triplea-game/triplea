package games.strategy.triplea.odds.calculator;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.xml.TestMapGameData;
import java.text.DecimalFormatSymbols;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class BattleCalculatorPanelTest {
  private static final char DECIMAL_SEPARATOR =
      DecimalFormatSymbols.getInstance().getDecimalSeparator();

  @ParameterizedTest
  @CsvSource({
    "200, 47%",
    "9999, 47%",
    "10000, 46.6%",
    "99999, 46.6%",
    "100000, 46.60%",
  })
  void moreRunsShowMoreDecimals(final int runCount, final String expected) {
    assertThat(BattleCalculatorPanel.formatPercentage(0.466_02, runCount))
        .isEqualTo(expected.replace('.', DECIMAL_SEPARATOR));
  }

  @ParameterizedTest
  @CsvSource({
    "0, 10000, 0.0%",
    "0.8, 100000, 80.00%",
    "1, 100000, 100.00%",
  })
  void zeroDecimalsAreKept(final double fraction, final int runCount, final String expected) {
    assertThat(BattleCalculatorPanel.formatPercentage(fraction, runCount))
        .isEqualTo(expected.replace('.', DECIMAL_SEPARATOR));
  }

  @Test
  void cargoAboardIsTheSidesLandUnitsOnTransports() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    final Territory seaZone = territory("1 Sea Zone", gameData);
    final Unit germanTransport = transport(gameData).create(1, germans(gameData)).getFirst();
    final List<Unit> germanCargo = infantry(gameData).create(2, germans(gameData));
    germanCargo.forEach(unit -> unit.setTransportedBy(germanTransport));
    final Unit russianTransport = transport(gameData).create(1, russians(gameData)).getFirst();
    final List<Unit> russianCargo = infantry(gameData).create(1, russians(gameData));
    russianCargo.forEach(unit -> unit.setTransportedBy(russianTransport));
    addTo(seaZone, List.of(germanTransport, russianTransport));
    addTo(seaZone, germanCargo);
    addTo(seaZone, russianCargo);

    assertThat(BattleCalculatorPanel.cargoAboard(seaZone, Matches.unitIsOwnedBy(germans(gameData))))
        .containsExactlyInAnyOrderElementsOf(germanCargo);
    assertThat(BattleCalculatorPanel.cargoAboard(seaZone, Matches.enemyUnit(germans(gameData))))
        .containsExactlyInAnyOrderElementsOf(russianCargo);
  }
}
