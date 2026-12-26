package games.strategy.engine.framework.save.game;

import games.strategy.engine.framework.I18n;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

/** Tells the player about saves that could not be written while the program exits. */
@Slf4j
@UtilityClass
public class LostSavesDialog {
  /** The program ends after that, even if nobody is there to close the dialog. */
  private static final Duration MAX_TIME = Duration.ofMinutes(1);

  /** Returns once the player has closed the dialog, or after a minute. */
  public static void showAndWait(final String message) {
    log.info(message);
    if (SwingUtilities.isEventDispatchThread()) {
      show(message);
      return;
    }
    // The event thread may be blocked, eg: because it waits for the thread that exits.
    CompletableFuture.runAsync(() -> show(message), SwingUtilities::invokeLater)
        .completeOnTimeout(null, MAX_TIME.toMillis(), TimeUnit.MILLISECONDS)
        .join();
  }

  private static void show(final String message) {
    final JDialog dialog =
        new JOptionPane(message, JOptionPane.ERROR_MESSAGE)
            .createDialog(I18n.text("game.LostSavesDialog.title"));
    dialog.setAlwaysOnTop(true);
    final Timer timer = new Timer((int) MAX_TIME.toMillis(), e -> dialog.dispose());
    timer.setRepeats(false);
    timer.start();
    dialog.setVisible(true);
    timer.stop();
    dialog.dispose();
  }
}
