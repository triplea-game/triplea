package games.strategy.triplea.odds.calculator;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import org.junit.jupiter.api.Test;

class TransportLoadsTest {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final List<Unit> onMap = transport(gameData).create(3, germans(gameData));
  private final List<Unit> cargo = infantry(gameData).create(2, germans(gameData));

  @Test
  void theStandInForALoadedTransportIsLoaded() {
    final List<Unit> standIns = transports(3);

    assertThat(loads().loadOnto(standIns))
        .hasSize(2)
        .doesNotContainAnyElementsOf(cargo)
        .allMatch(unit -> standIns.getLast().equals(unit.getTransportedBy()));
  }

  @Test
  void transportsAddedByHandAreEmpty() {
    assertThat(loads().loadOnto(transports(5))).hasSize(2);
  }

  @Test
  void theEmptiestTransportsAreTakenAwayFirst() {
    assertThat(loads().loadOnto(transports(1))).hasSize(2);
    assertThat(loads().loadOnto(transports(0))).isEmpty();
  }

  private TransportLoads loads() {
    cargo.forEach(unit -> unit.setTransportedBy(onMap.getFirst()));
    return TransportLoads.of(onMap, cargo);
  }

  private List<Unit> transports(final int count) {
    return transport(gameData).createTemp(count, germans(gameData));
  }
}
