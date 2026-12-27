package games.strategy.engine.framework;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.GameData;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.net.LocalNoOpMessenger;
import games.strategy.net.Messengers;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class ServerGameTest extends AbstractClientSettingTestCase {
  /** The lock keeps the first save from being finished before the second is asked for. */
  @Test
  void sendsOneSaveAtATimeToEachNode() {
    final GameData gameData = TestMapGameData.MINIMAP.getGameData();
    final Messengers messengers = new Messengers(new LocalNoOpMessenger());
    new ServerGame(gameData, Set.of(), Map.of(), messengers, mock(LaunchAction.class));

    final List<CompletableFuture<byte[]>> saves;
    try (GameData.Unlocker ignored = gameData.acquireWriteLock()) {
      saves = List.of(requestSave(messengers), requestSave(messengers));
      await()
          .atMost(Duration.ofSeconds(5))
          .until(() -> saves.stream().anyMatch(CompletableFuture::isCompletedExceptionally));
    }

    await()
        .atMost(Duration.ofSeconds(30))
        .until(() -> saves.stream().allMatch(CompletableFuture::isDone));
    assertThat(saves).filteredOn(CompletableFuture::isCompletedExceptionally).hasSize(1);
    assertThat(requestSave(messengers).join()).isNotEmpty();
  }

  private static CompletableFuture<byte[]> requestSave(final Messengers messengers) {
    return CompletableFuture.supplyAsync(
        () ->
            messengers
                .invokeRemoteMessage(
                    ServerGame.SERVER_REMOTE,
                    new IServerRemote.GetSavedGameRequest(),
                    IServerRemote.GetSavedGameResponse.TYPE)
                .getSavedGame(),
        Thread::startVirtualThread);
  }
}
