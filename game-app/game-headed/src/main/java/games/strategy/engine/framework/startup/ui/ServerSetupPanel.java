package games.strategy.engine.framework.startup.ui;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.framework.I18nEngineFramework;
import games.strategy.engine.framework.I18nResourceBundle;
import games.strategy.engine.framework.network.ui.BanPlayerAction;
import games.strategy.engine.framework.network.ui.BootPlayerAction;
import games.strategy.engine.framework.network.ui.SetPasswordAction;
import games.strategy.engine.framework.startup.LobbyWatcherThread;
import games.strategy.engine.framework.startup.launcher.ILauncher;
import games.strategy.engine.framework.startup.login.ClientLoginValidator;
import games.strategy.engine.framework.startup.mc.HeadedPlayerTypes;
import games.strategy.engine.framework.startup.mc.IRemoteModelListener;
import games.strategy.engine.framework.startup.mc.ServerModel;
import games.strategy.engine.framework.startup.ui.panels.main.game.selector.GameSelectorModel;
import games.strategy.engine.lobby.client.ui.action.EditGameCommentAction;
import games.strategy.engine.lobby.client.ui.action.RemoveGameFromLobbyAction;
import games.strategy.net.IServerMessenger;
import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import lombok.Getter;
import org.triplea.game.chat.ChatModel;
import org.triplea.game.startup.SetupModel;
import org.triplea.java.collections.CollectionUtils;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.SectionHeader;
import org.triplea.swing.SwingComponents;
import org.triplea.thread.EventThreadChecks;

/**
 * Setup panel displayed for hosting a non-lobby network game (using host option from main panel).
 */
public class ServerSetupPanel extends SetupPanel implements IRemoteModelListener {
  private static final long serialVersionUID = -2849872641665561807L;
  private final ServerModel model;
  private JTextField portField;
  private JTextField addressField;
  private JTextField nameField;
  private List<PlayerRow> playerRows = new ArrayList<>();
  private final GameSelectorModel gameSelectorModel;
  private JPanel infoPanel;
  private JPanel networkPanel;

  public ServerSetupPanel(final ServerModel model, final GameSelectorModel gameSelectorModel) {
    this.model = model;
    this.gameSelectorModel = gameSelectorModel;
    this.model.setRemoteModelListener(this);

    createComponents();
    layoutComponents();
    internalPlayerListChanged();
  }

  private void createComponents() {
    final IServerMessenger messenger = model.getMessenger();
    portField = newReadOnlyValue("" + messenger.getHostingAddress().getPort());
    addressField = newReadOnlyValue(messenger.getHostingAddress().getAddress().getHostAddress());
    nameField = newReadOnlyValue(messenger.getLocalNode().getName());
    infoPanel = new JPanel();
    networkPanel = new JPanel();
  }

  /** A value the user can select and copy but not edit, so it is drawn as text, not as a field. */
  private static JTextField newReadOnlyValue(final String text) {
    final JTextField field = new JTextField(text);
    field.setEditable(false);
    field.setBorder(null);
    field.setOpaque(false);
    return field;
  }

  private void layoutComponents() {
    final I18nResourceBundle bundle = I18nEngineFramework.get();
    setLayout(new BorderLayout());
    infoPanel.setLayout(new GridBagLayout());
    infoPanel.add(
        SectionHeader.create(bundle.getText("startup.ServerSetupPanel.connection.Lbl")),
        new GridBagConstraints(
            0,
            0,
            GridBagConstraints.REMAINDER,
            1,
            1.0,
            0,
            GridBagConstraints.WEST,
            GridBagConstraints.HORIZONTAL,
            new Insets(0, 0, 4, 0),
            0,
            0));
    final JButton copyAddress =
        new JButtonBuilder()
            .title("Copy")
            .toolTip("Copy the address and port, to send to the other players")
            .actionListener(
                () ->
                    Toolkit.getDefaultToolkit()
                        .getSystemClipboard()
                        .setContents(
                            new StringSelection(addressField.getText() + ":" + portField.getText()),
                            null))
            .build();
    addInfoRow(1, bundle.getText("startup.ServerSetupPanel.infoPanel.Name.Lbl"), nameField, null);
    addInfoRow(
        2,
        bundle.getText("startup.ServerSetupPanel.infoPanel.Address.Lbl"),
        addressField,
        copyAddress);
    addInfoRow(3, bundle.getText("startup.ServerSetupPanel.infoPanel.Port.Lbl"), portField, null);
    add(infoPanel, BorderLayout.NORTH);
  }

  private void addInfoRow(
      final int row,
      final String label,
      final JTextField value,
      @Nullable final JComponent action) {
    infoPanel.add(
        new JLabel(label),
        new GridBagConstraints(
            0,
            row,
            1,
            1,
            0,
            0,
            GridBagConstraints.WEST,
            GridBagConstraints.NONE,
            new Insets(4, 0, 0, 12),
            0,
            0));
    infoPanel.add(
        value,
        new GridBagConstraints(
            1,
            row,
            1,
            1,
            0,
            0,
            GridBagConstraints.WEST,
            GridBagConstraints.NONE,
            new Insets(4, 0, 0, 8),
            0,
            0));
    if (action != null) {
      infoPanel.add(
          action,
          new GridBagConstraints(
              2,
              row,
              1,
              1,
              0,
              0,
              GridBagConstraints.WEST,
              GridBagConstraints.NONE,
              new Insets(4, 0, 0, 0),
              0,
              0));
    }
  }

  private void layoutPlayers() {
    final JPanel players = new JPanel();
    final GridBagLayout layout = new GridBagLayout();
    players.setLayout(layout);
    final Insets spacing = new Insets(3, 0, 0, 16);
    final Insets lastSpacing = new Insets(3, 0, 0, 16);
    int gridx = 0;
    final boolean playersAllowedToBeDisabled =
        !model.getPlayersAllowedToBeDisabled().isEmpty()
            || model.getPlayersEnabledListing().containsValue(Boolean.FALSE);
    final GridBagConstraints enabledPlayerConstraints = new GridBagConstraints();
    if (playersAllowedToBeDisabled) {
      enabledPlayerConstraints.anchor = GridBagConstraints.WEST;
      enabledPlayerConstraints.gridx = gridx++;
      enabledPlayerConstraints.insets = new Insets(3, 0, 0, 8);
    }
    final GridBagConstraints nameConstraints = new GridBagConstraints();
    nameConstraints.anchor = GridBagConstraints.WEST;
    nameConstraints.gridx = gridx++;
    nameConstraints.insets = spacing;
    final GridBagConstraints playerConstraints = new GridBagConstraints();
    playerConstraints.anchor = GridBagConstraints.WEST;
    playerConstraints.gridx = gridx++;
    playerConstraints.insets = spacing;
    final GridBagConstraints localConstraints = new GridBagConstraints();
    localConstraints.anchor = GridBagConstraints.WEST;
    localConstraints.gridx = gridx++;
    localConstraints.insets = spacing;
    final GridBagConstraints typeConstraints = new GridBagConstraints();
    typeConstraints.anchor = GridBagConstraints.WEST;
    typeConstraints.gridx = gridx++;
    typeConstraints.insets = spacing;
    final GridBagConstraints allianceConstraints = new GridBagConstraints();
    allianceConstraints.anchor = GridBagConstraints.WEST;
    allianceConstraints.gridx = gridx;
    allianceConstraints.insets = lastSpacing;
    I18nResourceBundle bundle = I18nEngineFramework.get();
    players.add(
        SectionHeader.create(bundle.getText("startup.SetupPanel.players.Lbl")),
        new GridBagConstraints(
            0,
            0,
            GridBagConstraints.REMAINDER,
            1,
            0,
            0,
            GridBagConstraints.WEST,
            GridBagConstraints.HORIZONTAL,
            new Insets(16, 0, 4, 0),
            0,
            0));
    // an empty last column takes the spare width, keeping the player rows at the left edge
    final JPanel filler = new JPanel();
    final GridBagConstraints fillerConstraints = new GridBagConstraints();
    fillerConstraints.gridx = gridx + 1;
    fillerConstraints.gridy = 1;
    fillerConstraints.weightx = 1;
    layout.setConstraints(filler, fillerConstraints);
    players.add(filler);
    if (playersAllowedToBeDisabled) {
      final JLabel enableLabel = columnHeading(bundle.getText("startup.SetupPanel.enable.Lbl"));
      layout.setConstraints(enableLabel, enabledPlayerConstraints);
      players.add(enableLabel);
    }
    final JLabel nameLabel = columnHeading(bundle.getText("startup.SetupPanel.name.Lbl"));
    layout.setConstraints(nameLabel, nameConstraints);
    players.add(nameLabel);
    final JLabel playedByLabel = columnHeading(bundle.getText("startup.SetupPanel.player.Lbl"));
    layout.setConstraints(playedByLabel, playerConstraints);
    players.add(playedByLabel);
    final JLabel localLabel = columnHeading(bundle.getText("startup.SetupPanel.local.Lbl"));
    layout.setConstraints(localLabel, localConstraints);
    players.add(localLabel);
    final JLabel typeLabel = columnHeading(bundle.getText("startup.SetupPanel.type.Lbl"));
    layout.setConstraints(typeLabel, typeConstraints);
    players.add(typeLabel);
    final JLabel allianceLabel = columnHeading(bundle.getText("startup.SetupPanel.alliance.Lbl"));
    layout.setConstraints(allianceLabel, allianceConstraints);
    players.add(allianceLabel);
    if (playerRows.isEmpty()) {
      final JLabel noPlayers = new JLabel(bundle.getText("startup.SetupPanel.noPlayers.Lbl"));
      layout.setConstraints(noPlayers, nameConstraints);
      players.add(noPlayers);
    }
    for (final PlayerRow row : playerRows) {
      if (playersAllowedToBeDisabled) {
        layout.setConstraints(row.getEnabledPlayer(), enabledPlayerConstraints);
        players.add(row.getEnabledPlayer());
      }
      layout.setConstraints(row.getName(), nameConstraints);
      players.add(row.getName());
      layout.setConstraints(row.getPlayer(), playerConstraints);
      players.add(row.getPlayer());
      layout.setConstraints(row.getLocal(), localConstraints);
      players.add(row.getLocal());
      layout.setConstraints(row.getType(), typeConstraints);
      players.add(row.getType());
      layout.setConstraints(row.getAlliance(), allianceConstraints);
      players.add(row.getAlliance());
      row.getAlliance().addActionListener(e -> allianceRowButtonFired(row));
    }
    removeAll();
    add(infoPanel, BorderLayout.NORTH);
    final JScrollPane scroll =
        new JScrollPane(
            players,
            ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
            ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
    scroll.setBorder(null);
    scroll.setViewportBorder(null);
    add(scroll, BorderLayout.CENTER);
    add(networkPanel, BorderLayout.SOUTH);
    invalidate();
    validate();
  }

  private void allianceRowButtonFired(final PlayerRow playerRow) {
    final boolean playAlliance = !playerRow.isSelectedByHostPlayer();

    playerRows.stream()
        .filter(row -> row.getAlliance().getText().equals(playerRow.getAlliance().getText()))
        .forEach(
            row -> {
              if (playAlliance) {
                row.takePlayerAction();
              } else {
                row.releasePlayerAction();
              }
            });
  }

  @Override
  public void cancel() {
    model.setRemoteModelListener(IRemoteModelListener.NULL_LISTENER);
    model.cancel();
  }

  @Override
  public void postStartGame() {
    SetupModel.clearPbfPbemInformation(gameSelectorModel.getGameData().getProperties());
  }

  @Override
  public boolean canGameStart() {
    return SetupModel.staticCanGameStart(gameSelectorModel, model);
  }

  @Override
  public Optional<String> getStartBlockedReason() {
    if (gameSelectorModel.getGameData() == null) {
      return Optional.of("Select a game to play");
    }
    final Map<String, String> playersToNodes = model.getPlayersToNodeListing();
    if (playersToNodes.isEmpty() || playersToNodes.containsValue(null)) {
      return Optional.of("Every player needs someone to play it: tick Local, or wait for players");
    }
    if (!model.getPlayersEnabledListing().containsValue(Boolean.TRUE)) {
      return Optional.of("Enable at least one player");
    }
    return Optional.empty();
  }

  @Override
  public void playerListChanged() {
    SwingUtilities.invokeLater(this::internalPlayerListChanged);
  }

  @Override
  public void playersTakenChanged() {
    SwingUtilities.invokeLater(this::internalPlayersTakenChanged);
  }

  private void internalPlayersTakenChanged() {
    EventThreadChecks.ensureOnEventDispatchThread();
    final Map<String, String> playersToNode = model.getPlayersToNodeListing();
    final Map<String, Boolean> playersEnabled = model.getPlayersEnabledListing();
    for (final PlayerRow row : playerRows) {
      row.update(playersToNode, playersEnabled);
    }
    super.fireListener();
  }

  private void internalPlayerListChanged() {
    EventThreadChecks.ensureOnEventDispatchThread();
    playerRows = new ArrayList<>();
    final Map<String, String> players = model.getPlayersToNodeListing();
    final Map<String, Boolean> playersEnabled = model.getPlayersEnabledListing();
    final Map<String, String> reloadSelections =
        GamePlayer.currentPlayers(gameSelectorModel.getGameData());
    final List<PlayerTypes.Type> visiblePlayerTypes =
        CollectionUtils.getMatches(HeadedPlayerTypes.getPlayerTypes(), PlayerTypes.Type::isVisible);
    for (final Map.Entry<String, Collection<String>> entry :
        model.getPlayerNamesAndAlliancesInTurnOrder().entrySet()) {
      final String playerName = entry.getKey();
      GamePlayer player = null;
      if (gameSelectorModel.getGameData() != null) {
        player = gameSelectorModel.getGameData().getPlayerList().getPlayerId(playerName);
      }
      PlayerTypes.Type playerType =
          determinePlayerType(playerName, player, reloadSelections, visiblePlayerTypes);
      PlayerRow row = new PlayerRow(playerName, playerType, visiblePlayerTypes, entry.getValue());
      row.update(players, playersEnabled);
      playerRows.add(row);
    }
    layoutPlayers();
    internalPlayersTakenChanged();
  }

  private PlayerTypes.Type determinePlayerType(
      String playerName,
      @Nullable GamePlayer player,
      Map<String, String> reloadSelections,
      List<PlayerTypes.Type> visiblePlayerTypes) {
    final String previousSelection = reloadSelections.get(playerName);
    if (previousSelection != null
        && previousSelection.equalsIgnoreCase(PlayerTypes.PLAYER_TYPE_DEFAULT_LABEL)) {
      return HeadedPlayerTypes.HUMAN_PLAYER;
    } else if (previousSelection != null && !previousSelection.equals("no_one")) {
      // Note: "no_one" comes from `whoAmI` in GamePlayer.java.
      Optional<PlayerTypes.Type> type =
          visiblePlayerTypes.stream().filter(t -> t.getLabel().equals(previousSelection)).findAny();
      if (type.isPresent()) {
        return type.get();
      }
    }

    if (player != null && player.isDefaultTypeAi()) {
      return PlayerTypes.PRO_AI;
    } else if (player != null && player.isDefaultTypeDoesNothing()) {
      return HeadedPlayerTypes.DOES_NOTHING_PLAYER;
    } else if (playerName.startsWith("Neutral") || playerName.startsWith("AI")) {
      return PlayerTypes.PRO_AI;
    } else {
      return HeadedPlayerTypes.HUMAN_PLAYER;
    }
  }

  class PlayerRow {
    private final JLabel nameLabel;
    private final JLabel playerLabel;
    private final JCheckBox localCheckBox;
    private final JCheckBox enabledCheckBox;
    @Getter private final JComboBox<PlayerTypes.Type> type;
    @Getter private final JButton alliance;

    PlayerRow(
        final String playerName,
        final PlayerTypes.Type playerType,
        final Collection<PlayerTypes.Type> playerTypes,
        final Collection<String> playerAlliances) {
      nameLabel = new JLabel(playerName);
      playerLabel = new JLabel(model.getMessenger().getLocalNode().getName());
      type = new JComboBox<>(SwingComponents.newComboBoxModel(playerTypes));
      type.setSelectedItem(playerType);
      model.setLocalPlayerType(nameLabel.getText(), playerType);
      localCheckBox = new JCheckBox();
      localCheckBox.addActionListener(
          e -> {
            if (localCheckBox.isSelected()) {
              model.takePlayer(nameLabel.getText());
            } else {
              model.releasePlayer(nameLabel.getText());
            }
            setWidgetActivation();
          });
      localCheckBox.setSelected(true);
      enabledCheckBox = new JCheckBox();
      enabledCheckBox.addActionListener(
          e -> {
            if (enabledCheckBox.isSelected()) {
              model.enablePlayer(nameLabel.getText());
              type.setSelectedItem(HeadedPlayerTypes.HUMAN_PLAYER);
            } else {
              model.disablePlayer(nameLabel.getText());
              type.setSelectedItem(PlayerTypes.WEAK_AI);
            }
            setWidgetActivation();
          });
      // this gets updated later
      enabledCheckBox.setSelected(true);
      if (playerAlliances.contains(playerName)) {
        alliance = new JButton();
        alliance.setVisible(false);
      } else {
        alliance = new JButton(playerAlliances.toString());
        alliance.setToolTipText(
            I18nEngineFramework.get()
                .getText("startup.SetupPanel.PlayerRow.alliance.Play.Tltp", playerAlliances));
      }
      type.addActionListener(
          e ->
              model.setLocalPlayerType(
                  nameLabel.getText(), (PlayerTypes.Type) type.getSelectedItem()));
    }

    public void takePlayerAction() {
      model.takePlayer(nameLabel.getText());
      alliance.setToolTipText(
          I18nEngineFramework.get()
              .getText("startup.SetupPanel.PlayerRow.alliance.Release.Tltp", alliance.getText()));
      setWidgetActivation();
    }

    public void releasePlayerAction() {
      model.releasePlayer(nameLabel.getText());
      alliance.setToolTipText(
          I18nEngineFramework.get()
              .getText("startup.SetupPanel.PlayerRow.alliance.Play.Tltp", alliance.getText()));
      setWidgetActivation();
    }

    public JLabel getName() {
      return nameLabel;
    }

    public JLabel getPlayer() {
      return playerLabel;
    }

    public JCheckBox getLocal() {
      return localCheckBox;
    }

    JCheckBox getEnabledPlayer() {
      return enabledCheckBox;
    }

    public boolean isSelectedByHostPlayer() {
      return playerLabel.getText().equals(model.getMessenger().getLocalNode().getName());
    }

    public void update(
        final Map<String, String> playersToNodes, final Map<String, Boolean> playersEnabled) {
      String text = playersToNodes.get(nameLabel.getText());
      if (text == null) {
        text = "-";
      }
      playerLabel.setText(text);
      localCheckBox.setSelected(text.equals(model.getMessenger().getLocalNode().getName()));
      enabledCheckBox.setSelected(playersEnabled.get(nameLabel.getText()));
      setWidgetActivation();
    }

    private void setWidgetActivation() {
      type.setEnabled(localCheckBox.isSelected());
      nameLabel.setEnabled(enabledCheckBox.isSelected());
      playerLabel.setEnabled(enabledCheckBox.isSelected());
      localCheckBox.setEnabled(enabledCheckBox.isSelected());
      alliance.setEnabled(enabledCheckBox.isSelected());
      enabledCheckBox.setEnabled(
          model.getPlayersAllowedToBeDisabled().contains(nameLabel.getText()));
    }
  }

  @Override
  public ChatModel getChatModel() {
    return model.getChatModel();
  }

  @Override
  public synchronized Optional<? extends ILauncher> getLauncher() {
    return model.getLauncher();
  }

  @Override
  public List<Action> getUserActions() {
    final List<Action> actions = new ArrayList<>();
    actions.add(new BootPlayerAction(this, model.getMessenger()));
    actions.add(new BanPlayerAction(this, model.getMessenger()));
    actions.add(
        new SetPasswordAction(
            this,
            Optional.ofNullable(model.getLobbyWatcherThread())
                .map(LobbyWatcherThread::getLobbyWatcher)
                .orElse(null),
            (ClientLoginValidator) model.getMessenger().getLoginValidator()));

    Optional.ofNullable(model.getLobbyWatcherThread())
        .map(LobbyWatcherThread::getLobbyWatcher)
        .filter(InGameLobbyWatcherWrapper::isActive)
        .ifPresent(
            watcher -> {
              actions.add(new EditGameCommentAction(watcher, ServerSetupPanel.this));
              actions.add(new RemoveGameFromLobbyAction(watcher));
            });
    return actions;
  }
}
