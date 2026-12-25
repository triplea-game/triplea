package games.strategy.engine.framework.ui.background;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.util.concurrent.Uninterruptibles;
import java.awt.BorderLayout;
import java.awt.Window;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
  void actionWithoutResultGoesOnAfterCancel() throws Exception {
    final CountDownLatch cancelled = new CountDownLatch(1);
    final CountDownLatch ended = new CountDownLatch(1);
    clickCancelOnceShown();

    BackgroundTaskRunner.runInBackground(
        "message",
        () -> {
          if (Interruptibles.await(cancelled)) {
            ended.countDown();
          }
        });
    cancelled.countDown();

    assertThat(ended.await(5, TimeUnit.SECONDS)).isTrue();
  }

  private static void clickCancelOnceShown() {
    final Timer timer = new Timer(50, null);
    timer.addActionListener(
        e ->
            Arrays.stream(Window.getWindows())
                .filter(window -> window instanceof WaitDialog && window.isVisible())
                .forEach(
                    window -> {
                      timer.stop();
                      final BorderLayout layout =
                          (BorderLayout) ((WaitDialog) window).getContentPane().getLayout();
                      ((JButton) layout.getLayoutComponent(BorderLayout.SOUTH)).doClick();
                    }));
    timer.start();
  }
}
