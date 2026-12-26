package games.strategy.engine.posted.game.pbem;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.engine.framework.GameDataFileUtils;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.IGame;
import games.strategy.engine.posted.game.pbf.IForumPoster;
import games.strategy.triplea.delegate.remote.IAbstractForumPosterDelegate;
import games.strategy.triplea.ui.history.HistoryLog;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import org.triplea.java.ThreadRunner;
import org.triplea.swing.DialogBuilder;
import org.triplea.swing.ProgressWindow;

/**
 * The Swing side of PBEM/PBF posting: user prompts and progress around {@link PbemMessagePoster}.
 */
@Slf4j
public final class HeadedTurnPoster {
  private HeadedTurnPoster() {}

  /** Shows a failed forum post to the user; registered with {@link ForumPostErrorHandler}. */
  public static void showForumPostError(final Throwable error) {
    DialogBuilder.builder()
        .parent(null)
        .title(I18n.text("setup.PbemMessagePoster.forumError.title"))
        .errorMessage(error.getMessage())
        .showDialog();
  }

  /**
   * Posts a game turn summary (and optionally the associated save game) to the specified email
   * service (if provided) and forum (if provided). The user is first prompted to confirm they wish
   * to perform the action before the turn is posted.
   *
   * @return Completes once the delegate has recorded the outcome, or at once if the user declines.
   *     Never fails.
   */
  public static CompletableFuture<Void> postTurn(
      final PbemMessagePoster poster,
      final String title,
      final HistoryLog historyLog,
      final boolean includeSaveGame,
      final IAbstractForumPosterDelegate postingDelegate,
      final JFrame frame,
      final IGame game,
      final JComponent postButton) {
    final GameProperties gameProperties = poster.getGameProperties();
    final String displayTitle = PbemMessagePoster.getDisplayTitle(title);
    final String displayName = gameProperties.get(IForumPoster.NAME, "");
    final StringBuilder sb = new StringBuilder();
    if (!displayName.isEmpty()) {
      sb.append(
              includeSaveGame
                  ? I18n.text(
                      "setup.PbemMessagePoster.confirm.postWithSaveGame", displayTitle, displayName)
                  : I18n.text("setup.PbemMessagePoster.confirm.post", displayTitle, displayName))
          .append("\n");
    }
    final String opponent = gameProperties.get(IEmailSender.RECIPIENTS, "");
    if (!opponent.isEmpty()) {
      sb.append(I18n.text("setup.PbemMessagePoster.confirm.email", opponent)).append("\n");
    }
    final int choice =
        JOptionPane.showConfirmDialog(
            frame,
            sb.toString(),
            I18n.text("setup.PbemMessagePoster.confirm.title", displayTitle),
            JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE,
            null);
    if (choice == 0) {
      if (postButton != null) {
        postButton.setEnabled(false);
      }
      final ProgressWindow progressWindow =
          new ProgressWindow(frame, I18n.text("setup.PbemMessagePoster.posting", displayTitle));
      progressWindow.setVisible(true);
      final Runnable post =
          () -> {
            final Result result =
                postAndRecord(
                    poster, title, historyLog.toString(), includeSaveGame, postingDelegate, game);
            // the history log is in English, like the posts
            historyLog.append(describeResult(result, poster));
            historyLog.append("\n");
            if (historyLog.isVisible()) {
              historyLog.setVisible(true);
            }
            progressWindow.setVisible(false);
            progressWindow.removeAll();
            progressWindow.dispose();
            final String finalMessage = describeResultForPlayer(result, poster);
            SwingUtilities.invokeLater(
                () -> {
                  if (postButton != null) {
                    postButton.setEnabled(!result.isOk());
                  }
                  JOptionPane.showMessageDialog(
                      frame,
                      finalMessage,
                      I18n.text("setup.PbemMessagePoster.result.title", displayTitle),
                      result.isOk() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.ERROR_MESSAGE);
                });
          };
      return CompletableFuture.runAsync(post, ThreadRunner::runInNewThread)
          .exceptionally(
              e -> {
                log.error("Failed to post " + title, e);
                return null;
              });
    }
    return CompletableFuture.completedFuture(null);
  }

  record Result(boolean isTried, boolean isOk) {}

  @VisibleForTesting
  static String describeResult(final Result result, final PbemMessagePoster poster) {
    if (!result.isTried()) {
      return "\nNothing was posted: the save game could not be written.";
    }
    final GameProperties gameProperties = poster.getGameProperties();
    final StringBuilder sb = new StringBuilder();
    if (gameProperties.get(IForumPoster.NAME) != null && poster.getTurnSummaryRef() != null) {
      sb.append("\nSummary Text: ").append(poster.getTurnSummaryRef());
    }
    if (gameProperties.get(IEmailSender.SUBJECT) != null) {
      sb.append("\nEmails: ").append(poster.getEmailSendStatus());
    }
    return sb.toString();
  }

  /** Says the same as {@link #describeResult}, in the language of the player. */
  @VisibleForTesting
  static String describeResultForPlayer(final Result result, final PbemMessagePoster poster) {
    if (!result.isTried()) {
      return "\n" + I18n.text("setup.PbemMessagePoster.result.notSaved");
    }
    final GameProperties gameProperties = poster.getGameProperties();
    final StringBuilder sb = new StringBuilder();
    if (gameProperties.get(IForumPoster.NAME) != null && poster.getTurnSummaryRef() != null) {
      sb.append("\n").append(I18n.text("setup.PbemMessagePoster.result.forum"));
    }
    if (gameProperties.get(IEmailSender.SUBJECT) != null) {
      sb.append("\n")
          .append(
              I18n.text("setup.PbemMessagePoster.result.email", poster.getEmailSendStatusText()));
    }
    return sb.toString();
  }

  /**
   * Posts from this computer, which has the save game and the account to post with, and has the
   * delegate record the outcome. Nothing is posted without the save game that the player asked for.
   */
  @VisibleForTesting
  static Result postAndRecord(
      final PbemMessagePoster poster,
      final String title,
      final String turnSummary,
      final boolean includeSaveGame,
      @Nullable final IAbstractForumPosterDelegate postingDelegate,
      final IGame game) {
    boolean isTried = false;
    boolean isOk = false;
    Path saveGameFile = null;
    final List<String> historyEvents = new ArrayList<>();
    if (postingDelegate != null) {
      postingDelegate.setHasPostedTurnSummary(true);
    }
    try {
      if (includeSaveGame) {
        saveGameFile = Files.createTempFile("triplea", GameDataFileUtils.getExtension());
        game.saveGameForOtherPlayers(saveGameFile);
      }
      poster.setSaveGame(saveGameFile);
      poster.setTurnSummary(turnSummary);
      isTried = true;
      isOk = poster.post(historyEvents::add, title);
    } catch (final Exception e) {
      log.error(isTried ? "Failed to post save game to forum" : "Failed to create save game", e);
    }
    if (postingDelegate != null) {
      try {
        postingDelegate.recordTurnSummary(historyEvents);
        postingDelegate.setHasPostedTurnSummary(isOk);
      } catch (final RuntimeException e) {
        // eg: the game has ended meanwhile. The post itself can still have succeeded, and
        // the player must not be told to repeat it.
        log.warn("Failed to add the turn summary to the history of the game", e);
      }
    }
    if (saveGameFile != null) {
      try {
        Files.delete(saveGameFile);
      } catch (final IOException e) {
        log.warn("Could not delete file " + saveGameFile.toAbsolutePath(), e);
      }
    }
    return new Result(isTried, isOk);
  }
}
