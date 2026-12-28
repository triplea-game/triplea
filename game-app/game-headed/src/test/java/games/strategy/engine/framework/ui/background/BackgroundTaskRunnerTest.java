package games.strategy.engine.framework.ui.background;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.util.concurrent.Uninterruptibles;
import java.awt.BorderLayout;
import java.awt.Window;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.Timer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.triplea.java.Interruptibles;
import org.triplea.swing.SwingAction;
import org.triplea.test.common.swing.DisabledInHeadlessGraphicsEnvironment;

@ExtendWith(DisabledInHeadlessGraphicsEnvironment.class)
@Timeout(20)
class BackgroundTaskRunnerTest {
  @Test
  void cancelDoesNotWaitForTheResult() throws Exception {
    final CountDownLatch serverAnswers = new CountDownLatch(1);
    clickCancelOnceShown();

    final Interruptibles.Result<String> result =
        SwingAction.invokeAndWaitResult(
            () ->
                Interruptibles.awaitResult(
                    () ->
                        BackgroundTaskRunner.runInBackgroundAndReturn(
                            "message",
                            () -> {
                              Uninterruptibles.awaitUninterruptibly(serverAnswers);
                              return "late result";
                            })));

    assertThat(result.completed).isFalse();
    serverAnswers.countDown();
  }

  @Test
  void actionWithoutResultCannotBeCancelled() {
    final AtomicReference<WaitDialog> dialog = new AtomicReference<>();

    BackgroundTaskRunner.runInBackground(
        "message",
        // Runs on the UI thread, thus once the dialog is shown.
        () ->
            Interruptibles.await(
                () -> SwingAction.invokeAndWait(() -> dialog.set(shownDialog().orElseThrow()))));

    assertThat(cancelButton(dialog.get())).isEmpty();
  }

  private static void clickCancelOnceShown() {
    final Timer timer = new Timer(50, null);
    timer.addActionListener(
        e ->
            shownDialog()
                .ifPresent(
                    dialog -> {
                      timer.stop();
                      cancelButton(dialog).orElseThrow().doClick();
                    }));
    timer.start();
  }

  private static Optional<WaitDialog> shownDialog() {
    return Arrays.stream(Window.getWindows())
        .filter(window -> window instanceof WaitDialog && window.isVisible())
        .map(WaitDialog.class::cast)
        .findAny();
  }

  private static Optional<JButton> cancelButton(final WaitDialog dialog) {
    final BorderLayout layout = (BorderLayout) dialog.getContentPane().getLayout();
    return Optional.ofNullable((JButton) layout.getLayoutComponent(BorderLayout.SOUTH));
  }
}
