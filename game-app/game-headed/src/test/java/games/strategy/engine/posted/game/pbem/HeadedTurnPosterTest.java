package games.strategy.engine.posted.game.pbem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.framework.IGame;
import games.strategy.triplea.delegate.remote.IAbstractForumPosterDelegate;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class HeadedTurnPosterTest {
  @Test
  void delegateRecordsWhatWasPostedAndWhetherItWorked() {
    final PbemMessagePoster poster = mock(PbemMessagePoster.class);
    when(poster.post(any(), anyString()))
        .thenAnswer(
            invocation -> {
              final Consumer<String> historyEvents = invocation.getArgument(0);
              historyEvents.accept("Turn Summary: 1234");
              historyEvents.accept("Post Turn Summary to a forum");
              return false;
            });
    final var delegate = mock(IAbstractForumPosterDelegate.class);

    final var result =
        HeadedTurnPoster.postAndRecord(
            poster, "Turn Summary", "Germans buy 2 infantry", true, delegate, mock(IGame.class));

    assertThat(result.isOk()).isFalse();
    final var calls = inOrder(delegate);
    calls.verify(delegate).setHasPostedTurnSummary(true);
    calls
        .verify(delegate)
        .recordTurnSummary(List.of("Turn Summary: 1234", "Post Turn Summary to a forum"));
    calls.verify(delegate).setHasPostedTurnSummary(false);
  }

  @Test
  void nothingIsPostedWithoutTheSaveGameThatThePlayerAskedFor() throws Exception {
    final var poster = mock(PbemMessagePoster.class);
    final var delegate = mock(IAbstractForumPosterDelegate.class);
    final var game = mock(IGame.class);
    doThrow(new IllegalStateException("busy")).when(game).saveGameForOtherPlayers(any());

    final var result =
        HeadedTurnPoster.postAndRecord(
            poster, "Turn Summary", "Germans buy 2 infantry", true, delegate, game);

    assertThat(result).isEqualTo(new HeadedTurnPoster.Result(false, false));
    assertThat(HeadedTurnPoster.describeResult(result, poster))
        .contains("the save game could not be written");
    assertThat(HeadedTurnPoster.describeResultForPlayer(result, poster))
        .contains("the save game could not be written");
    verify(poster, never()).post(any(), any());
    verify(delegate).setHasPostedTurnSummary(false);
  }
}
