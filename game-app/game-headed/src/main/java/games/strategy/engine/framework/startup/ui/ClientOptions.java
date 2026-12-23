package games.strategy.engine.framework.startup.ui;

import games.strategy.engine.framework.I18n;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import org.triplea.swing.IntTextField;
import org.triplea.swing.SwingAction;

/** UI for choosing client options. */
public class ClientOptions extends JDialog {
  private static final long serialVersionUID = 8036055679545539809L;
  private JTextField nameField;
  private JTextField addressField;
  private IntTextField portField;
  private boolean okPressed;

  public ClientOptions(
      final Component parent,
      final String defaultName,
      final int defaultPort,
      final String defaultAddress) {
    super(JOptionPane.getFrameForComponent(parent), I18n.text("setup.ClientOptions.title"), true);
    initComponents();
    layoutComponents();
    nameField.setText(defaultName);
    portField.setValue(defaultPort);
    addressField.setText(defaultAddress);
    pack();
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

  public String getAddress() {
    return addressField.getText().trim();
  }

  public int getPort() {
    return portField.getValue();
  }

  private void initComponents() {
    nameField = new JTextField(20);
    addressField = new JTextField(20);
    portField = new IntTextField(0, Integer.MAX_VALUE);
    portField.setColumns(7);
  }

  private void layoutComponents() {
    final JPanel content = new JPanel(new BorderLayout());
    content.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));
    setContentPane(content);
    final JPanel title = new JPanel();
    title.add(new JLabel(I18n.text("setup.ClientOptions.header")));
    content.add(title, BorderLayout.NORTH);
    final Insets labelSpacing = new Insets(3, 7, 0, 0);
    final Insets fieldSpacing = new Insets(3, 5, 0, 7);
    final GridBagConstraints labelConstraints = new GridBagConstraints();
    labelConstraints.anchor = GridBagConstraints.EAST;
    labelConstraints.gridx = 0;
    labelConstraints.insets = labelSpacing;
    final GridBagConstraints fieldConstraints = new GridBagConstraints();
    fieldConstraints.anchor = GridBagConstraints.WEST;
    fieldConstraints.gridx = 1;
    fieldConstraints.insets = fieldSpacing;
    final JPanel fields = new JPanel();
    final GridBagLayout layout = new GridBagLayout();
    fields.setLayout(layout);
    final JLabel nameLabel = new JLabel(I18n.text("startup.ServerSetupPanel.infoPanel.Name.Lbl"));
    final JLabel portLabel = new JLabel(I18n.text("setup.ClientOptions.serverPort"));
    final JLabel addressLabel = new JLabel(I18n.text("setup.ClientOptions.serverAddress"));
    layout.setConstraints(portLabel, labelConstraints);
    layout.setConstraints(nameLabel, labelConstraints);
    layout.setConstraints(addressLabel, labelConstraints);
    layout.setConstraints(portField, fieldConstraints);
    layout.setConstraints(nameField, fieldConstraints);
    layout.setConstraints(addressField, fieldConstraints);
    fields.add(nameLabel);
    fields.add(nameField);
    fields.add(portLabel);
    fields.add(portField);
    fields.add(addressLabel);
    fields.add(addressField);
    content.add(fields, BorderLayout.CENTER);
    final JPanel buttons = new JPanel();
    buttons.add(
        new JButton(
            SwingAction.of(
                I18n.text("setup.ClientOptions.connect"),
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
}
