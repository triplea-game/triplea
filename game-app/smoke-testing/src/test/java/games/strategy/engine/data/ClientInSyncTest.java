package games.strategy.engine.data;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.NetworkedGame.Transport;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.EditDelegate;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.triplea.java.Interruptibles;

/**
 * Any client can only take over from the host if its copy of the game equals the host's. Copies
 * drift apart when the host changes its game without telling the clients, which no other test
 * notices, so these compare whole games while AIs play them.
 */
@Timeout(value = 5, unit = TimeUnit.MINUTES)
class ClientInSyncTest {
  @TempDir private static Path mapsFolder;

  @BeforeAll
  static void setUp() throws IOException {
    GameTestUtils.setUp();
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
  }

  @ParameterizedTest
  @CsvSource({
    "minimap.xml, RELAY, 3",
    "ww2v2.xml, SOCKET, 2",
    // Has politics
    "ww2global40.xml, SOCKET, 1"
  })
  void clientHasTheHostsGameAtEveryStepStart(
      final String mapXml, final Transport transport, final int rounds) throws Exception {
    try (var game = new NetworkedGame(mapXml, transport)) {
      game.playThroughRound(rounds);

      assertThat(game.getDifferences()).isEmpty();
      assertThat(game.getComparisons()).isGreaterThan(30);
    }
  }

  @Test
  void observerHasTheHostsGameAfterJoiningBetweenSteps() throws Exception {
    try (var game = new NetworkedGame("minimap.xml", Transport.RELAY)) {
      game.playThroughRound(1);
      final int comparisonsBefore = game.getComparisons();

      game.joinObserver("observer");
      game.playThroughRound(2);

      assertThat(game.getDifferences()).isEmpty();
      // The client and the observer, at each of the round's 13 steps
      assertThat(game.getComparisons() - comparisonsBefore).isEqualTo(2 * 13);
    }
  }

  @Test
  void observerHasTheHostsGameAfterJoiningDuringStep() throws Exception {
    try (var game = new NetworkedGame("minimap.xml", Transport.RELAY)) {
      game.playThroughRound(1);
      final int comparisonsBefore = game.getComparisons();

      game.joinObserverDuringNextStep("observer");
      game.playThroughRound(2);

      assertThat(game.getDifferences()).isEmpty();
      // The client at each of the round's 13 steps, and the observer from the second on
      assertThat(game.getComparisons() - comparisonsBefore).isEqualTo(13 + 12);
    }
  }

  @Test
  void clientKeepsItsHistoryWhileItsGameIsCopiedForTheBattleCalculator() throws Exception {
    try (var game = new NetworkedGame("minimap.xml", Transport.SOCKET)) {
      final GameData clientData = game.getClientData();
      final var isPlaying = new AtomicBoolean(true);
      final Thread copier =
          new Thread(
              () -> {
                // Without the pause, the client's game could wait for the lock for a minute.
                while (isPlaying.get() && Interruptibles.sleep(1)) {
                  copyForBattleCalculator(clientData);
                }
              });
      copier.start();

      game.playThroughRound(1);
      isPlaying.set(false);
      copier.join();

      assertThat(game.getDifferences()).isEmpty();
    }
  }

  private static void copyForBattleCalculator(final GameData data) {
    try (GameData.Unlocker ignored = data.acquireWriteLock()) {
      GameDataUtils.cloneGameData(data, GameDataManager.Options.forBattleCalculator())
          .orElseThrow();
    }
  }

  @Test
  void editModeEndsOnClientsTooBeforeAnAiPlays() throws Exception {
    try (var game = new NetworkedGame("ww2v2.xml", Transport.RELAY)) {
      final GameData hostData = game.getHostGame().getData();
      GameTestUtils.runStepsUntil(game.getHostGame(), "germanPlace");
      game.getHostGame().addChange(ChangeFactory.setProperty(Constants.EDIT_MODE, true, hostData));

      // The British are played by an AI on the host, and come after the Germans
      GameTestUtils.runStepsUntil(game.getHostGame(), "britishTech");

      assertThat(EditDelegate.getEditMode(hostData.getProperties())).isFalse();
      assertThat(game.getDifferences()).isEmpty();
      // The host checks the dice of the step before in the background, and needs the client for it
      GameTestUtils.runStepsUntil(game.getHostGame(), "britishPurchase");
    }
  }
}
