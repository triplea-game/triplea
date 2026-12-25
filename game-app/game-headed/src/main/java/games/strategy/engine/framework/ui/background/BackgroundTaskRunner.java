package games.strategy.engine.framework.ui.background;

import static com.google.common.base.Preconditions.checkNotNull;
import static com.google.common.base.Preconditions.checkState;

import com.google.common.base.Throwables;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import javax.swing.JFrame;
import javax.swing.SwingWorker;
import lombok.Getter;
import lombok.experimental.UtilityClass;
import org.triplea.java.Interruptibles;
import org.triplea.java.function.ThrowingSupplier;
import org.triplea.swing.SwingAction;

/** Provides methods for running tasks in the background to avoid blocking the UI. */
@UtilityClass
public final class BackgroundTaskRunner {
  @Getter private static JFrame mainFrame;

  public static void setMainFrame(final JFrame mainFrame) {
    checkState(BackgroundTaskRunner.mainFrame == null);
    BackgroundTaskRunner.mainFrame = mainFrame;
  }

  /**
   * Runs the specified action in the background without blocking the UI.
   *
   * <p>{@code backgroundAction} is run on a background (non-UI) thread. While the background action
   * is running, a dialog is displayed with the specified message. When the background action is
   * complete, the dialog is removed. If the user cancels, the dialog is removed at once, and the
   * background action goes on to its end, since stopping it halfway could leave broken files.
   *
   * @param message The message displayed to the user while the background action is running.
   * @param backgroundAction The action to run in the background.
   */
  public static void runInBackground(final String message, final Runnable backgroundAction) {
    Interruptibles.await(
        () ->
            SwingAction.invokeAndWait(
                () ->
                    Interruptibles.await(
                        () ->
                            runInBackgroundAndReturn(
                                message,
                                () -> {
                                  backgroundAction.run();
                                  return null;
                                },
                                null,
                                RuntimeException.class,
                                worker -> worker.cancel(false)))));
  }

  /**
   * Runs the specified action in the background without blocking the UI and returns the result of
   * that action.
   *
   * <p>{@code backgroundAction} is run on a background (non-UI) thread. While the background action
   * is running, a dialog is displayed with the specified message. When the background action is
   * complete, the dialog is removed and the value supplied by {@code backgroundAction} is returned.
   *
   * <p>If the user cancels, the dialog is removed and an {@code InterruptedException} is thrown at
   * once. The background action may go on for a while, and its result or exception is dropped. So
   * it should only return a result, and leave it to the caller to apply it.
   *
   * @param <T> The type of value supplied by the background action.
   * @param message The message displayed to the user while the background action is running.
   * @param backgroundAction The action to run in the background.
   * @return The value returned by {@code backgroundAction}.
   * @throws IllegalStateException If this method is not called from the EDT.
   * @throws InterruptedException If the user cancels, or if the UI thread is interrupted while
   *     waiting for the background action to complete.
   */
  public static <T> T runInBackgroundAndReturn(
      final String message, final Supplier<T> backgroundAction) throws InterruptedException {
    return runInBackgroundAndReturn(message, backgroundAction::get, null, RuntimeException.class);
  }

  public static <T> T runInBackgroundAndReturn(
      Consumer<T> runOnEdtBeforeDialogClose, String message, Supplier<T> backgroundAction)
      throws InterruptedException {
    return runInBackgroundAndReturn(
        message, backgroundAction::get, runOnEdtBeforeDialogClose, RuntimeException.class);
  }

  /**
   * Runs the specified action in the background without blocking the UI and returns the result of
   * that action or throws an exception if the background action fails.
   *
   * <p>{@code backgroundAction} is run on a background (non-UI) thread. While the background action
   * is running, a dialog is displayed with the specified message. When the background action is
   * complete, the dialog is removed and the value supplied by {@code backgroundAction} is returned.
   * If {@code backgroundAction} throws an exception, it will be re-thrown on the UI thread. See
   * {@link #runInBackgroundAndReturn(String, Supplier)} for what happens if the user cancels.
   *
   * @param <T> The type of value supplied by the background action.
   * @param <E> The type of exception thrown by the background action.
   * @param message The message displayed to the user while the background action is running.
   * @param backgroundAction The action to run in the background.
   * @param runOnEdtBeforeDialogClose Work to be done on EDT with the result, before closing the
   *     dialog. Some Swing operations can be slow (e.g. layout of lots of HTML like unit help), so
   *     this can be used to ensure we only close the progress dialog once this work has been done.
   * @param exceptionType The type of exception thrown by the background action.
   * @return The value returned by {@code backgroundAction}.
   * @throws IllegalStateException If this method is not called from the EDT.
   * @throws E If the background action fails.
   * @throws InterruptedException If the user cancels, or if the UI thread is interrupted while
   *     waiting for the background action to complete.
   */
  public static <T, E extends Exception> T runInBackgroundAndReturn(
      final String message,
      final ThrowingSupplier<T, E> backgroundAction,
      final Consumer<T> runOnEdtBeforeDialogClose,
      final Class<E> exceptionType)
      throws E, InterruptedException {
    return runInBackgroundAndReturn(
        message,
        backgroundAction,
        runOnEdtBeforeDialogClose,
        exceptionType,
        worker -> worker.cancel(true));
  }

  private static <T, E extends Exception> T runInBackgroundAndReturn(
      final String message,
      final ThrowingSupplier<T, E> backgroundAction,
      final Consumer<T> runOnEdtBeforeDialogClose,
      final Class<E> exceptionType,
      final Predicate<Future<T>> canceller)
      throws E, InterruptedException {
    checkNotNull(message);
    checkNotNull(backgroundAction);
    checkNotNull(exceptionType);

    final AtomicReference<T> resultRef = new AtomicReference<>();
    final AtomicReference<Throwable> exceptionRef = new AtomicReference<>();
    final AtomicReference<Runnable> cancelActionRef = new AtomicReference<>();
    final WaitDialog waitDialog =
        new WaitDialog(mainFrame, message, () -> cancelActionRef.get().run());
    final SwingWorker<T, Void> worker =
        new SwingWorker<>() {
          @Override
          protected T doInBackground() throws Exception {
            return backgroundAction.get();
          }

          @Override
          protected void done() {
            // A cancelled worker gets here once its action ends, long after the dialog was closed.
            if (isCancelled()) {
              return;
            }
            try {
              T t = get();
              resultRef.set(t);
              Optional.ofNullable(runOnEdtBeforeDialogClose).ifPresent(c -> c.accept(t));
            } catch (final ExecutionException e) {
              exceptionRef.set(e.getCause());
            } catch (final InterruptedException e) {
              Thread.currentThread().interrupt();
              exceptionRef.set(e);
            } finally {
              waitDialog.setVisible(false);
              waitDialog.dispose();
            }
          }
        };
    cancelActionRef.set(
        () -> {
          if (canceller.test(worker)) {
            waitDialog.dispose();
          }
        });
    worker.execute();
    // Our JDialog is modal, so setVisible is blocking here
    waitDialog.setVisible(true);

    if (worker.isCancelled()) {
      throw new InterruptedException("Task was cancelled by user");
    }
    final @Nullable Throwable exception = exceptionRef.get();
    if (exception != null) {
      Throwables.throwIfInstanceOf(exception, exceptionType);
      Throwables.throwIfInstanceOf(exception, InterruptedException.class);
      Throwables.throwIfUnchecked(exception);
      throw new AssertionError("unexpected checked exception", exception);
    }

    return resultRef.get();
  }
}
