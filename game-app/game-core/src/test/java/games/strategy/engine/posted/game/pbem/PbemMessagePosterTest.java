package games.strategy.engine.posted.game.pbem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.history.IDelegateHistoryWriter;
import games.strategy.engine.posted.game.pbf.IForumPoster;
import games.strategy.engine.posted.game.pbf.NodeBbForumPoster;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;
import org.mockito.MockedStatic;

class PbemMessagePosterTest {
  private final GameData gameData = new GameData();
  private final IDelegateHistoryWriter history = mock(IDelegateHistoryWriter.class);
  private final NodeBbForumPoster forum = mock(NodeBbForumPoster.class);
  private final IEmailSender email = mock(IEmailSender.class);

  @Test
  void forumOnlyGameSucceedsWhenThePostGoesThrough() {
    playByForum();
    forumAnswers(CompletableFuture.completedFuture("Successfully posted!"));

    assertThat(post()).isTrue();
    verify(history).startEvent("Post Turn Summary to some forum success = true");
  }

  @Test
  void forumOnlyGameFailsWhenTheForumRefusesThePost() {
    playByForum();
    forumAnswers(CompletableFuture.failedFuture(new IOException("no connection")));

    assertThat(post()).isFalse();
    verify(history).startEvent("Post Turn Summary to some forum success = false");
  }

  @Test
  void forumOnlyGameFailsWhenPostingThrows() {
    playByForum();
    when(forum.postTurnSummary(any(), any(), any())).thenThrow(new IllegalArgumentException());

    assertThat(post()).isFalse();
    verify(history).startEvent("Post Turn Summary to some forum success = false");
  }

  @Test
  void emailOnlyGameSucceedsWhenTheEmailIsSent() {
    playByEmail();

    assertThat(post()).isTrue();
    verify(history).startEvent("Post Turn Summary to ann@example.com success = true");
  }

  @Test
  void emailOnlyGameFailsWhenTheEmailIsNotSent() throws Exception {
    playByEmail();
    emailFails();

    assertThat(post()).isFalse();
    verify(history).startEvent("Post Turn Summary to ann@example.com success = false");
  }

  @Test
  void forumAndEmailGameSucceedsWhenBothGoThrough() {
    playByForum();
    playByEmail();
    forumAnswers(CompletableFuture.completedFuture("Successfully posted!"));

    assertThat(post()).isTrue();
    verify(history)
        .startEvent(
            "Post Turn Summary to some forum success = true"
                + " and to ann@example.com success = true");
  }

  @Test
  void forumAndEmailGameFailsWhenOnlyTheForumFails() {
    playByForum();
    playByEmail();
    forumAnswers(CompletableFuture.failedFuture(new IOException("no connection")));

    assertThat(post()).isFalse();
    verify(history)
        .startEvent(
            "Post Turn Summary to some forum success = false"
                + " and to ann@example.com success = true");
  }

  @Test
  void forumAndEmailGameFailsWhenOnlyTheEmailFails() throws Exception {
    playByForum();
    playByEmail();
    forumAnswers(CompletableFuture.completedFuture("Successfully posted!"));
    emailFails();

    assertThat(post()).isFalse();
    verify(history)
        .startEvent(
            "Post Turn Summary to some forum success = true"
                + " and to ann@example.com success = false");
  }

  /** With emails turned off, the subject may be left empty, and is then stored as "". */
  @Test
  void emailGameWithoutSubjectHasPostedNothing() {
    gameData.getProperties().set(IEmailSender.SUBJECT, "");

    assertThat(post()).isFalse();
  }

  private void playByForum() {
    gameData.getProperties().set(IForumPoster.NAME, "some forum");
    gameData.getProperties().set(IForumPoster.TOPIC_ID, 5);
  }

  private void playByEmail() {
    gameData.getProperties().set(IEmailSender.SUBJECT, "our game");
    gameData.getProperties().set(IEmailSender.RECIPIENTS, "ann@example.com");
  }

  private void forumAnswers(final CompletableFuture<String> answer) {
    when(forum.postTurnSummary(any(), any(), any())).thenReturn(answer);
  }

  private void emailFails() throws IOException {
    doThrow(new IOException("no connection")).when(email).sendEmail(any(), any(), any(), any());
  }

  private boolean post() {
    final PbemMessagePoster poster =
        new PbemMessagePoster(gameData, new GamePlayer("Germans", gameData), 3, "Turn Summary");
    poster.setTurnSummary("summary");
    poster.setSaveGame(Path.of("game.tsvg"));
    try (MockedStatic<NodeBbForumPoster> forums =
            mockStatic(NodeBbForumPoster.class, withSettings().mockMaker(MockMakers.INLINE));
        MockedStatic<IEmailSender> emails =
            mockStatic(IEmailSender.class, withSettings().mockMaker(MockMakers.INLINE))) {
      forums.when(() -> NodeBbForumPoster.newInstanceByName(any(), anyInt())).thenReturn(forum);
      emails.when(() -> IEmailSender.newInstance(any(), any())).thenReturn(email);
      return poster.post(history::startEvent, "Turn Summary");
    }
  }
}
