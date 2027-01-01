package games.strategy.engine.framework.startup.ui.posted.game;

import games.strategy.engine.data.properties.GameProperties;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.random.IRemoteDiceServer;
import games.strategy.engine.random.MartiDiceRoller;
import games.strategy.engine.random.PbemDiceRoller;
import games.strategy.triplea.UrlConstants;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.triplea.awt.OpenFileUtility;
import org.triplea.domain.data.PlayerEmailValidation;
import org.triplea.swing.DocumentListenerBuilder;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.JTextFieldBuilder;
import org.triplea.swing.SectionHeader;
import org.triplea.swing.SwingComponents;

/** A class to configure a Dice Server for the game. */
public class DiceServerEditor extends JPanel {
  private static final long serialVersionUID = -451810815037661114L;
  public static final int ADDRESS_FIELD_MAX_LENGTH = 512;
  private final JButton registerButton =
      new JButtonBuilder(I18n.text("setup.DiceServerEditor.register"))
          .actionListener(() -> OpenFileUtility.openUrl(this, UrlConstants.MARTI_REGISTRATION))
          .toolTip(I18n.text("setup.DiceServerEditor.register.Tltp"))
          .build();
  private final JButton helpButton =
      new JButtonBuilder(I18n.text("common.help"))
          .actionListener(
              () ->
                  JOptionPane.showMessageDialog(
                      this,
                      new JLabel(I18n.text("setup.DiceServerEditor.help")),
                      I18n.text("setup.DiceServerEditor.help.title"),
                      JOptionPane.INFORMATION_MESSAGE))
          .toolTip(I18n.text("setup.Common.help.Tltp"))
          .build();
  private final JButton testDiceButton =
      new JButton(I18n.text("setup.DiceServerEditor.testServer"));
  private final JTextField toAddress =
      JTextFieldBuilder.builder().maxLength(ADDRESS_FIELD_MAX_LENGTH).build();
  private final JTextField ccAddress =
      JTextFieldBuilder.builder().maxLength(ADDRESS_FIELD_MAX_LENGTH).build();
  private final JLabel toLabel = new JLabel(I18n.text("setup.DiceServerEditor.to"));
  private final JLabel ccLabel = new JLabel(I18n.text("setup.DiceServerEditor.cc"));
  private final Runnable readyCallback;

  public DiceServerEditor(final Runnable readyCallback) {
    this.readyCallback = readyCallback;
    final int bottomSpace = 4;
    final int labelSpace = 8;

    final JPanel diceRollerOptions = new JPanel();
    diceRollerOptions.setLayout(new GridBagLayout());
    diceRollerOptions.setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0));
    setLayout(new BorderLayout());
    add(SectionHeader.create(I18n.text("setup.DiceServerEditor.diceServer")), BorderLayout.NORTH);
    add(diceRollerOptions, BorderLayout.WEST);

    int row = 0;
    // Show the dice server URI only if it is set to a non-default value.
    if (!ClientSetting.diceRollerUri
        .getValueOrThrow()
        .equals(ClientSetting.diceRollerUri.getDefaultValue().orElseThrow())) {
      diceRollerOptions.add(
          new JLabel(I18n.text("setup.DiceServerEditor.diceServer")),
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
      diceRollerOptions.add(
          new JLabel(ClientSetting.diceRollerUri.getValueOrThrow().toString()),
          new GridBagConstraints(
              1,
              row,
              3,
              1,
              1.0,
              0,
              GridBagConstraints.EAST,
              GridBagConstraints.HORIZONTAL,
              new Insets(0, 0, bottomSpace, 0),
              0,
              0));
      row++;
    }

    diceRollerOptions.add(
        toLabel,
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
    diceRollerOptions.add(
        toAddress,
        new GridBagConstraints(
            1,
            row,
            3,
            1,
            1.0,
            0,
            GridBagConstraints.EAST,
            GridBagConstraints.HORIZONTAL,
            new Insets(0, 0, bottomSpace, 0),
            0,
            0));
    row++;
    diceRollerOptions.add(
        ccLabel,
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
    diceRollerOptions.add(
        ccAddress,
        new GridBagConstraints(
            1,
            row,
            3,
            1,
            1.0,
            0,
            GridBagConstraints.EAST,
            GridBagConstraints.HORIZONTAL,
            new Insets(0, 0, bottomSpace, 0),
            0,
            0));
    row++;
    diceRollerOptions.add(
        registerButton,
        new GridBagConstraints(
            1,
            row,
            1,
            1,
            1,
            0,
            GridBagConstraints.WEST,
            GridBagConstraints.HORIZONTAL,
            new Insets(0, 0, bottomSpace, 0),
            0,
            0));

    diceRollerOptions.add(
        testDiceButton,
        new GridBagConstraints(
            2,
            row,
            1,
            1,
            1,
            0,
            GridBagConstraints.CENTER,
            GridBagConstraints.HORIZONTAL,
            new Insets(0, 0, bottomSpace, 0),
            0,
            0));

    testDiceButton.addActionListener(
        e -> {
          final PbemDiceRoller random = new PbemDiceRoller(newDiceServer());
          random.test();
        });

    diceRollerOptions.add(
        helpButton,
        new GridBagConstraints(
            3,
            row,
            1,
            1,
            1,
            0,
            GridBagConstraints.EAST,
            GridBagConstraints.HORIZONTAL,
            new Insets(0, 0, bottomSpace, 0),
            0,
            0));

    new DocumentListenerBuilder(this::checkFieldsAndNotify).attachTo(toAddress, ccAddress);
    // marks the empty fields and disables the test button until they are filled in
    areFieldsValid();
  }

  private void checkFieldsAndNotify() {
    areFieldsValid();
    readyCallback.run();
  }

  public boolean areFieldsValid() {
    final boolean toValid =
        !toAddress.getText().isEmpty() && PlayerEmailValidation.isValid(toAddress.getText());
    final boolean ccValid =
        !ccAddress.getText().isEmpty() && PlayerEmailValidation.isValid(ccAddress.getText());

    final boolean allValid = toValid && ccValid;
    testDiceButton.setEnabled(allValid);
    testDiceButton.setToolTipText(
        allValid
            ? I18n.text("setup.DiceServerEditor.testServer.Tltp")
            : I18n.text("setup.DiceServerEditor.testServer.invalidAddress.Tltp"));

    SwingUtilities.invokeLater(
        () -> {
          SwingComponents.highlightLabelIfNotValid(toValid, toLabel);
          SwingComponents.highlightLabelIfNotValid(ccValid, ccLabel);
        });
    return allValid;
  }

  public void applyToGameProperties(final GameProperties properties) {
    properties.set(IRemoteDiceServer.EMAIL_1, toAddress.getText());
    properties.set(IRemoteDiceServer.EMAIL_2, ccAddress.getText());
  }

  public void populateFromGameProperties(final GameProperties properties) {
    toAddress.setText(properties.get(IRemoteDiceServer.EMAIL_1, ""));
    ccAddress.setText(properties.get(IRemoteDiceServer.EMAIL_2, ""));
  }

  public IRemoteDiceServer newDiceServer() {
    return MartiDiceRoller.builder()
        .diceRollerUri(ClientSetting.diceRollerUri.getValueOrThrow())
        .toAddress(toAddress.getText())
        .ccAddress(ccAddress.getText())
        .build();
  }
}
