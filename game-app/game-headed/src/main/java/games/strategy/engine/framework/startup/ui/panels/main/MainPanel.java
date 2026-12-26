package games.strategy.engine.framework.startup.ui.panels.main;

import com.formdev.flatlaf.util.UIScale;
import games.strategy.engine.chat.ChatPanel;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.startup.ui.FileBackedGamePropertiesCache.Scope;
import games.strategy.engine.framework.startup.ui.LaunchScreenStyle;
import games.strategy.engine.framework.startup.ui.LocalSetupPanel;
import games.strategy.engine.framework.startup.ui.MenuPanel;
import games.strategy.engine.framework.startup.ui.SetupPanel;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameOptionsPanel;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameSelectorPanel;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagLayout;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import lombok.Getter;
import org.triplea.game.chat.ChatModel;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.SectionHeader;
import org.triplea.swing.SwingAction;
import org.triplea.swing.jpanel.GridBagConstraintsAnchor;
import org.triplea.swing.jpanel.GridBagConstraintsBuilder;
import org.triplea.swing.jpanel.JPanelBuilder;

/**
 * When the game launches, the MainFrame is loaded which will contain the MainPanel. The contents of
 * the MainPanel are swapped out until a new game has been started (TODO: check if the lobby uses
 * MainPanel at all).
 */
public class MainPanel extends JPanel {
  private static final long serialVersionUID = -5548760379892913464L;
  private static final Dimension initialSize = new Dimension(900, 780);
  private static final float NAVIGATION_FONT_INCREASE = 4;

  /** Unscaled, like the divider size. */
  private static final int PLAYERS_MIN_WIDTH = 360;

  private static final int DIVIDER_SIZE = 5;

  /** Unless the user drags it wider, the game options take at most this share of the screen. */
  private static final double GAME_OPTIONS_MAX_SHARE = 0.45;

  private final JButton playButton =
      new JButtonBuilder()
          .title(I18n.text("startup.MainPanel.btn.Play.Lbl"))
          .toolTip(I18n.text("startup.MainPanel.btn.Play.Tltp"))
          .build();
  private final JButton backButton =
      new JButtonBuilder().title(I18n.text("startup.MainPanel.btn.Back.Lbl")).build();
  private final Supplier<Optional<Runnable>> backAction;
  private final JLabel startBlockedReason = new JLabel();
  private final Component startBlockedReasonBalance = Box.createRigidArea(new Dimension(0, 0));
  private final String playButtonToolTip;

  private final JPanel gameSetupPanelHolder = new JPanelBuilder().borderLayout().build();
  private final JPanel gameOptionsHolder = new JPanelBuilder().borderLayout().build();
  private final JSplitPane gameOptionsSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
  private final JScrollPane gameSetupPanelScroll = new JScrollPane(gameSetupPanelHolder);
  private final GameOptionsPanel gameOptionsPanel;
  private boolean isMenu;
  private boolean fittingGameOptions;
  private boolean draggingGameOptionsDivider;
  private final JPanel mainPanel;
  private final JSplitPane chatSplit;
  private final JPanel chatPanelHolder = new JPanelBuilder().height(62).borderLayout().build();
  private SetupPanel gameSetupPanel;
  @Getter private final GameSelectorPanel gameSelectorPanel;

  /**
   * MainPanel is the full contents of the 'mainFrame'. This panel represents the welcome screen and
   * subsequent screens.
   */
  MainPanel(
      final Runnable quitAction,
      final GameSelectorPanel gameSelectorPanel,
      final Consumer<MainPanel> launchAction,
      @Nullable final ChatModel chatModel,
      final Supplier<Optional<Runnable>> backAction) {
    this.gameSelectorPanel = gameSelectorPanel;
    this.backAction = backAction;
    playButton.addActionListener(e -> launchAction.accept(this));
    playButtonToolTip = playButton.getToolTipText();
    backButton.addActionListener(e -> backAction.get().ifPresent(Runnable::run));

    gameSetupPanelScroll.setBorder(BorderFactory.createEmptyBorder());
    chatSplit = new JSplitPane();
    chatSplit.setOrientation(JSplitPane.VERTICAL_SPLIT);
    chatSplit.setResizeWeight(0.8);
    chatSplit.setOneTouchExpandable(false);
    chatSplit.setDividerSize(5);

    gameOptionsPanel = gameSelectorPanel.getGameOptionsPanel();
    gameOptionsHolder.add(gameOptionsPanel, BorderLayout.CENTER);
    gameOptionsSplit.setLeftComponent(gameOptionsHolder);
    gameOptionsSplit.setRightComponent(gameSetupPanelScroll);
    gameOptionsSplit.setBorder(BorderFactory.createEmptyBorder());
    gameOptionsSplit.setResizeWeight(0);
    gameOptionsSplit.setContinuousLayout(true);
    listenToGameOptionsDivider();
    gameOptionsSplit.addPropertyChangeListener(
        "UI",
        e -> {
          // a new UI brings a new divider, and with a UI scale change, new sizes
          listenToGameOptionsDivider();
          SwingUtilities.invokeLater(this::fitGameOptions);
        });
    gameOptionsSplit.addPropertyChangeListener(
        JSplitPane.DIVIDER_LOCATION_PROPERTY,
        e -> {
          // F8 gives the split pane focus to move the divider with the keyboard
          if (!fittingGameOptions && !draggingGameOptionsDivider && gameOptionsSplit.hasFocus()) {
            saveGameOptionsWidth();
          }
        });
    gameOptionsSplit.addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(final ComponentEvent e) {
            fitGameOptions();
          }
        });
    // set when a game loads or the UI scale changes
    gameOptionsPanel.addPropertyChangeListener("preferredSize", e -> fitGameOptions());
    gameOptionsPanel.addPropertyChangeListener("minimumSize", e -> fitGameOptions());
    gameOptionsPanel.addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentShown(final ComponentEvent e) {
            showGameOptions();
          }

          @Override
          public void componentHidden(final ComponentEvent e) {
            showGameOptions();
          }
        });
    showGameOptions();

    mainPanel =
        new JPanelBuilder()
            .border(0)
            .borderLayout()
            .addNorth(gameSelectorPanel)
            .addCenter(gameOptionsSplit)
            .build();
    setLayout(new BorderLayout());

    if (chatModel instanceof ChatPanel) {
      addChat((ChatPanel) chatModel);
    } else {
      add(mainPanel, BorderLayout.CENTER);
    }

    final JButton quitButton =
        new JButtonBuilder()
            .title(I18n.text("startup.MainPanel.btn.Quit.Lbl"))
            .toolTip(I18n.text("startup.MainPanel.btn.Quit.Tltp"))
            .actionListener(quitAction)
            .build();
    for (final JButton button : List.of(playButton, backButton, quitButton)) {
      button.setText(button.getText().toUpperCase(Locale.ROOT));
    }
    LaunchScreenStyle.styleAsPrimary(playButton, NAVIGATION_FONT_INCREASE);
    LaunchScreenStyle.styleAsMenuItem(backButton, NAVIGATION_FONT_INCREASE);
    LaunchScreenStyle.styleAsMenuItem(quitButton, NAVIGATION_FONT_INCREASE);
    startBlockedReason.setForeground(UIManager.getColor("Label.disabledForeground"));
    final JPanel navigation =
        new JPanelBuilder().add(playButton).add(backButton).add(quitButton).build();
    // the reason sits left of Play; an equally wide strut on the right keeps the buttons centred
    final JPanel buttonsPanel = new JPanel(new GridBagLayout());
    buttonsPanel.add(
        startBlockedReason,
        new GridBagConstraintsBuilder(0, 0)
            .weightX(1)
            .anchor(GridBagConstraintsAnchor.EAST)
            .build());
    buttonsPanel.add(navigation, new GridBagConstraintsBuilder(1, 0).build());
    buttonsPanel.add(
        startBlockedReasonBalance, new GridBagConstraintsBuilder(2, 0).weightX(1).build());
    buttonsPanel.setBorder(
        BorderFactory.createCompoundBorder(
            SectionHeader.ruleAbove(), BorderFactory.createEmptyBorder(6, 0, 6, 0)));
    add(buttonsPanel, BorderLayout.SOUTH);
    setPreferredSize(initialSize);
    updatePlayButtonState();
    LaunchScreenStyle.install(this);
  }

  public void loadSaveFile(final Path file) {
    gameSelectorPanel.loadSaveFile(file);
  }

  /** Returns true while a game is set up with other players, on this computer or on another. */
  public boolean isNetworkGame() {
    return gameSetupPanel != null && gameSetupPanel.getChatModel() != null;
  }

  /** Shows the game options on staging screens whose game has any, without an idle divider. */
  private void showGameOptions() {
    final boolean shown = !isMenu && gameOptionsPanel.isVisible();
    gameOptionsHolder.setVisible(shown);
    if (shown) {
      // the split pane collapses a hidden side, so it has to be sized again
      fitGameOptions();
    } else {
      gameOptionsSplit.setDividerSize(0);
    }
  }

  /**
   * Remembers a width the user dragged the game options to, and resets it to fit their content on a
   * double click.
   */
  private void listenToGameOptionsDivider() {
    if (!(gameOptionsSplit.getUI() instanceof BasicSplitPaneUI splitPaneUi)) {
      return;
    }
    splitPaneUi
        .getDivider()
        .addMouseListener(
            new MouseAdapter() {
              private int pressedAt;

              @Override
              public void mousePressed(final MouseEvent e) {
                draggingGameOptionsDivider = true;
                pressedAt = gameOptionsSplit.getDividerLocation();
              }

              @Override
              public void mouseReleased(final MouseEvent e) {
                draggingGameOptionsDivider = false;
                if (gameOptionsSplit.getDividerLocation() != pressedAt) {
                  saveGameOptionsWidth();
                }
              }

              @Override
              public void mouseClicked(final MouseEvent e) {
                if (e.getClickCount() == 2) {
                  ClientSetting.gameOptionsPanelWidth.resetValue();
                  fitGameOptions();
                }
              }
            });
  }

  private void saveGameOptionsWidth() {
    ClientSetting.gameOptionsPanelWidth.setValue(
        UIScale.unscale(gameOptionsSplit.getDividerLocation()));
    // a width beyond the content's springs back to it
    SwingUtilities.invokeLater(this::fitGameOptions);
  }

  /**
   * Sizes the game options to fit their content, up to a share of the screen or the width the user
   * dragged them to, always leaving the players and the options their minimum width.
   */
  private void fitGameOptions() {
    if (!gameOptionsHolder.isVisible()) {
      return;
    }
    final int dividerSize = UIScale.scale(DIVIDER_SIZE);
    final int playersMinWidth = UIScale.scale(PLAYERS_MIN_WIDTH);
    gameOptionsSplit.setDividerSize(dividerSize);
    gameSetupPanelScroll.setMinimumSize(new Dimension(playersMinWidth, 0));
    final int fit = gameOptionsHolder.getPreferredSize().width;
    final int splitWidth = gameOptionsSplit.getWidth();
    int width =
        ClientSetting.gameOptionsPanelWidth
            .getValue()
            .map(dragged -> Math.min(fit, UIScale.scale(dragged)))
            .orElseGet(
                () ->
                    splitWidth > 0
                        ? Math.min(fit, (int) (splitWidth * GAME_OPTIONS_MAX_SHARE))
                        : fit);
    if (splitWidth > 0) {
      width = Math.min(width, splitWidth - dividerSize - playersMinWidth);
    }
    width = Math.max(width, gameOptionsHolder.getMinimumSize().width);
    fittingGameOptions = true;
    try {
      gameOptionsSplit.setDividerLocation(width);
    } finally {
      fittingGameOptions = false;
    }
  }

  private void addChat(final Component chatComponent) {
    remove(mainPanel);
    remove(chatSplit);
    chatPanelHolder.removeAll();

    chatPanelHolder.setBorder(SectionHeader.ruleAbove());
    chatPanelHolder.add(chatComponent, BorderLayout.CENTER);
    chatSplit.setTopComponent(mainPanel);
    chatSplit.setBottomComponent(chatPanelHolder);
    add(chatSplit, BorderLayout.CENTER);
  }

  /** This method will 'change' screens, swapping out one setup panel for another. */
  public void setSetupPanel(final SetupPanel panel) {
    if (gameSetupPanel != null) {
      gameSetupPanel.setPanelChangedListener(null);
    }
    gameSetupPanel = panel;
    // Note: The listener on the panel itself only updates widgets and doesn't
    // rebuild the UI components (this method), as that would cause focus to be lost.
    panel.setPanelChangedListener(setupPanel -> updatePlayButtonState());
    updatePlayButtonState();

    isMenu = panel instanceof MenuPanel;
    gameSelectorPanel.setOptionScope(panel instanceof LocalSetupPanel ? Scope.ALL : Scope.SHARED);
    gameSelectorPanel.setVisible(!isMenu);
    showGameOptions();
    playButton.setVisible(!isMenu);
    backButton.setVisible(backAction.get().isPresent());

    gameSetupPanelHolder.removeAll();
    if (isMenu) {
      gameSetupPanelHolder.setBorder(null);
      gameSetupPanelHolder.add(panel, BorderLayout.CENTER);
    } else {
      // staging screens read top-down from the left edge, like the game options beside them
      gameSetupPanelHolder.setBorder(new EmptyBorder(4, 16, 12, 16));
      final JPanel stack = new JPanel(new BorderLayout());
      stack.add(panel, BorderLayout.CENTER);
      final List<Action> actions = gameSetupPanel.getUserActions();
      if (!actions.isEmpty()) {
        final JPanel actionsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        actionsPanel.setBorder(new EmptyBorder(12, 0, 0, 0));
        createUserActionMenu(actionsPanel, actions);
        stack.add(actionsPanel, BorderLayout.SOUTH);
      }
      gameSetupPanelHolder.add(stack, BorderLayout.NORTH);
    }

    Optional.ofNullable(panel.getChatModel())
        .filter(ChatPanel.class::isInstance)
        .map(ChatPanel.class::cast)
        .ifPresentOrElse(
            this::addChat,
            () -> {
              remove(chatSplit);
              add(mainPanel);
            });

    revalidate();
  }

  private static void createUserActionMenu(final JPanel actionsPanel, final List<Action> actions) {
    if (actions.size() == 1) {
      actionsPanel.add(new JButton(actions.get(0)));
      return;
    }
    // if we need this for something other than network, add a way to set it
    final JButton button = new JButton(I18n.text("startup.MainPanel.btn.Network.Lbl"));
    button.addActionListener(
        e -> {
          final JPopupMenu menu = new JPopupMenu();
          for (final Action a : actions) {
            menu.add(a);
          }
          menu.show(button, 0, button.getHeight());
        });
    actionsPanel.add(button);
  }

  public void updatePlayButtonState() {
    SwingAction.invokeNowOrLater(
        () -> {
          final boolean canStart = gameSetupPanel != null && gameSetupPanel.canGameStart();
          playButton.setEnabled(canStart);
          final String reason =
              canStart || gameSetupPanel == null || gameSetupPanel instanceof MenuPanel
                  ? ""
                  : gameSetupPanel.getStartBlockedReason().orElse("");
          startBlockedReason.setText(reason);
          final Dimension balance =
              new Dimension(reason.isEmpty() ? 0 : startBlockedReason.getPreferredSize().width, 0);
          startBlockedReasonBalance.setPreferredSize(balance);
          startBlockedReasonBalance.setMinimumSize(balance);
          startBlockedReasonBalance.getParent().revalidate();
          playButton.setToolTipText(reason.isEmpty() ? playButtonToolTip : reason);
        });
  }
}
