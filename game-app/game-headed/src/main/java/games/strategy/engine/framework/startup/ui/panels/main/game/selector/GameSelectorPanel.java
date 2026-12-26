package games.strategy.engine.framework.startup.ui.panels.main.game.selector;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Preconditions;
import games.strategy.engine.data.GameData;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.map.download.DownloadMapsWindow;
import games.strategy.engine.framework.map.file.system.loader.InstalledMapsListing;
import games.strategy.engine.framework.network.ui.ChangeGameOptionsClientAction;
import games.strategy.engine.framework.network.ui.ChangeGameToSaveGameClientAction;
import games.strategy.engine.framework.network.ui.SetMapClientAction;
import games.strategy.engine.framework.startup.mc.ClientModel;
import games.strategy.engine.framework.startup.mc.IServerStartupRemote;
import games.strategy.engine.framework.startup.ui.FileBackedGamePropertiesCache;
import games.strategy.engine.framework.startup.ui.FileBackedGamePropertiesCache.Scope;
import games.strategy.engine.framework.ui.GameChooser;
import games.strategy.engine.framework.ui.background.BackgroundTaskRunner;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.font.TextAttribute;
import java.nio.file.Path;
import java.util.Map;
import java.util.Observable;
import java.util.Observer;
import javax.annotation.Nullable;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.triplea.java.Interruptibles;
import org.triplea.java.ThreadRunner;
import org.triplea.swing.DialogBuilder;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.SectionHeader;
import org.triplea.swing.SwingAction;

/**
 * Top of the game staging screens: a toolbar to pick the game, and a header naming the selected
 * game. Also owns the {@link GameOptionsPanel} shown beside the setup panel.
 */
public final class GameSelectorPanel extends JPanel implements Observer {
  private static final long serialVersionUID = -4598107601238030020L;
  private static final int TITLE_GAP = 4;

  private final GameSelectorModel model;
  private final FileBackedGamePropertiesCache gamePropertiesCache;
  private final GameOptionsPanel gameOptionsPanel;
  @Nullable private GameData lastUsedOptionsLoadedInto;

  /** What the player set before leaving the local screen, to put back on the way in again. */
  private Map<String, Object> localPerPlayerOptions = Map.of();

  private Scope optionScope = Scope.SHARED;
  private final JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
  private final JLabel nameText = new JLabel();
  private final JLabel saveGameText = new JLabel();
  private final JLabel roundText = new JLabel();
  private final MapThumbnail mapThumbnail;

  /** Thumbnail and title: a mouse shortcut for Select Game, so it takes no keyboard focus. */
  private final JPanel changeGameTarget = new JPanel(new BorderLayout());

  private boolean changeGameTargetEnabled;

  private final JButton loadNewGame =
      new JButtonBuilder()
          .title(I18n.text("setup.GameSelectorPanel.selectGame"))
          .toolTip(I18n.text("setup.GameSelectorPanel.selectGame.Tltp"))
          .build();

  private final JButton loadSavedGame =
      new JButtonBuilder()
          .title(I18n.text("setup.GameSelectorPanel.savedGame"))
          .toolTip(I18n.text("setup.GameSelectorPanel.savedGame.Tltp"))
          .build();

  /** Options of a game hosted on a bot live on the bot, so they open in a dialog instead. */
  private final JButton hostBotGameOptions =
      new JButtonBuilder()
          .title(I18n.text("setup.GameSelectorPanel.gameOptions"))
          .toolTip(I18n.text("setup.GameSelectorPanel.gameOptions.Tltp"))
          .build();

  public GameSelectorPanel(final GameSelectorModel model) {
    this(model, new FileBackedGamePropertiesCache());
  }

  @VisibleForTesting
  GameSelectorPanel(
      final GameSelectorModel model, final FileBackedGamePropertiesCache gamePropertiesCache) {
    this.model = model;
    this.gamePropertiesCache = gamePropertiesCache;
    gameOptionsPanel = new GameOptionsPanel(model);

    final JButton downloadMapButton =
        new JButtonBuilder()
            .title(I18n.text("startup.SetupPanelModel.btn.DownloadMaps.Lbl"))
            .toolTip(I18n.text("setup.GameSelectorPanel.downloadMaps.Tltp"))
            .actionListener(DownloadMapsWindow::showDownloadMapsWindow)
            .build();
    toolbar.add(loadNewGame);
    toolbar.add(loadSavedGame);
    toolbar.add(downloadMapButton);
    toolbar.add(hostBotGameOptions);
    toolbar.setBorder(SectionHeader.ruleBelow());

    nameText.setFont(nameText.getFont().deriveFont(Font.BOLD, nameText.getFont().getSize2D() + 10));
    final JPanel titleBlock = new JPanel();
    titleBlock.setLayout(new BoxLayout(titleBlock, BoxLayout.Y_AXIS));
    titleBlock.add(nameText);
    titleBlock.add(Box.createVerticalStrut(TITLE_GAP));
    titleBlock.add(roundText);
    titleBlock.add(saveGameText);

    mapThumbnail =
        new MapThumbnail(
            nameText.getFontMetrics(nameText.getFont()).getHeight()
                + TITLE_GAP
                + roundText.getFontMetrics(roundText.getFont()).getHeight());
    changeGameTarget.add(mapThumbnail.getComponent(), BorderLayout.WEST);
    changeGameTarget.add(titleBlock, BorderLayout.CENTER);
    changeGameTarget.setFocusable(false);
    changeGameTarget
        .getAccessibleContext()
        .setAccessibleName(I18n.text("setup.GameSelectorPanel.changeGame"));
    changeGameTarget.addMouseListener(newChangeGameMouseListener());
    final JPanel header = new JPanel(new BorderLayout());
    header.setBorder(BorderFactory.createEmptyBorder(8, 10, 10, 10));
    // WEST keeps the click target to the width of its content
    header.add(changeGameTarget, BorderLayout.WEST);

    setLayout(new BorderLayout());
    setBorder(SectionHeader.ruleBelow());
    add(toolbar, BorderLayout.NORTH);
    add(header, BorderLayout.CENTER);

    loadNewGame.addActionListener(e -> changeGame());

    loadSavedGame.addActionListener(
        e -> {
          if (canSelectLocalGameData()) {
            selectSavedGameFile();
          } else if (canChangeHostBotGameData()) {
            final ClientModel clientModelForHostBots = model.getClientModelForHostBots();
            if (clientModelForHostBots != null) {
              ChangeGameToSaveGameClientAction.execute(
                  clientModelForHostBots.getServerStartup(),
                  JOptionPane.getFrameForComponent(this));
            }
          }
        });

    hostBotGameOptions.addActionListener(
        e -> {
          final ClientModel clientModelForHostBots = model.getClientModelForHostBots();
          if (clientModelForHostBots != null) {
            changeHostBotGameOptions(clientModelForHostBots);
          }
        });

    updateGameData();
  }

  private void setHostBotMap(final ClientModel clientModel) {
    Preconditions.checkState(SwingUtilities.isEventDispatchThread(), "Should be run on EDT!");
    ThreadRunner.runInNewThread(
        () -> {
          final var action = new SetMapClientAction(this, clientModel.getServerStartup());
          SwingUtilities.invokeLater(action::run);
        });
  }

  private void changeHostBotGameOptions(final ClientModel clientModel) {
    Preconditions.checkState(SwingUtilities.isEventDispatchThread(), "Should be run on EDT!");
    ThreadRunner.runInNewThread(
        () -> {
          final IServerStartupRemote startupRemote = clientModel.getServerStartup();
          final byte[] oldBytes = startupRemote.getGameOptions();
          SwingUtilities.invokeLater(
              () -> ChangeGameOptionsClientAction.run(this, oldBytes, startupRemote));
        });
  }

  private MouseAdapter newChangeGameMouseListener() {
    return new MouseAdapter() {
      @Override
      public void mouseClicked(final MouseEvent e) {
        if (changeGameTargetEnabled && SwingUtilities.isLeftMouseButton(e)) {
          changeGame();
        }
      }

      @Override
      public void mouseEntered(final MouseEvent e) {
        setTitleUnderlined(changeGameTargetEnabled);
      }

      @Override
      public void mouseExited(final MouseEvent e) {
        setTitleUnderlined(false);
      }
    };
  }

  private void setTitleUnderlined(final boolean underlined) {
    nameText.setFont(
        nameText
            .getFont()
            .deriveFont(
                Map.of(TextAttribute.UNDERLINE, underlined ? TextAttribute.UNDERLINE_ON : -1)));
  }

  private void changeGame() {
    if (canSelectLocalGameData()) {
      selectGameFile();
    } else if (canChangeHostBotGameData()) {
      final ClientModel clientModelForHostBots = model.getClientModelForHostBots();
      if (clientModelForHostBots != null) {
        setHostBotMap(clientModelForHostBots);
      }
    }
  }

  public GameOptionsPanel getGameOptionsPanel() {
    return gameOptionsPanel;
  }

  private void updateGameData() {
    SwingAction.invokeNowOrLater(
        () -> {
          final String gameName = model.getGameName();
          nameText.setText(
              isUnset(gameName) ? I18n.text("setup.GameSelectorPanel.noGameSelected") : gameName);
          roundText.setText(I18n.text("setup.GameSelectorPanel.round", model.getGameRound()));
          roundText.setVisible(!isUnset(model.getGameRound()));
          saveGameText.setText(
              I18n.text("setup.GameSelectorPanel.loadedSaveGame", model.getFileName()));
          saveGameText.setVisible(!isUnset(model.getFileName()));
          final GameData gameData = model.getGameData();
          if (gameData == null) {
            mapThumbnail.clear();
          } else {
            mapThumbnail.showMap(gameData.getMapName());
          }

          final boolean canChangeHostBotGameData = canChangeHostBotGameData();
          final boolean canChangeGame = canSelectLocalGameData() || canChangeHostBotGameData;
          // network clients can't change the game, but may need to download its map
          loadNewGame.setVisible(canChangeGame);
          loadSavedGame.setVisible(canChangeGame);
          hostBotGameOptions.setVisible(canChangeHostBotGameData);
          setChangeGameTargetEnabled(canChangeGame);
        });
    gameOptionsPanel.update();
    loadLastUsedOptions();
  }

  private void setChangeGameTargetEnabled(final boolean enabled) {
    changeGameTargetEnabled = enabled;
    changeGameTarget.setCursor(enabled ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
    changeGameTarget.setToolTipText(
        enabled ? I18n.text("setup.GameSelectorPanel.changeGame.Tltp") : null);
    if (!enabled) {
      setTitleUnderlined(false);
    }
  }

  /** Gives a newly loaded game the options it was last played with. */
  private synchronized void loadLastUsedOptions() {
    final GameData data = model.getGameData();
    if (data == null || data == lastUsedOptionsLoadedInto || !canStartNewGame(data)) {
      return;
    }
    gameOptionsPanel
        .getOriginalValues(data)
        .ifPresent(
            defaults -> {
              lastUsedOptionsLoadedInto = data;
              localPerPlayerOptions = Map.of();
              gamePropertiesCache.loadOptionsInto(data, defaults, optionScope);
              // the editors may have been built before the remembered values were set
              gameOptionsPanel.refresh();
            });
  }

  /**
   * Sets which options the staging screen now shown remembers and loads: per-player options such as
   * bids only for a game played on this computer, so a solo handicap never reaches an opponent.
   */
  public synchronized void setOptionScope(final Scope scope) {
    final Scope previous = optionScope;
    optionScope = scope;
    final GameData data = model.getGameData();
    if (scope == previous || data == null || data != lastUsedOptionsLoadedInto) {
      return;
    }
    gameOptionsPanel
        .getOriginalValues(data)
        .ifPresent(
            defaults -> {
              if (scope == Scope.ALL) {
                gamePropertiesCache.loadPerPlayerOptionsInto(data, defaults);
                FileBackedGamePropertiesCache.setPerPlayerOptions(data, localPerPlayerOptions);
              } else {
                localPerPlayerOptions = FileBackedGamePropertiesCache.getPerPlayerOptions(data);
                FileBackedGamePropertiesCache.setPerPlayerOptions(data, defaults);
              }
              gameOptionsPanel.refresh();
            });
  }

  /**
   * Remembers the options of the game about to start, so the game opens with them next time. Call
   * it when the game starts; it does nothing for saved games or games set up by a host.
   */
  public synchronized void rememberGameOptions() {
    final GameData data = model.getGameData();
    if (data != null && canStartNewGame(data)) {
      gameOptionsPanel
          .getOriginalValues(data)
          .ifPresent(defaults -> gamePropertiesCache.rememberOptions(data, defaults, optionScope));
    }
  }

  /** A saved game keeps its own options, and a network client's options belong to the host. */
  private boolean canStartNewGame(final GameData data) {
    return model.isCanSelect() && data.getSaveGameFileName().isEmpty();
  }

  /** {@link GameSelectorModel} reports a missing name, round or file as "-". */
  private static boolean isUnset(final String value) {
    return "-".equals(value);
  }

  private boolean canSelectLocalGameData() {
    return model != null && model.isCanSelect();
  }

  private boolean canChangeHostBotGameData() {
    return model != null && model.isHostIsHeadlessBot();
  }

  @Override
  public void update(final Observable o, final Object arg) {
    updateGameData();
  }

  private void selectSavedGameFile() {
    GameFileSelector.builder()
        .fileDoesNotExistAction(
            file ->
                DialogBuilder.builder()
                    .parent(this)
                    .title(I18n.text("setup.GameSelectorPanel.fileNotFound.title"))
                    .errorMessage(
                        I18n.text("setup.GameSelectorPanel.fileNotFound", file.toAbsolutePath()))
                    .showDialog())
        .build()
        .selectGameFile(JOptionPane.getFrameForComponent(this))
        .ifPresent(this::loadSaveFile);
  }

  public void loadSaveFile(final Path file) {
    new SaveGameLoader(model, file, () -> {}).load();
  }

  private void selectGameFile() {
    try {
      final InstalledMapsListing installedMapsListing =
          BackgroundTaskRunner.runInBackgroundAndReturn(
              I18n.text("setup.GameSelectorPanel.loadingGames"),
              InstalledMapsListing::parseMapFiles);

      GameChooser.chooseGame(
          JOptionPane.getFrameForComponent(this),
          installedMapsListing,
          model.getGameName(),
          this::gameSelected);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  public void gameSelected(final Path gameFile) {
    // with a save loaded, the same map still loads: starting it afresh is a real change
    if (model.isNewGameOf(gameFile)) {
      return;
    }
    Interruptibles.awaitResult(
            () ->
                BackgroundTaskRunner.runInBackgroundAndReturn(
                    I18n.text("setup.GameSelectorPanel.loadingMap"),
                    () -> GameSelectorModel.parseMap(gameFile)))
        .result
        // This also runs in the background, since a host sends the new map's name to the lobby.
        .ifPresent(
            gameData ->
                BackgroundTaskRunner.runInBackground(
                    I18n.text("setup.GameSelectorPanel.loadingMap"),
                    () -> model.selectMap(gameFile, gameData.orElse(null))));
  }
}
