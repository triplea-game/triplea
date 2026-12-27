package games.strategy.engine.framework;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.history.Step;
import games.strategy.engine.message.wire.EntityRef;
import games.strategy.net.LocalNoOpMessenger;
import games.strategy.net.Messengers;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Map;
import java.util.Set;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HistorySynchronizerPlayerTest extends AbstractClientSettingTestCase {
  private final GameData liveData = TestMapGameData.REVISED.getGameData();
  private final GamePlayer liveGermans = liveData.getPlayerList().getPlayerId("Germans");

  private ServerGame game;
  private GameData historyData;
  private HistorySynchronizer historySynchronizer;

  @BeforeEach
  void showHistoryOfRunningGame() {
    game =
        new ServerGame(
            liveData,
            Set.of(),
            Map.of(),
            new Messengers(new LocalNoOpMessenger()),
            mock(LaunchAction.class));
    historyData = GameDataUtils.cloneGameDataKeepSameHistory(liveData, true);
    historySynchronizer = new HistorySynchronizer(historyData, game);
  }

  @AfterEach
  void closeHistory() {
    historySynchronizer.deactivate();
  }

  @Test
  void savedHistoryHoldsOnlyOneGameAfterAStepStartsWhileHistoryIsOpen() throws Exception {
    startStep("germansCombatMove", liveGermans);

    final GameData saved =
        GameDataUtils.cloneGameData(historyData, GameDataManager.Options.forSaveGame())
            .orElseThrow();

    final GamePlayer savedPlayer = lastStep(saved).getPlayerIdOrThrow();
    assertThat(savedPlayer).isEqualTo(liveGermans);
    assertThat(savedPlayer.getData()).isSameAs(saved);
  }

  @Test
  void stepWithoutPlayerStartsWhileHistoryIsOpen() throws Exception {
    startStep("endRound", null);

    assertThat(lastStep(historyData).getPlayerId()).isEmpty();
  }

  private void startStep(final String stepName, final GamePlayer player) throws Exception {
    game.getMessengers()
        .sendChannelMessage(
            IGame.GAME_MODIFICATION_CHANNEL,
            new IGameModifiedChannel.StepChangedMessage(
                stepName,
                "delegate",
                player == null ? null : EntityRef.of(player),
                1,
                stepName,
                false));
    // returns once the synchronizer's queued work has run
    SwingUtilities.invokeAndWait(() -> {});
  }

  private static Step lastStep(final GameData data) throws Exception {
    final Step[] lastStep = new Step[1];
    SwingUtilities.invokeAndWait(() -> lastStep[0] = (Step) data.getHistory().getLastNode());
    return lastStep[0];
  }
}
