package games.strategy.triplea.ai.pro.logging;

import com.formdev.flatlaf.util.UIScale;
import games.strategy.engine.framework.I18n;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.util.logging.Level;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.ScrollPaneConstants;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import lombok.extern.slf4j.Slf4j;
import org.triplea.swing.WindowAdapterFactory;

/** GUI class used to display logging window and logging settings. */
@Slf4j
class ProLogWindow extends JDialog {
  private static final long serialVersionUID = -5989598624017028122L;

  private JTextArea currentLogTextArea;
  private final JTextArea aiOutputLogArea = new JTextArea();
  private final JCheckBox enableAiLogging = new JCheckBox();
  private final JCheckBox limitLogHistoryCheckBox = new JCheckBox();
  private final JSpinner limitLogHistoryToSpinner = new JSpinner();
  private final JComboBox<String> logDepth = new JComboBox<>();
  private final JTabbedPane logHolderTabbedPane = new JTabbedPane();
  private final JTabbedPane tabPaneMain = new JTabbedPane();

  ProLogWindow(final Frame frame) {
    super(frame);

    final Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();
    final JPanel panel7 = new JPanel();
    final JButton restoreDefaultsButton = new JButton();
    final JButton settingsDetailsButton = new JButton();
    final JPanel panel14 = new JPanel();
    final JPanel panel13 = new JPanel();
    final JButton cancelButton = new JButton();
    final JButton okButton = new JButton();
    final JPanel panel8 = new JPanel();
    final JPanel panel9 = new JPanel();
    final JScrollPane aiOutputLogAreaScrollPane = new JScrollPane();
    final JLabel label15 = new JLabel();
    final JLabel label46 = new JLabel();
    final JPanel pauseAIs = new JPanel();
    setTitle(I18n.text("game.ProLogWindow.title"));
    setMinimumSize(new Dimension(775, 400));
    addWindowListener(
        WindowAdapterFactory.openedAndClosing(this::formWindowOpened, this::formWindowClosing));
    getContentPane().setLayout(new GridBagLayout());
    panel7.setName("panel7");
    panel7.setPreferredSize(new Dimension(600, 45));
    panel7.setLayout(new GridBagLayout());
    restoreDefaultsButton.setText(I18n.text("game.ProLogWindow.restoreDefaults"));
    restoreDefaultsButton.setName("restoreDefaultsButton");
    restoreDefaultsButton.addActionListener(evt -> restoreDefaultsButtonActionPerformed());
    GridBagConstraints gridBagConstraints = new GridBagConstraints();
    gridBagConstraints.gridx = 0;
    gridBagConstraints.gridy = 0;
    gridBagConstraints.anchor = GridBagConstraints.WEST;
    gridBagConstraints.insets = new Insets(11, 0, 11, 0);
    panel7.add(restoreDefaultsButton, gridBagConstraints);
    settingsDetailsButton.setText(I18n.text("game.ProLogWindow.settingsDetails"));
    settingsDetailsButton.setName("settingsDetailsButton");
    settingsDetailsButton.addActionListener(evt -> settingsDetailsButtonActionPerformed());
    gridBagConstraints = new GridBagConstraints();
    gridBagConstraints.gridx = 2;
    gridBagConstraints.gridy = 0;
    gridBagConstraints.anchor = GridBagConstraints.EAST;
    gridBagConstraints.insets = new Insets(11, 6, 11, 0);
    panel7.add(settingsDetailsButton, gridBagConstraints);
    panel14.setName("panel14");
    panel14.setLayout(new GridBagLayout());
    panel13.setName("panel13");
    panel13.setLayout(new GridBagLayout());
    cancelButton.setText(I18n.text("game.ProLogWindow.cancel"));
    cancelButton.setName("cancelButton");
    cancelButton.addActionListener(evt -> cancelButtonActionPerformed());
    gridBagConstraints = new GridBagConstraints();
    gridBagConstraints.gridx = 1;
    gridBagConstraints.gridy = 0;
    gridBagConstraints.insets = new Insets(0, 10, 0, 0);
    panel13.add(cancelButton, gridBagConstraints);
    okButton.setText(I18n.text("game.ProLogWindow.ok"));
    okButton.setName("okButton");
    okButton.addActionListener(evt -> okButtonActionPerformed());
    gridBagConstraints = new GridBagConstraints();
    gridBagConstraints.gridx = 0;
    gridBagConstraints.gridy = 0;
    panel13.add(okButton, gridBagConstraints);
    gridBagConstraints = new GridBagConstraints();
    gridBagConstraints.gridx = 0;
    gridBagConstraints.gridy = 0;
    panel14.add(panel13, gridBagConstraints);
    gridBagConstraints = new GridBagConstraints();
    gridBagConstraints.gridx = 1;
    gridBagConstraints.gridy = 0;
    gridBagConstraints.fill = GridBagConstraints.HORIZONTAL;
    gridBagConstraints.weightx = 99.0;
    gridBagConstraints.insets = new Insets(11, 6, 11, 0);
    panel7.add(panel14, gridBagConstraints);
    gridBagConstraints = new GridBagConstraints();
    gridBagConstraints.gridx = 0;
    gridBagConstraints.gridy = 1;
    gridBagConstraints.fill = GridBagConstraints.HORIZONTAL;
    gridBagConstraints.weightx = 99.0;
    gridBagConstraints.insets = new Insets(0, 7, 0, 7);
    getContentPane().add(panel7, gridBagConstraints);
    tabPaneMain.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
    tabPaneMain.setName("tabPaneMain");
    tabPaneMain.setPreferredSize(new Dimension(500, screenSize.height - 200));
    panel8.setName("panel8");
    panel8.setPreferredSize(new Dimension(500, 314));
    panel8.setLayout(new GridBagLayout());
    logHolderTabbedPane.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
    logHolderTabbedPane.setFont(new Font("Segoe UI", Font.PLAIN, UIScale.scale(10)));
    logHolderTabbedPane.setName("logHolderTabbedPane");
    panel9.setName("panel9");
    panel9.setLayout(new GridLayout(1, 0));
    aiOutputLogAreaScrollPane.setName("aiOutputLogAreaScrollPane");
    aiOutputLogArea.setColumns(20);
    aiOutputLogArea.setEditable(false);
    aiOutputLogArea.setFont(new Font("Segoe UI", Font.PLAIN, UIScale.scale(10)));
    aiOutputLogArea.setRows(5);
    aiOutputLogArea.setName("aiOutputLogArea");
    aiOutputLogAreaScrollPane.setViewportView(aiOutputLogArea);
    panel9.add(aiOutputLogAreaScrollPane);
    logHolderTabbedPane.addTab(I18n.text("game.ProLogWindow.preGame"), panel9);
    gridBagConstraints = new GridBagConstraints();
    gridBagConstraints.gridx = 0;
    gridBagConstraints.gridy = 1;
    gridBagConstraints.gridwidth = 7;
    gridBagConstraints.fill = GridBagConstraints.BOTH;
    gridBagConstraints.anchor = GridBagConstraints.NORTHWEST;
    gridBagConstraints.weightx = 99.0;
    gridBagConstraints.weighty = 99.0;
    gridBagConstraints.insets = new Insets(7, 7, 7, 7);
    panel8.add(logHolderTabbedPane, gridBagConstraints);
    enableAiLogging.setSelected(true);
    enableAiLogging.setText(I18n.text("game.ProLogWindow.enableLogging"));
    enableAiLogging.setName("enableAiLogging");
    enableAiLogging.addChangeListener(evt -> enableAiLoggingStateChanged());
    gridBagConstraints = new GridBagConstraints();
    gridBagConstraints.gridx = 0;
    gridBagConstraints.gridy = 0;
    gridBagConstraints.insets = new Insets(7, 7, 0, 0);
    panel8.add(enableAiLogging, gridBagConstraints);
    label15.setText(I18n.text("game.ProLogWindow.logDepth"));
    label15.setName("label15");
    gridBagConstraints = new GridBagConstraints();
    gridBagConstraints.gridx = 1;
    gridBagConstraints.gridy = 0;
    gridBagConstraints.insets = new Insets(7, 12, 0, 0);
    panel8.add(label15, gridBagConstraints);
    logDepth.setModel(
        new DefaultComboBoxModel<>(
            new String[] {
              I18n.text("game.ProLogWindow.logDepth.fine"),
              I18n.text("game.ProLogWindow.logDepth.finer"),
              I18n.text("game.ProLogWindow.logDepth.finest")
            }));
    logDepth.setSelectedItem(logDepth.getItemAt(2));
    logDepth.setName("logDepth");
    gridBagConstraints = new GridBagConstraints();
    gridBagConstraints.gridx = 2;
    gridBagConstraints.gridy = 0;
    gridBagConstraints.insets = new Insets(7, 5, 0, 0);
    panel8.add(logDepth, gridBagConstraints);
    limitLogHistoryToSpinner.setModel(new SpinnerNumberModel(5, 1, 100, 1));
    limitLogHistoryToSpinner.setMinimumSize(new Dimension(60, 20));
    limitLogHistoryToSpinner.setName("limitLogHistoryToSpinner");
    limitLogHistoryToSpinner.setPreferredSize(new Dimension(60, 20));
    gridBagConstraints = new GridBagConstraints();
    gridBagConstraints.gridx = 5;
    gridBagConstraints.gridy = 0;
    gridBagConstraints.ipadx = 10;
    gridBagConstraints.insets = new Insets(7, 0, 0, 0);
    panel8.add(limitLogHistoryToSpinner, gridBagConstraints);
    limitLogHistoryCheckBox.setSelected(true);
    limitLogHistoryCheckBox.setText(I18n.text("game.ProLogWindow.limitHistory"));
    limitLogHistoryCheckBox.setName("limitLogHistoryCheckBox");
    limitLogHistoryCheckBox.addChangeListener(evt -> limitLogHistoryCbStateChanged());
    gridBagConstraints = new GridBagConstraints();
    gridBagConstraints.gridx = 4;
    gridBagConstraints.gridy = 0;
    gridBagConstraints.insets = new Insets(7, 0, 0, 12);
    panel8.add(limitLogHistoryCheckBox, gridBagConstraints);
    label46.setText(I18n.text("game.ProLogWindow.rounds"));
    label46.setName("label46");
    gridBagConstraints = new GridBagConstraints();
    gridBagConstraints.gridx = 6;
    gridBagConstraints.gridy = 0;
    gridBagConstraints.insets = new Insets(7, 5, 0, 7);
    panel8.add(label46, gridBagConstraints);
    gridBagConstraints = new GridBagConstraints();
    gridBagConstraints.gridx = 3;
    gridBagConstraints.gridy = 0;
    gridBagConstraints.weightx = 99.0;
    gridBagConstraints.insets = new Insets(7, 0, 0, 0);
    panel8.add(pauseAIs, gridBagConstraints);
    tabPaneMain.addTab(I18n.text("game.ProLogWindow.debugging"), panel8);
    gridBagConstraints = new GridBagConstraints();
    gridBagConstraints.gridx = 0;
    gridBagConstraints.gridy = 0;
    gridBagConstraints.fill = GridBagConstraints.BOTH;
    gridBagConstraints.weightx = 99.0;
    gridBagConstraints.weighty = 99.0;
    gridBagConstraints.insets = new Insets(7, 7, 0, 7);
    getContentPane().add(tabPaneMain, gridBagConstraints);
    setBounds((screenSize.width - 800), 25, 775, 401);
  }

  private void formWindowOpened() {
    loadSettings(ProLogSettings.loadSettings());
    this.pack();
  }

  /** Loads the settings provided and displays it in this settings window. */
  private void loadSettings(final ProLogSettings settings) {
    enableAiLogging.setSelected(settings.isLogEnabled());
    if (settings.getLogLevel().equals(Level.FINE)) {
      logDepth.setSelectedIndex(0);
    } else if (settings.getLogLevel().equals(Level.FINER)) {
      logDepth.setSelectedIndex(1);
    } else if (settings.getLogLevel().equals(Level.FINEST)) {
      logDepth.setSelectedIndex(2);
    }
    limitLogHistoryCheckBox.setSelected(settings.isLogHistoryLimited());
    limitLogHistoryToSpinner.setValue(settings.getLogHistoryLimit());
  }

  ProLogSettings newSettings() {
    final ProLogSettings settings = new ProLogSettings();
    settings.setLogEnabled(enableAiLogging.isSelected());
    if (logDepth.getSelectedIndex() == 0) {
      settings.setLogLevel(Level.FINE);
    } else if (logDepth.getSelectedIndex() == 1) {
      settings.setLogLevel(Level.FINER);
    } else if (logDepth.getSelectedIndex() == 2) {
      settings.setLogLevel(Level.FINEST);
    }
    settings.setLogHistoryLimited(limitLogHistoryCheckBox.isSelected());
    settings.setLogHistoryLimit(Integer.parseInt(limitLogHistoryToSpinner.getValue().toString()));
    return settings;
  }

  private void restoreDefaultsButtonActionPerformed() {
    final int result =
        JOptionPane.showConfirmDialog(
            rootPane,
            I18n.text("game.ProLogWindow.restoreDefaults.confirm"),
            I18n.text("game.ProLogWindow.restoreDefaults.confirm.title"),
            JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.QUESTION_MESSAGE);
    if (result == JOptionPane.OK_OPTION) {
      // Default settings are already contained in a new DSettings instance
      final ProLogSettings defaultSettings = new ProLogSettings();
      loadSettings(defaultSettings);
      JOptionPane.showMessageDialog(
          rootPane,
          I18n.text("game.ProLogWindow.restoreDefaults.done"),
          I18n.text("game.ProLogWindow.restoreDefaults.done.title"),
          JOptionPane.INFORMATION_MESSAGE);
    }
  }

  private void enableAiLoggingStateChanged() {
    logDepth.setEnabled(enableAiLogging.isSelected());
    limitLogHistoryCheckBox.setEnabled(enableAiLogging.isSelected());
  }

  private void limitLogHistoryCbStateChanged() {
    limitLogHistoryToSpinner.setEnabled(
        limitLogHistoryCheckBox.isSelected() && enableAiLogging.isSelected());
  }

  private void formWindowClosing() {
    cancelButtonActionPerformed();
  }

  private void okButtonActionPerformed() {
    final ProLogSettings settings = newSettings();
    ProLogSettings.saveSettings(settings);
    this.setVisible(false);
  }

  private void cancelButtonActionPerformed() {
    final ProLogSettings settings = ProLogSettings.loadSettings();
    loadSettings(settings);
    this.setVisible(false);
  }

  private void settingsDetailsButtonActionPerformed() {
    final JDialog dialog = new JDialog(this, I18n.text("game.ProLogWindow.settingsDetails.title"));
    String message = "";
    if (tabPaneMain.getSelectedIndex() == 0) { // Debugging
      message = I18n.text("game.ProLogWindow.settingsDetails.text");
    }
    final JTextArea label = new JTextArea(message);
    label.setFont(new Font("Segoe UI", Font.PLAIN, UIScale.scale(12)));
    label.setEditable(false);
    label.setAutoscrolls(true);
    label.setLineWrap(false);
    label.setFocusable(false);
    label.setWrapStyleWord(true);
    label.setLocation(0, 0);
    dialog.setBackground(label.getBackground());
    dialog.setLayout(new BorderLayout());
    final JScrollPane pane = new JScrollPane();
    pane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
    pane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
    pane.setViewportView(label);
    dialog.add(pane, BorderLayout.CENTER);
    final JButton button = new JButton(I18n.text("game.ProLogWindow.close"));
    button.setMinimumSize(new Dimension(100, 30));
    button.addActionListener(e -> dialog.dispose());
    dialog.add(button, BorderLayout.SOUTH);
    dialog.setMinimumSize(new Dimension(500, 300));
    dialog.setSize(new Dimension(800, 600));
    dialog.setResizable(true);
    dialog.setLocationRelativeTo(this);
    dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
    dialog.setVisible(true);
  }

  void addMessage(final String message) {
    try {
      if (currentLogTextArea == null) {
        currentLogTextArea = aiOutputLogArea;
      }
      // Note, some players have observed a NPE here in initialization
      // java.lang.NullPointerException
      // at java.desktop/javax.swing.text.PlainView.calculateLongestLine(PlainView.java:782)
      // See: https://github.com/triplea-game/triplea/issues/6481
      currentLogTextArea.append(message + "\r\n");
    } catch (
        final Exception ex) { // This is bad, but we don't want TripleA crashing because of this...
      log.info("Error adding Pro log message! Message: " + message, ex);
    }
  }

  void notifyNewRound(final int roundNumber, final String name) {
    SwingUtilities.invokeLater(
        () -> {
          final JPanel newPanel = new JPanel();
          final JScrollPane newScrollPane = new JScrollPane();
          final JTextArea newTextArea = new JTextArea();
          newTextArea.setColumns(20);
          newTextArea.setRows(5);
          newTextArea.setFont(new Font("Segoe UI", Font.PLAIN, UIScale.scale(10)));
          newTextArea.setEditable(false);
          newScrollPane.getHorizontalScrollBar().setEnabled(true);
          newScrollPane.setViewportView(newTextArea);
          newPanel.setLayout(new GridLayout());
          newPanel.add(newScrollPane);
          logHolderTabbedPane.addTab(roundNumber + "-" + name, newPanel);
          currentLogTextArea = newTextArea;
          // Now remove round logging that has 'expired'.
          // Note that this method will also trim all but the first and last log panels if logging
          // is turned off
          // (We always keep first round's log panel, and we keep last because the user might turn
          // logging back on in the middle of the round)
          trimLogRoundPanels();
        });
  }

  private void trimLogRoundPanels() {
    final ProLogSettings settings = ProLogSettings.loadSettings();
    // If we're logging and we have trimming enabled, or if we have logging turned off
    if (!settings.isLogEnabled() || settings.isLogHistoryLimited()) {
      final int maxHistoryRounds;
      if (settings.isLogEnabled()) {
        maxHistoryRounds = settings.getLogHistoryLimit();
      } else {
        maxHistoryRounds = 1; // If we're not logging, trim to 1
      }

      for (int i = 0; i < logHolderTabbedPane.getTabCount(); i++) {
        // Remember, we never remove last tab, in case user turns logging back on in
        // the middle of a round
        if (i != 0 && i < logHolderTabbedPane.getTabCount() - maxHistoryRounds) {
          // Remove the tab and decrease i by one, so the next component will be checked
          logHolderTabbedPane.removeTabAt(i);
          i--;
        }
      }
    }
  }
}
