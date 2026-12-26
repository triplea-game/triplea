package org.triplea.swing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.awt.Window;
import java.time.Duration;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.triplea.java.Interruptibles;
import org.triplea.java.concurrency.CountDownLatchHandler;
import org.triplea.test.common.swing.DisabledInHeadlessGraphicsEnvironment;

@ExtendWith(MockitoExtension.class)
final class EventThreadJOptionPaneTest {
  private static final Duration timeout = Duration.ofSeconds(5);

  @Spy private final CountDownLatchHandler latchHandler = new CountDownLatchHandler();

  @Test
  void testShouldRunSupplierOnEventDispatchThreadWhenNotCalledFromEventDispatchThread() {
    assertTimeoutPreemptively(
        timeout,
        () -> {
          final CountDownLatch latch = new CountDownLatch(1);
          final AtomicBoolean runOnEventDispatchThread = new AtomicBoolean(false);

          new Thread(
                  () -> {
                    EventThreadJOptionPane.invokeAndWait(
                        latchHandler,
                        () -> {
                          runOnEventDispatchThread.set(SwingUtilities.isEventDispatchThread());
                          return Optional.empty();
                        });
                    latch.countDown();
                  })
              .start();
          latch.await();

          assertThat(runOnEventDispatchThread.get()).isTrue();
        });
  }

  @Test
  void testShouldNotDeadlockWhenCalledFromEventDispatchThread() {
    assertTimeoutPreemptively(
        timeout,
        () -> {
          final CountDownLatch latch = new CountDownLatch(1);
          final AtomicBoolean run = new AtomicBoolean(false);

          SwingUtilities.invokeLater(
              () -> {
                EventThreadJOptionPane.invokeAndWait(
                    latchHandler,
                    () -> {
                      run.set(true);
                      return Optional.empty();
                    });
                latch.countDown();
              });
          latch.await();

          assertThat(run.get()).isTrue();
        });
  }

  @Test
  void testShouldReturnSupplierResult() {
    assertTimeoutPreemptively(
        timeout,
        () -> {
          final Object expectedResult = new Object();

          final Object actualResult =
              EventThreadJOptionPane.invokeAndWait(latchHandler, () -> Optional.of(expectedResult))
                  .get();

          assertThat(actualResult).isEqualTo(expectedResult);
        });
  }

  @Test
  void testShouldRegisterAndUnregisterLatchWithLatchHandler() {
    assertTimeoutPreemptively(
        timeout,
        () -> {
          EventThreadJOptionPane.invokeAndWait(
              latchHandler, (Supplier<Optional<Object>>) Optional::empty);

          verify(latchHandler, times(1)).addShutdownLatch(any(CountDownLatch.class));
          verify(latchHandler, times(1)).removeShutdownLatch(any(CountDownLatch.class));
        });
  }

  @Test
  void testShouldReturnIntSupplierResult() {
    assertTimeoutPreemptively(
        timeout,
        () -> {
          final int expectedResult = 42;

          final int actualResult =
              EventThreadJOptionPane.invokeAndWait(latchHandler, () -> expectedResult);

          assertThat(actualResult).isEqualTo(expectedResult);
        });
  }

  @Test
  void optionDialogReturnsClosedOptionWhenGameEndsWithoutAnAnswer() {
    assertTimeoutPreemptively(
        timeout,
        () -> {
          final CountDownLatch dialogClosed = new CountDownLatch(1);
          try {
            final int result =
                EventThreadJOptionPane.invokeAndWait(
                    latchHandler,
                    () -> {
                      latchHandler.shutDown();
                      Interruptibles.await(dialogClosed);
                      return JOptionPane.OK_OPTION;
                    });

            assertThat(result).isEqualTo(JOptionPane.CLOSED_OPTION);
          } finally {
            dialogClosed.countDown();
          }
        });
  }

  @ExtendWith(DisabledInHeadlessGraphicsEnvironment.class)
  @Nested
  final class ShowConfirmDialog {
    private final CountDownLatchHandler gameLatchHandler = new CountDownLatchHandler(false);

    @Test
    void returnsFalseAndClosesDialogWhenGameEndsWithoutAnAnswer() throws Exception {
      final Future<Boolean> answer = askOffEventDispatchThread("Attack submarines?");
      final JDialog dialog = awaitOpenDialog("Attack submarines?");

      gameLatchHandler.shutDown();

      assertThat(answer.get(5, TimeUnit.SECONDS)).isFalse();
      SwingUtilities.invokeAndWait(() -> assertThat(dialog.isDisplayable()).isFalse());
    }

    @Test
    void returnsTrueWhenUserConfirms() throws Exception {
      final Future<Boolean> answer = askOffEventDispatchThread("Attack transports?");
      final JDialog dialog = awaitOpenDialog("Attack transports?");

      SwingUtilities.invokeAndWait(
          () ->
              ((JOptionPane) dialog.getContentPane().getComponent(0))
                  .setValue(JOptionPane.YES_OPTION));

      assertThat(answer.get(5, TimeUnit.SECONDS)).isTrue();
      SwingUtilities.invokeAndWait(() -> assertThat(dialog.isDisplayable()).isFalse());
    }

    private Future<Boolean> askOffEventDispatchThread(final String title) {
      return CompletableFuture.supplyAsync(
          () ->
              EventThreadJOptionPane.showConfirmDialog(
                  null,
                  "message",
                  title,
                  EventThreadJOptionPane.ConfirmDialogType.YES_NO,
                  gameLatchHandler));
    }

    private JDialog awaitOpenDialog(final String title) {
      return Awaitility.await("open dialog: " + title)
          .atMost(timeout)
          .until(() -> findOpenDialog(title), Optional::isPresent)
          .orElseThrow();
    }

    private Optional<JDialog> findOpenDialog(final String title) {
      return Arrays.stream(Window.getWindows())
          .filter(JDialog.class::isInstance)
          .map(JDialog.class::cast)
          .filter(dialog -> dialog.isVisible() && title.equals(dialog.getTitle()))
          .findFirst();
    }
  }
}
