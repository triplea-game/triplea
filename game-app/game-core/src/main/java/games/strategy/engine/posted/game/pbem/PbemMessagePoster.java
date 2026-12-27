package games.strategy.engine.posted.game.pbem;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.engine.framework.GameDataFileUtils;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.posted.game.pbf.IForumPoster;
import games.strategy.engine.posted.game.pbf.NodeBbForumPoster;
import games.strategy.engine.posted.game.pbf.NodeBbForumPoster.SaveGameParameter;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NonNls;

/**
 * This class is responsible for posting turn summary and email at the end of each round in a PBEM
 * game. A new instance is created at end of turn, based on the Email and a forum poster stored in
 * the game data.
 */
@Slf4j
public class PbemMessagePoster {
  /** Titles of posts. They are also part of the post itself, which is in English. */
  @NonNls public static final String TURN_SUMMARY = "Turn Summary";

  @NonNls public static final String MOVE_SUMMARY = "Move Summary";

  private final GameProperties gameProperties;
  private Path saveGameFile = null;
  private String turnSummary = null;
  private String turnSummaryRef = null;
  private String emailSendStatus;
  private String emailSendStatusText;
  private final GamePlayer currentPlayer;
  private final int roundNumber;
  private final String gameNameAndInfo;

  public PbemMessagePoster(
      final GameData gameData,
      final GamePlayer currentPlayer,
      final int roundNumber,
      final String title) {
    this.currentPlayer = currentPlayer;
    this.roundNumber = roundNumber;
    gameProperties = gameData.getProperties();
    gameNameAndInfo = "TripleA " + title + " for game: " + gameData.getGameName();
  }

  /** Returns the title of a post in the language of the UI. */
  public static String getDisplayTitle(final String title) {
    return switch (title) {
      case TURN_SUMMARY -> I18n.text("setup.PbemMessagePoster.turnSummary");
      case MOVE_SUMMARY -> I18n.text("setup.PbemMessagePoster.moveSummary");
      case "Manual Gamesave Post" -> I18n.text("setup.PbemMessagePoster.manualSaveGamePost");
      default -> title;
    };
  }

  public boolean hasMessengers() {
    return gameProperties.get(IForumPoster.NAME) != null
        || gameProperties.get(IEmailSender.SUBJECT) != null;
  }

  public static boolean gameDataHasPlayByEmailOrForumMessengers(final GameState gameData) {
    return gameData != null
        && (gameData.getProperties().get(IForumPoster.NAME) != null
            || gameData.getProperties().get(IEmailSender.SUBJECT) != null);
  }

  /** Sets the save game to send along with the summary, or null to send none. */
  public void setSaveGame(final @Nullable Path saveGameFile) {
    this.saveGameFile = saveGameFile;
  }

  /**
   * Post summary to form and/or email.
   *
   * @param historyEvents gets the text of an event for each action performed, for the history.
   * @return true if the summary was posted and no post failed
   */
  public boolean post(final Consumer<String> historyEvents, final String title) {
    final Optional<NodeBbForumPoster> forumPoster = newForumPoster();
    final StringBuilder saveGameSb = new StringBuilder().append("triplea_");

    if (forumPoster.isPresent()) {
      saveGameSb.append(gameProperties.get(IForumPoster.TOPIC_ID)).append("_");
    }
    saveGameSb
        .append(roundNumber)
        .append(currentPlayer.getName(), 0, Math.min(3, currentPlayer.getName().length() - 1));
    final String saveGameName = GameDataFileUtils.addExtension(saveGameSb.toString());
    CompletableFuture<String> forumSuccess = null;
    if (forumPoster.isPresent()) {
      try {
        forumSuccess =
            forumPoster
                .get()
                .postTurnSummary(
                    (gameNameAndInfo + "\n\n" + turnSummary),
                    "TripleA " + title + ": " + currentPlayer.getName() + " round " + roundNumber,
                    saveGameFile == null
                        ? null
                        : SaveGameParameter.builder()
                            .path(saveGameFile)
                            .displayName(saveGameName)
                            .build());
        final AtomicBoolean success = new AtomicBoolean(false);
        turnSummaryRef =
            forumSuccess
                .exceptionally(
                    e -> {
                      ForumPostErrorHandler.handle(e);
                      return null;
                    })
                .whenComplete((v1, v2) -> success.set(true))
                .get();
        if (!success.get()) {
          return false;
        }

        if (turnSummaryRef != null) {
          historyEvents.accept("Turn Summary: " + turnSummaryRef);
        }
      } catch (final Exception e) {
        log.error("Failed to post game to forum", e);
      }
    }
    final Optional<IEmailSender> emailSender = newEmailSender();
    final boolean emailSuccess =
        emailSender
            .map(
                sender -> {
                  try {
                    sender.sendEmail(
                        currentPlayer.getName() + " - round " + roundNumber,
                        convertToHtml((gameNameAndInfo + "\n\n" + turnSummary)),
                        saveGameFile,
                        saveGameName);
                    emailSendStatus =
                        "Success, sent to " + gameProperties.get(IEmailSender.RECIPIENTS);
                    emailSendStatusText =
                        I18n.text(
                            "setup.PbemMessagePoster.result.email.sent",
                            gameProperties.get(IEmailSender.RECIPIENTS));
                    return true;
                  } catch (final IOException e) {
                    emailSendStatus = "Failed! Error " + e.getMessage();
                    emailSendStatusText =
                        I18n.text("setup.PbemMessagePoster.result.email.failed", e.getMessage());
                    log.error("Failed to send game via email", e);
                    return false;
                  }
                })
            .orElse(false);
    // The future stays null if posting threw an exception.
    final boolean forumPosted = forumSuccess != null && !forumSuccess.isCompletedExceptionally();
    final StringBuilder sb = new StringBuilder("Post Turn Summary");
    if (forumPoster.isPresent()) {
      sb.append(" to ")
          .append(gameProperties.get(IForumPoster.NAME))
          .append(" success = ")
          .append(forumPosted);
    }
    if (emailSender.isPresent()) {
      sb.append(forumPoster.isPresent() ? " and to " : " to ");
      sb.append(gameProperties.get(IEmailSender.RECIPIENTS))
          .append(" success = ")
          .append(emailSuccess);
    }
    historyEvents.accept(sb.toString());
    final boolean forumFailed = forumPoster.isPresent() && !forumPosted;
    final boolean emailFailed = emailSender.isPresent() && !emailSuccess;
    return (forumPosted || emailSuccess) && !forumFailed && !emailFailed;
  }

  private Optional<NodeBbForumPoster> newForumPoster() {
    final String name = gameProperties.get(IForumPoster.NAME, "");
    if (name.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(
        NodeBbForumPoster.newInstanceByName(name, gameProperties.get(IForumPoster.TOPIC_ID, 0)));
  }

  private Optional<IEmailSender> newEmailSender() {
    final String subject = gameProperties.get(IEmailSender.SUBJECT, "");
    if (subject.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(
        IEmailSender.newInstance(subject, gameProperties.get(IEmailSender.RECIPIENTS, "")));
  }

  /**
   * Converts text to html, by transforming \n to &lt;br/&gt;.
   *
   * @param string the string to transform
   * @return the transformed string
   */
  private static String convertToHtml(final String string) {
    return "<pre><br/>" + string.replaceAll("\n", "<br/>") + "<br/></pre>";
  }

  public boolean alsoPostMoveSummary() {
    return gameProperties.get(
        IForumPoster.POST_AFTER_COMBAT, gameProperties.get(IEmailSender.POST_AFTER_COMBAT, false));
  }

  /** Only the forum setup has this setting; an email game always starts with the save included. */
  public boolean includeSaveGameByDefault() {
    return gameProperties.get(IForumPoster.INCLUDE_SAVEGAME, true);
  }

  public GameProperties getGameProperties() {
    return gameProperties;
  }

  public void setTurnSummary(final String turnSummary) {
    this.turnSummary = turnSummary;
  }

  public String getTurnSummaryRef() {
    return turnSummaryRef;
  }

  public String getEmailSendStatus() {
    return emailSendStatus;
  }

  /** Returns the email status in the language of the UI. */
  public String getEmailSendStatusText() {
    return emailSendStatusText;
  }
}
