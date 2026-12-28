package games.strategy.engine.framework.startup.ui.posted.game.pbf;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Preconditions;
import com.google.common.base.Strings;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.startup.ui.posted.game.HelpTexts;
import games.strategy.engine.framework.startup.ui.posted.game.pbf.test.post.SwingTestPostProgressDisplayFactory;
import games.strategy.engine.framework.startup.ui.posted.game.pbf.test.post.TestPostAction;
import games.strategy.engine.framework.ui.background.BackgroundTaskRunner;
import games.strategy.engine.posted.game.pbf.IForumPoster;
import games.strategy.engine.posted.game.pbf.NodeBbForumPoster;
import games.strategy.engine.posted.game.pbf.NodeBbTokenGenerator;
import games.strategy.triplea.UrlConstants;
import games.strategy.triplea.settings.ClientSetting;
import java.nio.CharBuffer;
import java.util.Arrays;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;
import lombok.Getter;
import lombok.Setter;
import org.triplea.awt.OpenFileUtility;
import org.triplea.java.Interruptibles;
import org.triplea.java.Postconditions;
import org.triplea.java.StringUtils;
import org.triplea.java.ThreadRunner;
import org.triplea.java.ViewModelListener;
import org.triplea.java.collections.CollectionUtils;

class ForumPosterEditorViewModel {
  private static final int DUMMY_PASSWORD_LENGTH = 4;

  private final Runnable readyCallback;

  @Setter(onMethod_ = @VisibleForTesting)
  private BiConsumer<String, Integer> testPostAction =
      new TestPostAction(new SwingTestPostProgressDisplayFactory());

  @Setter private ViewModelListener<ForumPosterEditorViewModel> view;

  @Setter(onMethod_ = @VisibleForTesting)
  private BiConsumer<String, Integer> viewForumPostAction =
      (forumName, topicId) ->
          OpenFileUtility.openUrl(
              null, NodeBbForumPoster.newInstanceByName(forumName, topicId).getTopicUrl());

  private String forumSelection;
  @Getter private String topicId = "";
  @Setter @Getter private boolean attachSaveGameToSummary = true;
  @Setter @Getter private boolean alsoPostAfterCombatMove;
  @Getter private String forumUsername;
  private boolean forumTokenExists;
  private char[] tempPassword = new char[0];
  @Setter private String otpCode = "";
  @Setter private boolean rememberPassword;

  @Setter(onMethod_ = {@VisibleForTesting})
  private Supplier<NodeBbTokenGenerator> tokenGeneratorSupplier =
      () -> new NodeBbTokenGenerator(getForumUrl());

  ForumPosterEditorViewModel(final Runnable readyCallback) {
    this.readyCallback = readyCallback;
    rememberPassword = ClientSetting.rememberForumPassword.getValue().orElse(false);
    setForumSelection("");
  }

  ForumPosterEditorViewModel(final Runnable readyCallback, final GameProperties properties) {
    this.readyCallback = readyCallback;
    rememberPassword = ClientSetting.rememberForumPassword.getValue().orElse(false);
    populateFromGameProperties(properties);
  }

  void setForumPassword(final char[] password) {
    // Check if the password is a dummy. Document model events are only supposed
    // to fire if a user types and enters a valid password, in case an event from UI
    // was thrown from UI for another reason and the password field still has the
    // dummy password, then ignore it.
    if (isDummyPassword(password)) {
      return;
    }
    Arrays.fill(tempPassword, '\0');
    tempPassword = password;
    forumTokenExists =
        password.length > 0
            || getTokenSetting().getValue().map(token -> token.length > 0).orElse(false);
    readyCallback.run();
  }

  private NodeBbTokenGenerator.TokenInfo generateToken() {
    return tokenGeneratorSupplier
        .get()
        .generateToken(forumUsername, new String(tempPassword), Strings.emptyToNull(otpCode));
  }

  /**
   * Returns false if the player cancelled the login; the password is then kept for the next one.
   */
  boolean acquireTokenAndDeletePassword() {
    if (CharBuffer.wrap(tempPassword).chars().allMatch(c -> c == 0)) {
      return true;
    }
    final ClientSetting<char[]> tokenSetting = getTokenSetting();

    final ClientSetting<Integer> uidSetting = getUidSetting();

    // Testing doesn't support EDT on headless devices so we need the check
    final Optional<NodeBbTokenGenerator.TokenInfo> result =
        SwingUtilities.isEventDispatchThread()
            ? Interruptibles.awaitResult(
                    () ->
                        BackgroundTaskRunner.runInBackgroundAndReturn(
                            I18n.text("setup.ForumPosterEditorViewModel.loggingIn"),
                            this::generateToken))
                .result
            : Optional.of(generateToken());

    result.ifPresent(
        tokenInfo -> {
          // Only now, so that a login that fails or is cancelled leaves a token that works.
          ThreadRunner.runInNewThread(savedTokenRevocation());
          tokenSetting.setValueAndFlush(tokenInfo.getToken().toCharArray());
          uidSetting.setValueAndFlush(tokenInfo.getUserId());
          Arrays.fill(tempPassword, '\0');
        });
    return result.isPresent();
  }

  private ClientSetting<char[]> getTokenSetting() {
    return forumSelection.equals(NodeBbForumPoster.TRIPLEA_FORUM_DISPLAY_NAME)
        ? ClientSetting.tripleaForumToken
        : ClientSetting.aaForumToken;
  }

  private ClientSetting<Integer> getUidSetting() {
    return forumSelection.equals(NodeBbForumPoster.TRIPLEA_FORUM_DISPLAY_NAME)
        ? ClientSetting.tripleaForumUserId
        : ClientSetting.aaForumUserId;
  }

  private String getForumUrl() {
    return forumSelection.equals(NodeBbForumPoster.TRIPLEA_FORUM_DISPLAY_NAME)
        ? UrlConstants.TRIPLEA_FORUM
        : UrlConstants.AXIS_AND_ALLIES_FORUM;
  }

  private boolean isDummyPassword(final char[] password) {
    return password.length > 0 && CharBuffer.wrap(password).chars().allMatch(c -> c == '*');
  }

  void setForumUsername(final String username) {
    final ClientSetting<char[]> usernameSetting =
        forumSelection.equals(NodeBbForumPoster.TRIPLEA_FORUM_DISPLAY_NAME)
            ? ClientSetting.tripleaForumUsername
            : ClientSetting.aaForumUsername;

    usernameSetting.setValueAndFlush(username.toCharArray());
    forumUsername = username;
    readyCallback.run();
  }

  synchronized void setForumSelection(final String forumSelection) {
    final String previousForum = this.forumSelection;
    // if forumSelect is null or blank, default it to first forum selection option
    this.forumSelection =
        Optional.ofNullable(forumSelection)
            .filter(Predicate.not(String::isBlank))
            .orElse(CollectionUtils.getAny(getForumSelectionOptions()));
    Postconditions.assertState(
        this.forumSelection != null && !this.forumSelection.isBlank(),
        "Forum selection is driven by a drop-down to ensure user can never set it to null, "
            + "if setting to null from a game properties, we default to the first available "
            + "selection entry, forum selection should never be null or empty.");
    if (!this.forumSelection.equals(previousForum)) {
      // The password was typed for the previous forum, and must not be sent to this one.
      Arrays.fill(tempPassword, '\0');
    }
    forumUsername =
        this.forumSelection.equals(NodeBbForumPoster.TRIPLEA_FORUM_DISPLAY_NAME)
            ? ClientSetting.tripleaForumUsername.getValue().map(String::valueOf).orElse("")
            : ClientSetting.aaForumUsername.getValue().map(String::valueOf).orElse("");
    forumTokenExists = getTokenSetting().getValue().map(token -> token.length > 0).orElse(false);
    readyCallback.run();
  }

  /**
   * Returns a dummy password value that has the value of {@link #DUMMY_PASSWORD_LENGTH}. This
   * should only be used to set the UI text value and never used as the actual users password.
   */
  String getForumPassword() {
    return forumTokenExists ? "*".repeat(DUMMY_PASSWORD_LENGTH) : "";
  }

  public String getForumSelection() {
    Preconditions.checkNotNull(forumSelection, "Forum selection should never be null");
    return forumSelection;
  }

  synchronized void setTopicId(final String topicId) {
    if (this.topicId.equals(topicId)) {
      return;
    }

    this.topicId = topicId;
    readyCallback.run();
  }

  Iterable<String> getForumSelectionOptions() {
    final Iterable<String> selections = NodeBbForumPoster.availablePosters();
    Postconditions.assertState(selections.iterator().hasNext());
    return selections;
  }

  synchronized boolean areFieldsValid() {
    return isTopicIdValid() && isForumUsernameValid() && isForumPasswordValid();
  }

  String getForumProviderHelpText() {
    return forumSelection.equals(NodeBbForumPoster.TRIPLEA_FORUM_DISPLAY_NAME)
        ? HelpTexts.tripleaForum()
        : HelpTexts.axisAndAlliesForum();
  }

  boolean isForumPasswordValid() {
    return forumTokenExists;
  }

  boolean isForumUsernameValid() {
    return forumUsername != null && !forumUsername.isBlank();
  }

  boolean isViewForumPostButtonEnabled() {
    return isTopicIdValid();
  }

  boolean isTestForumPostButtonEnabled() {
    return areFieldsValid();
  }

  boolean isTopicIdValid() {
    return StringUtils.isPositiveInt(topicId);
  }

  public void populateFromGameProperties(final GameProperties properties) {
    setForumSelection((String) properties.get(IForumPoster.NAME));
    setTopicId(properties.get(IForumPoster.TOPIC_ID, ""));
    this.alsoPostAfterCombatMove = properties.get(IForumPoster.POST_AFTER_COMBAT, false);
    this.attachSaveGameToSummary = properties.get(IForumPoster.INCLUDE_SAVEGAME, true);
    Optional.ofNullable(view).ifPresent(v -> v.viewModelChanged(this));
  }

  synchronized void viewForumButtonClicked() {
    if (isTopicIdValid()) {
      viewForumPostAction.accept(forumSelection, Integer.parseInt(topicId));
    }
  }

  synchronized void testPostButtonClicked() {
    if (areFieldsValid() && acquireTokenAndDeletePassword()) {
      testPostAction.accept(forumSelection, Integer.parseInt(topicId));
    }
  }

  boolean shouldRevokeTokenOnShutdown() {
    return !rememberPassword;
  }

  void revokeToken() {
    savedTokenRevocation().run();
  }

  /** Reads the saved token at once, so that it can be replaced before it is revoked. */
  private Runnable savedTokenRevocation() {
    final Optional<char[]> token = getTokenSetting().getValue();
    final Optional<Integer> userId = getUidSetting().getValue();
    final NodeBbTokenGenerator tokenGenerator = tokenGeneratorSupplier.get();
    return () ->
        token.ifPresent(t -> userId.ifPresent(id -> tokenGenerator.revokeToken(new String(t), id)));
  }
}
