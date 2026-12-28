package games.strategy.engine.framework.startup.ui.posted.game.pbf;

import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.startup.ui.posted.game.HelpTexts;
import games.strategy.triplea.settings.BooleanClientSettingPersistence;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import org.triplea.java.ViewModelListener;
import org.triplea.swing.DocumentListenerBuilder;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.JCheckBoxBuilder;
import org.triplea.swing.SwingComponents;
import org.triplea.swing.jpanel.JPanelBuilder;

/** A class for selecting which Forum poster to use. */
class ForumPosterEditor extends JPanel implements ViewModelListener<ForumPosterEditorViewModel> {
  private static final long serialVersionUID = -6069315084412575053L;

  private final ForumPosterEditorViewModel viewModel;
  private final JButton viewPosts = new JButton(I18n.text("setup.ForumPosterEditor.viewForum"));
  private final JButton testForum = new JButton(I18n.text("setup.ForumPosterEditor.testPost"));
  private final JLabel helpMessage = new JLabel();
  private final JButton helpButton =
      new JButtonBuilder(I18n.text("common.help"))
          .actionListener(
              () ->
                  JOptionPane.showMessageDialog(
                      this,
                      helpMessage,
                      I18n.text("setup.ForumPosterEditor.help.title"),
                      JOptionPane.INFORMATION_MESSAGE))
          .toolTip(I18n.text("setup.Common.help.Tltp"))
          .build();
  private final JTextField topicIdField = new JTextField();
  private final JLabel usernameLabel = new JLabel(I18n.text("setup.ForumPosterEditor.username"));
  private final JTextField usernameField = new JTextField();
  private final JLabel passwordLabel = new JLabel(I18n.text("setup.ForumPosterEditor.password"));
  private final JPasswordField passwordField = new JPasswordField();
  private final JLabel otpLabel = new JLabel(I18n.text("setup.ForumPosterEditor.otp"));
  private final JTextField otpField = new JTextField();
  private final JLabel topicIdLabel = new JLabel(I18n.text("setup.ForumPosterEditor.topicId"));
  private final JLabel forumLabel = new JLabel(I18n.text("setup.ForumPosterEditor.forums"));
  private final JCheckBox attachSaveGameToSummary =
      new JCheckBox(I18n.text("setup.ForumPosterEditor.attachSaveGame"));
  private final JCheckBox alsoPostAfterCombatMove =
      new JCheckBox(I18n.text("setup.ForumPosterEditor.postAfterCombatMove"));
  private final JComboBox<String> forums = new JComboBox<>();
  private final JCheckBox rememberPassword =
      new JCheckBoxBuilder(I18n.text("common.rememberPassword"))
          .bind(new BooleanClientSettingPersistence(ClientSetting.rememberForumPassword))
          .build();
  private final JButton rememberPasswordHelpButton =
      new JButtonBuilder(I18n.text("common.help"))
          .actionListener(
              button ->
                  JOptionPane.showMessageDialog(
                      button,
                      HelpTexts.rememberPlayByForumPassword(),
                      I18n.text("common.rememberPassword"),
                      JOptionPane.INFORMATION_MESSAGE))
          .build();

  ForumPosterEditor(final ForumPosterEditorViewModel viewModel) {
    super(new GridBagLayout());
    this.viewModel = viewModel;
    viewModel.setView(this);
    // If password is already stored we already remember
    if (viewModel.isForumPasswordValid()) {
      rememberPassword.setSelected(true);
    }
    rememberPassword.addActionListener(
        e -> viewModel.setRememberPassword(rememberPassword.isSelected()));

    final int bottomSpace = 1;
    final int labelSpace = 2;
    int row = 0;

    add(
        forumLabel,
        new GridBagConstraints(
            0,
            row,
            1,
            1,
            0,
            0,
            GridBagConstraints.WEST,
            GridBagConstraints.NONE,
            new Insets(0, 0, bottomSpace, labelSpace),
            0,
            0));

    viewModel.getForumSelectionOptions().forEach(forums::addItem);
    forums.addActionListener(
        e -> {
          viewModel.setForumSelection((String) forums.getSelectedItem());

          usernameField.setText(viewModel.getForumUsername());
          passwordField.setText(String.valueOf(viewModel.getForumPassword()));
          SwingComponents.highlightLabelIfNotValid(viewModel.isForumUsernameValid(), usernameLabel);
          SwingComponents.highlightLabelIfNotValid(viewModel.isForumPasswordValid(), passwordLabel);
          testForum.setEnabled(viewModel.isTestForumPostButtonEnabled());
          helpMessage.setText(viewModel.getForumProviderHelpText());
        });
    forums.setSelectedItem(viewModel.getForumSelection());
    add(
        forums,
        new GridBagConstraints(
            1,
            row,
            1,
            1,
            1.0,
            0,
            GridBagConstraints.EAST,
            GridBagConstraints.HORIZONTAL,
            new Insets(0, 0, bottomSpace, 0),
            0,
            0));

    add(
        helpButton,
        new GridBagConstraints(
            2,
            row,
            1,
            1,
            0,
            0,
            GridBagConstraints.EAST,
            GridBagConstraints.NONE,
            new Insets(0, 2, bottomSpace, 0),
            0,
            0));

    row++;
    add(
        topicIdLabel,
        new GridBagConstraints(
            0,
            row,
            1,
            1,
            0,
            0,
            GridBagConstraints.WEST,
            GridBagConstraints.NONE,
            new Insets(0, 0, bottomSpace, labelSpace),
            0,
            0));

    new DocumentListenerBuilder(
            () -> {
              viewModel.setTopicId(topicIdField.getText().trim());
              SwingComponents.highlightLabelIfNotValid(viewModel.isTopicIdValid(), topicIdLabel);
              viewPosts.setEnabled(viewModel.isViewForumPostButtonEnabled());
              testForum.setEnabled(viewModel.isTestForumPostButtonEnabled());
            })
        .attachTo(topicIdField);
    add(
        topicIdField,
        new GridBagConstraints(
            1,
            row,
            1,
            1,
            1.0,
            0,
            GridBagConstraints.EAST,
            GridBagConstraints.HORIZONTAL,
            new Insets(0, 0, bottomSpace, 0),
            0,
            0));

    viewPosts.addActionListener(e -> viewModel.viewForumButtonClicked());
    add(
        viewPosts,
        new GridBagConstraints(
            2,
            row,
            1,
            1,
            0,
            0,
            GridBagConstraints.EAST,
            GridBagConstraints.NONE,
            new Insets(0, 2, bottomSpace, 0),
            0,
            0));
    row++;

    add(
        usernameLabel,
        new GridBagConstraints(
            0,
            row,
            1,
            1,
            0,
            0,
            GridBagConstraints.WEST,
            GridBagConstraints.NONE,
            new Insets(0, 0, bottomSpace, labelSpace),
            0,
            0));

    new DocumentListenerBuilder(
            () -> {
              viewModel.setForumUsername(usernameField.getText().trim());
              SwingComponents.highlightLabelIfNotValid(
                  viewModel.isForumUsernameValid(), usernameLabel);
              testForum.setEnabled(viewModel.isTestForumPostButtonEnabled());
            })
        .attachTo(usernameField);

    add(
        usernameField,
        new GridBagConstraints(
            1,
            row,
            1,
            1,
            1.0,
            0,
            GridBagConstraints.EAST,
            GridBagConstraints.HORIZONTAL,
            new Insets(0, 0, bottomSpace, 0),
            0,
            0));
    row++;

    add(
        passwordLabel,
        new GridBagConstraints(
            0,
            row,
            1,
            1,
            0,
            0,
            GridBagConstraints.WEST,
            GridBagConstraints.NONE,
            new Insets(0, 0, bottomSpace, labelSpace),
            0,
            0));
    new DocumentListenerBuilder(
            () -> {
              viewModel.setForumPassword(passwordField.getPassword());
              SwingComponents.highlightLabelIfNotValid(
                  viewModel.isForumPasswordValid(), passwordLabel);
              testForum.setEnabled(viewModel.isTestForumPostButtonEnabled());
            })
        .attachTo(passwordField);
    add(
        passwordField,
        new GridBagConstraints(
            1,
            row,
            1,
            1,
            1.0,
            0,
            GridBagConstraints.EAST,
            GridBagConstraints.HORIZONTAL,
            new Insets(0, 0, bottomSpace, 0),
            0,
            0));
    row++;
    add(
        otpLabel,
        new GridBagConstraints(
            0,
            row,
            1,
            1,
            0,
            0,
            GridBagConstraints.WEST,
            GridBagConstraints.NONE,
            new Insets(0, 0, bottomSpace, labelSpace),
            0,
            0));
    add(
        otpField,
        new GridBagConstraints(
            1,
            row,
            1,
            1,
            1.0,
            0,
            GridBagConstraints.EAST,
            GridBagConstraints.HORIZONTAL,
            new Insets(0, 0, bottomSpace, 0),
            0,
            0));
    new DocumentListenerBuilder(() -> viewModel.setOtpCode(otpField.getText())).attachTo(otpField);
    row++;
    add(
        new JPanelBuilder()
            .boxLayoutHorizontal()
            .add(rememberPassword)
            .add(rememberPasswordHelpButton)
            .build(),
        new GridBagConstraints(
            1,
            row,
            1,
            1,
            0,
            0,
            GridBagConstraints.WEST,
            GridBagConstraints.NONE,
            new Insets(0, 0, bottomSpace, labelSpace),
            0,
            0));
    add(
        new JLabel(""),
        new GridBagConstraints(
            0,
            row,
            1,
            1,
            0,
            0,
            GridBagConstraints.WEST,
            GridBagConstraints.NONE,
            new Insets(0, 0, bottomSpace, labelSpace),
            0,
            0));
    row++;

    attachSaveGameToSummary.addChangeListener(
        e -> viewModel.setAttachSaveGameToSummary(attachSaveGameToSummary.isSelected()));
    add(
        attachSaveGameToSummary,
        new GridBagConstraints(
            1,
            row,
            2,
            1,
            0,
            0,
            GridBagConstraints.WEST,
            GridBagConstraints.NONE,
            new Insets(0, 0, 0, 0),
            0,
            0));

    testForum.addActionListener(e -> viewModel.testPostButtonClicked());
    add(
        testForum,
        new GridBagConstraints(
            2,
            row,
            1,
            1,
            0,
            0,
            GridBagConstraints.EAST,
            GridBagConstraints.NONE,
            new Insets(0, 0, 0, 0),
            0,
            0));
    row++;
    alsoPostAfterCombatMove.addActionListener(
        e -> viewModel.setAlsoPostAfterCombatMove(alsoPostAfterCombatMove.isSelected()));
    add(
        alsoPostAfterCombatMove,
        new GridBagConstraints(
            1,
            row,
            2,
            1,
            0,
            0,
            GridBagConstraints.WEST,
            GridBagConstraints.NONE,
            new Insets(0, 0, 0, 0),
            0,
            0));
  }

  @Override
  public void viewModelChanged(final ForumPosterEditorViewModel forumPosterEditorViewModel) {
    forums.setSelectedItem(forumPosterEditorViewModel.getForumSelection());
    topicIdField.setText(forumPosterEditorViewModel.getTopicId());
    usernameField.setText(forumPosterEditorViewModel.getForumUsername());
    passwordField.setText(String.valueOf(forumPosterEditorViewModel.getForumPassword()));
    alsoPostAfterCombatMove.setSelected(forumPosterEditorViewModel.isAlsoPostAfterCombatMove());
    attachSaveGameToSummary.setSelected(forumPosterEditorViewModel.isAttachSaveGameToSummary());
    SwingComponents.highlightLabelIfNotValid(
        forumPosterEditorViewModel.isTopicIdValid(), topicIdLabel);
    SwingComponents.highlightLabelIfNotValid(
        forumPosterEditorViewModel.isForumUsernameValid(), usernameLabel);
    SwingComponents.highlightLabelIfNotValid(
        forumPosterEditorViewModel.isForumPasswordValid(), passwordLabel);
    viewPosts.setEnabled(forumPosterEditorViewModel.isViewForumPostButtonEnabled());
    testForum.setEnabled(forumPosterEditorViewModel.isTestForumPostButtonEnabled());
  }

  boolean shouldRevokeTokenOnShutdown() {
    return viewModel.shouldRevokeTokenOnShutdown();
  }

  void revokeToken() {
    viewModel.revokeToken();
  }

  /** Returns false if the player cancelled the login. */
  boolean requestToken() {
    return viewModel.acquireTokenAndDeletePassword();
  }
}
