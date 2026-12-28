package org.triplea.lobby.common;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.framework.GameRunner;
import games.strategy.net.Node;
import java.net.InetAddress;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.triplea.http.client.lobby.game.lobby.watcher.LobbyGame;
import org.triplea.test.TestData;

final class GameDescriptionTest {
  private static final LobbyGame LOBBY_GAME = TestData.LOBBY_GAME;

  @Nested
  final class IsBotTest {
    @Test
    void isBotShouldReturnTrueWhenCommentAndNamePrefixMatch() throws Exception {
      final GameDescription gameDescription =
          GameDescription.builder()
              .hostedBy(
                  new Node(GameRunner.BOT_GAME_HOST_NAME_PREFIX, InetAddress.getLocalHost(), 10))
              .comment(GameRunner.BOT_GAME_HOST_COMMENT)
              .build();

      assertThat(gameDescription.isBot()).isTrue();
    }

    @Test
    void isBotShouldReturnFalseWhen() throws Exception {
      List.of(
              // host name must have correct prefix
              GameDescription.builder()
                  .comment(GameRunner.BOT_GAME_HOST_COMMENT)
                  .hostedBy(
                      new Node(
                          "mangling-the-prefix-" + GameRunner.BOT_GAME_HOST_NAME_PREFIX,
                          InetAddress.getLocalHost(),
                          10))
                  .build(),
              // must have the right comment
              GameDescription.builder()
                  .comment(GameRunner.BOT_GAME_HOST_COMMENT + GameRunner.BOT_GAME_HOST_COMMENT)
                  .hostedBy(
                      new Node(
                          "mangling-the-prefix-" + GameRunner.BOT_GAME_HOST_NAME_PREFIX,
                          InetAddress.getLocalHost(),
                          10))
                  .build())
          .forEach(
              shouldNotBeBot ->
                  assertThat(shouldNotBeBot.isBot()).as(shouldNotBeBot.toString()).isFalse());
    }
  }

  @Nested
  final class ToAndFromLobbyGame {

    @Test
    void fromAndToLobbyGame() {
      final GameDescription description = GameDescription.fromLobbyGame(LOBBY_GAME);
      final LobbyGame result = description.toLobbyGame();
      assertThat(result).isEqualTo(LOBBY_GAME);
    }

    @Test
    void gameFromAHostThatSendsNoNetworkVersionHasTheFirstOne() {
      final LobbyGame lobbyGame =
          LobbyGame.builder()
              .hostAddress("127.0.0.1")
              .hostPort(12)
              .hostName("name")
              .playerCount(3)
              .gameRound(1)
              .epochMilliTimeStarted(0L)
              .passworded(false)
              .status("Waiting For Players")
              .build();

      assertThat(GameDescription.fromLobbyGame(lobbyGame).getNetworkVersion()).isEqualTo(1);
    }
  }
}
