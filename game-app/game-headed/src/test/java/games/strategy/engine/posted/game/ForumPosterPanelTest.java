package games.strategy.engine.posted.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.GameData;
import games.strategy.engine.posted.game.pbem.HeadedTurnPoster;
import games.strategy.engine.posted.game.pbem.PbemMessagePoster;
import games.strategy.triplea.delegate.remote.IAbstractForumPosterDelegate;
import games.strategy.triplea.ui.TripleAFrame;
import games.strategy.triplea.ui.panels.map.MapPanel;
import games.strategy.triplea.xml.TestMapGameData;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockMakers;
import org.mockito.MockSettings;
import org.mockito.Mockito;
import org.triplea.test.common.swing.DisabledInHeadlessGraphicsEnvironment;

class ForumPosterPanelTest {
  private final AtomicInteger stepsEnded = new AtomicInteger();
  private final AbstractForumPosterPanel panel =
      new MoveForumPosterPanel(
          new GameData(),
          mock(MapPanel.class, Mockito.withSettings().mockMaker(MockMakers.INLINE))) {
        private static final long serialVersionUID = 1L;

        @Override
        protected void endStep() {
          stepsEnded.incrementAndGet();
        }
      };

  @Test
  void doneEndsTheStepAtOnceIfNothingIsBeingPosted() throws Exception {
    clickDone();

    assertThat(stepsEnded).hasValue(1);
  }

  @Test
  void doneEndsTheStepOnceThePostThatIsUnderWayHasBeenRecorded() throws Exception {
    final CompletableFuture<Void> posting = new CompletableFuture<>();
    panel.forumPosterComponent.setPosting(posting);
    clickDone();
    clickDone();
    assertThat(stepsEnded).hasValue(0);

    posting.complete(null);
    // returns once the panel's queued work has run
    SwingUtilities.invokeAndWait(() -> {});

    assertThat(stepsEnded).hasValue(1);
  }

  @Test
  @ExtendWith(DisabledInHeadlessGraphicsEnvironment.class)
  void componentKnowsOfThePostThatItsButtonStarts() throws Exception {
    final CompletableFuture<Void> posting = new CompletableFuture<>();
    final var component =
        new ForumPosterComponent(TestMapGameData.MINIMAP.getGameData(), () -> {}, "Turn Summary");
    final Supplier<MockSettings> inline = () -> Mockito.withSettings().mockMaker(MockMakers.INLINE);
    try (var turnPoster = Mockito.mockStatic(HeadedTurnPoster.class, inline.get())) {
      turnPoster
          .when(
              () ->
                  HeadedTurnPoster.postTurn(
                      any(), any(), any(), anyBoolean(), any(), any(), any(), any()))
          .thenReturn(posting);
      component.layoutComponents(
          mock(PbemMessagePoster.class, inline.get()),
          mock(IAbstractForumPosterDelegate.class),
          null,
          false,
          false);
      // A mock can't be the owner of the window for the history, which is made above
      final Field frame = ForumPosterComponent.class.getDeclaredField("frame");
      frame.setAccessible(true);
      frame.set(component, mock(TripleAFrame.class, inline.get()));

      Arrays.stream(component.getComponents())
          .filter(c -> c instanceof JButton button && button.getText().equals("Post Turn Summary"))
          .forEach(button -> ((JButton) button).doClick());
    }

    assertThat(component.getPosting()).isSameAs(posting);
  }

  private void clickDone() throws Exception {
    SwingUtilities.invokeAndWait(panel::performDone);
  }
}
