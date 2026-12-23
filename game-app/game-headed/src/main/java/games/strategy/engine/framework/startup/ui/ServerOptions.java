package games.strategy.engine.framework.startup.ui;

import games.strategy.engine.framework.I18n;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import org.triplea.domain.data.UserName;
import org.triplea.swing.IntTextField;
import org.triplea.swing.SwingAction;

/** UI for choosing server options. */
public class ServerOptions extends JDialog {
  private static final long serialVersionUID = -9074816386666798281L;
  private JTextField nameField;
  private IntTextField portField;
  private JPasswordField passwordField;
  private boolean okPressed;
  private JCheckBox requirePasswordCheckBox;
  private JTextField comment;
  private final boolean showComment;

  public ServerOptions(
      final Component owner,
      final UserName defaultName,
      final int defaultPort,
      final boolean showComment) {
    super(
        owner == null ? null : JOptionPane.getFrameForComponent(owner),
        I18n.text("setup.ServerOptions.title"),
        true);
    this.showComment = showComment;
    initComponents();
    layoutComponents();
    setupActions();
    nameField.setText(defaultName.getValue());
    portField.setValue(defaultPort);
    setWidgetActivation();
    pack();
  }

  public void setNameEditable(final boolean editable) {
    nameField.setEditable(editable);
  }

  private void setupActions() {
    requirePasswordCheckBox.addActionListener(e -> setWidgetActivation());
  }

  @Override
  public String getName() {
    // fixes crash by truncating names to 20 characters
    final String s = nameField.getText().trim();
    if (s.length() > 20) {
      return s.substring(0, 20);
    }
    return s;
  }

  public char[] getPassword() {
    return !requirePasswordCheckBox.isSelected() || passwordField.getPassword().length == 0
        ? null
        : passwordField.getPassword();
  }

  public int getPort() {
    return portField.getValue();
  }

  private void initComponents() {
    nameField = new JTextField(20);
    portField = new IntTextField(0, Integer.MAX_VALUE);
    portField.setColumns(7);
    passwordField = new JPasswordField();
    passwordField.setColumns(20);
    comment = new JTextField();
    comment.setColumns(20);
  }

  private void layoutComponents() {
    final JPanel content = new JPanel(new BorderLayout());
    content.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));
    setContentPane(content);
    final JPanel title = new JPanel();
    title.add(new JLabel(I18n.text("setup.ServerOptions.header")));
    content.add(title, BorderLayout.NORTH);
    final Insets labelSpacing = new Insets(3, 7, 0, 0);
    final Insets fieldSpacing = new Insets(3, 5, 0, 7);
    final GridBagConstraints labelConstraints = new GridBagConstraints();
    labelConstraints.anchor = GridBagConstraints.WEST;
    labelConstraints.gridx = 0;
    labelConstraints.insets = labelSpacing;
    final GridBagConstraints fieldConstraints = new GridBagConstraints();
    fieldConstraints.anchor = GridBagConstraints.WEST;
    fieldConstraints.gridx = 1;
    fieldConstraints.insets = fieldSpacing;
    requirePasswordCheckBox = new JCheckBox("");
    final JLabel passwordRequiredLabel =
        new JLabel(I18n.text("setup.ServerOptions.requirePassword"));
    final JPanel fields = new JPanel();
    final GridBagLayout layout = new GridBagLayout();
    fields.setLayout(layout);
    final JLabel nameLabel = new JLabel(I18n.text("startup.ServerSetupPanel.infoPanel.Name.Lbl"));
    final JLabel portLabel = new JLabel(I18n.text("startup.ServerSetupPanel.infoPanel.Port.Lbl"));
    final JLabel passwordLabel = new JLabel(I18n.text("setup.ServerOptions.password"));
    final JLabel commentLabel = new JLabel(I18n.text("setup.ServerOptions.comments"));
    layout.setConstraints(portLabel, labelConstraints);
    layout.setConstraints(nameLabel, labelConstraints);
    layout.setConstraints(passwordLabel, labelConstraints);
    layout.setConstraints(portField, fieldConstraints);
    layout.setConstraints(nameField, fieldConstraints);
    layout.setConstraints(passwordField, fieldConstraints);
    layout.setConstraints(requirePasswordCheckBox, fieldConstraints);
    layout.setConstraints(passwordRequiredLabel, labelConstraints);
    fields.add(nameLabel);
    fields.add(nameField);
    fields.add(portLabel);
    fields.add(portField);
    fields.add(passwordRequiredLabel);
    fields.add(requirePasswordCheckBox);
    fields.add(passwordLabel);
    fields.add(passwordField);
    if (showComment) {
      layout.setConstraints(commentLabel, labelConstraints);
      layout.setConstraints(comment, fieldConstraints);
      fields.add(commentLabel);
      fields.add(comment);
    }
    content.add(fields, BorderLayout.CENTER);
    final JPanel buttons = new JPanel();
    buttons.add(
        new JButton(
            SwingAction.of(
                I18n.text("setup.Common.ok"),
                e -> {
                  setVisible(false);
                  okPressed = true;
                })));
    buttons.add(
        new JButton(SwingAction.of(I18n.text("setup.Common.cancel"), e -> setVisible(false))));
    content.add(buttons, BorderLayout.SOUTH);
  }

  public boolean getOkPressed() {
    return okPressed;
  }

  private void setWidgetActivation() {
    passwordField.setEnabled(requirePasswordCheckBox.isSelected());
    final Color backGround =
        passwordField.isEnabled() ? portField.getBackground() : getBackground();
    passwordField.setBackground(backGround);
  }

  public String getComments() {
    return comment.getText();
  }
}
