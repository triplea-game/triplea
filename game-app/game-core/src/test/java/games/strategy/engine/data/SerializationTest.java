package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.framework.GameObjectStreamFactory;
import games.strategy.triplea.Constants;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import org.junit.jupiter.api.Test;
import org.triplea.io.IoUtils;

/**
 * Game objects are sent to other players by name: reading one back must return the receiving game's
 * own instance, never a copy or the sender's object.
 */
class SerializationTest {
  private final GameData gameDataSource = TestMapGameData.TEST.getGameData();
  private final GameData gameDataSink = TestMapGameData.TEST.getGameData();

  private Object sendToSink(final Object anObject) throws Exception {
    final byte[] bytes =
        IoUtils.writeToMemory(
            os -> {
              try (ObjectOutputStream output = new GameObjectOutputStream(os)) {
                output.writeObject(anObject);
              }
            });
    return IoUtils.readFromMemory(
        bytes,
        is -> {
          try (ObjectInputStream input =
              new GameObjectInputStream(new GameObjectStreamFactory(gameDataSink), is)) {
            return input.readObject();
          } catch (final ClassNotFoundException e) {
            throw new IOException(e);
          }
        });
  }

  @Test
  void playerIsReadAsTheReceivingGamesPlayer() throws Exception {
    final GamePlayer sent = gameDataSource.getPlayerList().getPlayerId("chretian");
    final GamePlayer local = gameDataSink.getPlayerList().getPlayerId("chretian");

    assertThat(sendToSink(sent)).isNotNull().isSameAs(local);
  }

  @Test
  void unitTypeIsReadAsTheReceivingGamesUnitType() throws Exception {
    final UnitType sent =
        gameDataSource.getUnitTypeList().getUnitTypeOrThrow(Constants.UNIT_TYPE_INF);
    final UnitType local =
        gameDataSink.getUnitTypeList().getUnitTypeOrThrow(Constants.UNIT_TYPE_INF);

    assertThat(sendToSink(sent)).isSameAs(local);
  }

  @Test
  void territoryIsReadAsTheReceivingGamesTerritory() throws Exception {
    final Territory sent = gameDataSource.getMap().getTerritoryOrNull("canada");
    final Territory local = gameDataSink.getMap().getTerritoryOrNull("canada");

    assertThat(sendToSink(sent)).isNotNull().isSameAs(local);
  }

  @Test
  void productionRuleIsReadAsTheReceivingGamesRule() throws Exception {
    final ProductionRule sent =
        gameDataSource.getProductionRuleList().getProductionRule("infForSilver");
    final ProductionRule local =
        gameDataSink.getProductionRuleList().getProductionRule("infForSilver");

    assertThat(sendToSink(sent)).isNotNull().isSameAs(local);
  }
}
