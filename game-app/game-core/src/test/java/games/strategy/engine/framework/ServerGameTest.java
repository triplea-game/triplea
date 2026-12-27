package games.strategy.engine.framework;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import games.strategy.engine.data.GameData;
import games.strategy.engine.framework.startup.launcher.LaunchAction;
import games.strategy.engine.framework.startup.mc.IObserverWaitingToJoin;
import games.strategy.engine.message.ConnectionLostException;
import games.strategy.engine.message.RemoteFailureException;
import games.strategy.engine.message.RemoteNotFoundException;
import games.strategy.net.LocalNoOpMessenger;
import games.strategy.net.Messengers;
import games.strategy.net.Node;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.net.InetAddress;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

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

  /** An error is a window on the host's screen. */
  @Test
  void observerThatFailsToJoinIsNoErrorOfTheHost() {
    final ServerGame game =
        new ServerGame(
            TestMapGameData.MINIMAP.getGameData(),
            Set.of(),
            Map.of(),
            new Messengers(new LocalNoOpMessenger()),
            mock(LaunchAction.class));
    final IObserverWaitingToJoin observer = mock(IObserverWaitingToJoin.class);
    final var logged = new ListAppender<ILoggingEvent>();
    logged.start();
    final Logger logger = (Logger) LoggerFactory.getLogger(ServerGame.class);
    logger.setLevel(Level.INFO);
    logger.addAppender(logged);
    try {
      for (final Throwable failure :
          List.of(
              new RemoteNotFoundException("not waiting"),
              new RemoteFailureException("could not load it"),
              new ConnectionLostException("gone"),
              new IllegalStateException("a failure of the host"))) {
        doThrow(new RuntimeException("Exception on remote", failure))
            .when(observer)
            .joinGame(any(), any());
        game.addObserver(observer, new Node("observer", InetAddress.getLoopbackAddress(), 1));
      }
    } finally {
      logger.detachAppender(logged);
      logger.setLevel(null);
    }

    assertThat(logged.list)
        .extracting(ILoggingEvent::getLevel)
        .containsExactly(Level.INFO, Level.INFO, Level.INFO, Level.ERROR);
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
