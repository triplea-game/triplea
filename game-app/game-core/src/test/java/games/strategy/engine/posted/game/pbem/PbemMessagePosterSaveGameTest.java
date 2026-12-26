package games.strategy.engine.posted.game.pbem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNotNull;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.posted.game.pbf.IForumPoster;
import games.strategy.engine.posted.game.pbf.NodeBbForumPoster;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockMakers;
import org.mockito.MockedStatic;

class PbemMessagePosterSaveGameTest {
  private final NodeBbForumPoster forum = mock(NodeBbForumPoster.class);

  @Test
  void forumPostHasTheSaveGame() {
    postToForum(Path.of("game.tsvg"));

    verify(forum).postTurnSummary(any(), any(), isNotNull());
  }

  @Test
  void forumPostWithoutSaveGameStillHasTheSummary() {
    postToForum(null);

    verify(forum).postTurnSummary(any(), any(), isNull());
  }

  @Test
  void saveGameIsIncludedByDefaultWhenTheGameHasNoSettingForIt() {
    assertThat(newPoster(new GameData()).includeSaveGameByDefault()).isTrue();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void saveGameIsIncludedByDefaultAsChosenInTheForumSetup(final boolean choice) {
    final GameData gameData = new GameData();
    gameData.getProperties().set(IForumPoster.INCLUDE_SAVEGAME, choice);

    assertThat(newPoster(gameData).includeSaveGameByDefault()).isEqualTo(choice);
  }

  private void postToForum(final Path saveGame) {
    final GameData gameData = new GameData();
    gameData.getProperties().set(IForumPoster.NAME, "some forum");
    gameData.getProperties().set(IForumPoster.TOPIC_ID, 5);
    final PbemMessagePoster poster = newPoster(gameData);
    poster.setTurnSummary("summary");
    poster.setSaveGame(saveGame);
    when(forum.postTurnSummary(any(), any(), any()))
        .thenReturn(CompletableFuture.completedFuture("Successfully posted!"));

    try (MockedStatic<NodeBbForumPoster> forums =
        mockStatic(NodeBbForumPoster.class, withSettings().mockMaker(MockMakers.INLINE))) {
      forums.when(() -> NodeBbForumPoster.newInstanceByName("some forum", 5)).thenReturn(forum);
      poster.post(event -> {}, "Turn Summary");
    }
  }

  private static PbemMessagePoster newPoster(final GameData gameData) {
    return new PbemMessagePoster(gameData, new GamePlayer("Germans", gameData), 3, "Turn Summary");
  }
}
