package games.strategy.triplea.settings;

import com.formdev.flatlaf.util.UIScale;
import com.google.common.base.Preconditions;
import games.strategy.engine.framework.I18n;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.triplea.java.ThreadRunner;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.ScreenShareSize;
import org.triplea.swing.ScrollableJPanel;
import org.triplea.swing.SwingComponents;
import org.triplea.swing.jpanel.JPanelBuilder;

/**
 * The window for all lasting preferences. A side list leads to one page per {@link SettingsPage},
 * whose rows come from {@link ClientSettingSwingUiBinding}. Each row stores its own edits.
 */
@SuppressWarnings("ImmutableEnumChecker") // Enum singleton pattern
public enum SettingsWindow {
  INSTANCE;

  private static final int WIDTH = 860;
  private static final int HEIGHT = 680;

  /** Bundles the edits of a moment, eg: turning off all sounds, into one write to disk. */
  private static final int FLUSH_DELAY_MS = 300;

  private @Nullable JDialog dialog;
  private @Nullable SettingsSidebar sidebar;
  private final Map<ClientSettingSwingUiBinding, SettingRow> rowsBySetting =
      new EnumMap<>(ClientSettingSwingUiBinding.class);
  private final Timer flushTimer = newFlushTimer();

  private static Timer newFlushTimer() {
    final Timer timer = new Timer(FLUSH_DELAY_MS, e -> flushSettings());
    timer.setRepeats(false);
    return timer;
  }

  private static void flushSettings() {
    // on its own thread, because writing to disk can be slow
    ThreadRunner.runInNewThread(
        () -> {
          ClientSetting.flush();
          ExternalSetting.flush();
        });
  }

  public static void updateLookAndFeel() {
    Optional.ofNullable(INSTANCE.dialog).ifPresent(SwingUtilities::updateComponentTreeUI);
  }

  /** Stores an edit that is still being typed, disposes window and nulls out references. */
  public void close() {
    rowsBySetting.values().forEach(SettingRow::finishEdit);
    rowsBySetting.values().forEach(SettingRow::dispose);
    rowsBySetting.clear();
    if (flushTimer.isRunning()) {
      flushTimer.stop();
      flushSettings();
    }
    if (dialog != null) {
      dialog.dispose();
      dialog = null;
    }
  }

  /** Opens the window on the first page, or brings it to the front as it is. */
  public void open(final Window owner) {
    Preconditions.checkState(SwingUtilities.isEventDispatchThread());
    if (dialog != null && dialog.isDisplayable() && dialog.getOwner() == owner) {
      dialog.toFront();
      return;
    }
    // a window that belongs to another one would show up on top of that one, or not at all if the
    // other one is gone
    close();
    dialog = new JDialog(owner, I18n.text("settings.SettingsWindow.title"));
    dialog.setContentPane(newContentPane());
    dialog.setMinimumSize(UIScale.scale(new Dimension(WIDTH, 300)));
    dialog.setSize(
        ScreenShareSize.fitToScreen(
            UIScale.scale(new Dimension(WIDTH, HEIGHT)),
            GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds()));
    dialog.setLocationRelativeTo(owner);
    SwingComponents.addWindowClosingListener(dialog, this::close);
    // also while a text field has the focus, where the usual key bindings are off
    dialog
        .getRootPane()
        .registerKeyboardAction(
            e -> close(),
            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
    dialog.setVisible(true);
  }

  private JComponent newContentPane() {
    final CardLayout pages = new CardLayout();
    final JPanel pagePanel = new JPanel(pages);
    Arrays.stream(SettingsPage.values())
        .forEach(page -> pagePanel.add(newPagePanel(page), page.name()));
    sidebar = new SettingsSidebar(page -> pages.show(pagePanel, page.name()));

    final JPanel content = new JPanel(new BorderLayout());
    content.add(sidebar.getComponent(), BorderLayout.WEST);
    content.add(
        new JPanelBuilder().borderLayout().addCenter(pagePanel).addSouth(newButtonPanel()).build(),
        BorderLayout.CENTER);
    sidebar.select(SettingsPage.values()[0]);
    return content;
  }

  private JComponent newPagePanel(final SettingsPage page) {
    final JPanel panel = new JPanelBuilder().boxLayoutVertical().build();
    panel.setBorder(BorderFactory.createEmptyBorder(16, 26, 10, 26));
    addRow(
        panel,
        SettingsStyle.label(
            page.getTitle(), label -> label.setFont(SettingsStyle.font(Font.BOLD, 1.7f))));
    for (final SettingsSection section : SettingsSection.values()) {
      if (section.getPage() == page) {
        addSection(panel, section);
      }
    }
    final JPanel asWideAsThePage = new ScrollableJPanel();
    asWideAsThePage.setLayout(new BorderLayout());
    asWideAsThePage.add(panel, BorderLayout.NORTH);
    final JScrollPane scroll = SwingComponents.newJScrollPane(asWideAsThePage);
    scroll.getVerticalScrollBar().setUnitIncrement(UIScale.scale(16));
    return scroll;
  }

  private void addSection(final JPanel panel, final SettingsSection section) {
    if (!section.getHeading().isBlank()) {
      panel.add(Box.createVerticalStrut(UIScale.scale(14)));
      addRow(
          panel,
          SettingsStyle.label(
              section.getHeading(),
              label -> {
                label.setFont(SettingsStyle.font(Font.BOLD, 1.2f));
                label.setForeground(SettingsStyle.mutedForeground());
              }));
    }
    getSettings(section)
        .forEach(
            setting -> {
              final SettingRow row =
                  new SettingRow(setting.newSelectionComponent(), flushTimer::restart);
              rowsBySetting.put(setting, row);
              addRow(panel, row.newPanel(setting.getTitle(), setting.getDescription()));
              addRow(panel, new JSeparator());
            });
  }

  private static void addRow(final JPanel panel, final JComponent row) {
    row.setAlignmentX(0);
    panel.add(row);
  }

  private static List<ClientSettingSwingUiBinding> getSettings(final SettingsSection section) {
    return Arrays.stream(ClientSettingSwingUiBinding.values())
        .filter(setting -> setting.getSection() == section)
        .toList();
  }

  private JComponent newButtonPanel() {
    return new JPanelBuilder()
        .border(10, 26, 12, 26)
        .boxLayoutHorizontal()
        .add(
            new JButtonBuilder()
                .title(I18n.text("settings.SettingsWindow.resetToDefault"))
                .actionListener(this::resetPageToDefault)
                .build())
        .addHorizontalGlue()
        .add(
            new JButtonBuilder()
                .title(I18n.text("common.close"))
                .actionListener(this::close)
                .build())
        .build();
  }

  private void resetPageToDefault() {
    final SettingsPage page = Preconditions.checkNotNull(sidebar).getSelected();
    rowsBySetting.forEach(
        (setting, row) -> {
          if (setting.getSection().getPage() == page) {
            row.resetToDefault();
          }
        });
  }
}
