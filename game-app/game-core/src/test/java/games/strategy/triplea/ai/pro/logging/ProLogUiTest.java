package games.strategy.triplea.ai.pro.logging;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.triplea.config.product.ProductVersionReader;

class ProLogUiTest {

  @AfterEach
  void restoreLogWindow() {
    ProLogUi.setLogSink(null);
    ProLogUi.setLogDisplay(null);
  }

  @Test
  void logSinkReceivesAiLogMessages() {
    final List<String> sink = new ArrayList<>();
    ProLogUi.setLogSink(sink::add);

    ProLogUi.notifyAiLogMessage("Starting combat move phase");

    assertThat(sink).containsExactly("Starting combat move phase");
  }

  @Test
  void clearingLogSinkStopsRoutingToIt() {
    final List<String> sink = new ArrayList<>();
    ProLogUi.setLogSink(sink::add);
    ProLogUi.setLogSink(null);

    ProLogUi.notifyAiLogMessage("Starting combat move phase");

    assertThat(sink).isEmpty();
  }

  @Test
  void attachedLogDisplayReceivesAiLogMessages() {
    final RecordingDisplay display = new RecordingDisplay();
    ProLogUi.setLogDisplay(display);

    ProLogUi.notifyAiLogMessage("Starting combat move phase");

    assertThat(display.messages).containsExactly("Starting combat move phase");
  }

  @Test
  void logSinkTakesAiLogMessagesFromTheLogDisplay() {
    final RecordingDisplay display = new RecordingDisplay();
    ProLogUi.setLogDisplay(display);
    final List<String> sink = new ArrayList<>();
    ProLogUi.setLogSink(sink::add);

    ProLogUi.notifyAiLogMessage("Starting combat move phase");

    assertThat(sink).containsExactly("Starting combat move phase");
    assertThat(display.messages).isEmpty();
  }

  @Test
  void logDisplayIsNotifiedOnceForEachNewRoundAndPlayer() {
    final RecordingDisplay display = new RecordingDisplay();
    ProLogUi.setLogDisplay(display);

    final GameData data = TestMapGameData.WW2V3_1941.getGameData();
    data.getSequence().setRoundOffset(6);
    final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
    final GamePlayer russians = data.getPlayerList().getPlayerId("Russians");

    ProLogUi.notifyStartOfRound(data, germans);
    ProLogUi.notifyStartOfRound(data, germans);
    ProLogUi.notifyStartOfRound(data, russians);

    assertThat(display.rounds).containsExactly("7-Germans", "7-Russians");
    assertThat(display.messages)
        .containsExactly(
            ProLogUi.buildLogHeader(data, germans), ProLogUi.buildLogHeader(data, russians));
  }

  @Test
  void logHeaderSaysWhereTheLogComesFrom() {
    final GameData data = TestMapGameData.WW2V3_1941.getGameData();
    data.setMapName("world_war_ii_v3");
    data.setGameName("World War II v3 1941");
    data.getSequence().setRoundOffset(2);

    final String header =
        ProLogUi.buildLogHeader(data, data.getPlayerList().getPlayerId("Germans"));

    assertThat(header)
        .isEqualTo(
            "TripleA %s, Map: world_war_ii_v3, Game: World War II v3 1941, "
                    .formatted(ProductVersionReader.getCurrentVersion())
                + "Player: Germans, Round: 3");
  }

  private static final class RecordingDisplay implements ProLogDisplay {
    private final List<String> messages = new ArrayList<>();
    private final List<String> rounds = new ArrayList<>();

    @Override
    public void addMessage(final String message) {
      messages.add(message);
    }

    @Override
    public void notifyNewRound(final int round, final String playerName) {
      rounds.add(round + "-" + playerName);
    }
  }
}
