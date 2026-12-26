package games.strategy.engine.chat;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.startup.mc.messages.ModeratorMessage;
import games.strategy.engine.framework.startup.mc.messages.ModeratorPromoted;
import games.strategy.triplea.EngineImageLoader;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Rectangle;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import javax.swing.Action;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.ListCellRenderer;
import javax.swing.UIManager;
import org.jetbrains.annotations.NonNls;
import org.triplea.domain.data.UserName;
import org.triplea.http.client.lobby.web.socket.messages.envelopes.chat.ChatParticipant;
import org.triplea.java.StringUtils;
import org.triplea.swing.EventThreadJOptionPane;
import org.triplea.swing.SwingAction;

/** A UI component that displays the players participating in a chat. */
public class ChatPlayerPanel extends JPanel implements ChatPlayerListener {
  @NonNls private static final String TAG_MODERATOR = "[Mod]";
  private static final long serialVersionUID = -3153022965393962945L;
  private static final Icon ignoreIcon;

  static {
    ignoreIcon = new ImageIcon(EngineImageLoader.loadImage("images", "ignore.png"));
  }

  private JList<ChatParticipant> players;
  private DefaultListModel<ChatParticipant> listModel;
  private Chat chat;
  // if our renderer is overridden we do not set this directly on the JList,
  // instead we feed it the node name and status as a string
  private ListCellRenderer<Object> setCellRenderer = new DefaultListCellRenderer();
  @VisibleForTesting final List<IPlayerActionFactory> actionFactories = new ArrayList<>();

  private final BiConsumer<UserName, String> statusUpdateListener = (username, status) -> repaint();

  public ChatPlayerPanel(final Chat chat) {
    createComponents();
    layoutComponents();
    setupListeners();
    setChat(chat);
    chat.addMessengersListener(
        (msg, from) -> {
          if (msg instanceof ModeratorPromoted msgModetorPromoted) {
            String newModerator = msgModetorPromoted.getPlayerName();
            for (int i = 0; i < listModel.getSize(); i++) {
              if (listModel.get(i).getUserName().toString().equals(newModerator)) {
                listModel.get(i).setModerator(true);
                break;
              }
            }
          }
        });
  }

  /** Sets the chat whose players will be displayed in this panel. */
  public void setChat(final Chat chat) {
    this.chat = chat;
    if (chat != null) {
      chat.addChatListener(this);
      chat.addStatusUpdateListener(statusUpdateListener);
    } else {
      // empty our player list
      updatePlayerList(List.of());
    }
    repaint();
  }

  /**
   * set minimum size based on players (number and max name length) and distribution to playerIDs.
   */
  private void setDynamicPreferredSize() {
    if (chat == null) {
      return;
    }
    int maxNameLength = 0;
    final FontMetrics fontMetrics = this.getFontMetrics(UIManager.getFont("TextField.font"));
    for (final UserName onlinePlayer : chat.getOnlinePlayers()) {
      maxNameLength = Math.max(maxNameLength, fontMetrics.stringWidth(onlinePlayer.getValue()));
    }
    int iconCounter = 0;
    if (setCellRenderer instanceof PlayerChatRenderer playerChatRenderer) {
      iconCounter = playerChatRenderer.getMaxIconCounter();
    }
    setPreferredSize(new Dimension(maxNameLength + 40 + iconCounter * 14, 80));
  }

  private void createComponents() {
    listModel = new DefaultListModel<>();
    players = new JList<>(listModel);
    players.setCellRenderer(
        (list, node, index, isSelected, cellHasFocus) -> {
          if (setCellRenderer == null) {
            return new JLabel();
          }
          final DefaultListCellRenderer renderer;
          if (setCellRenderer instanceof PlayerChatRenderer) {
            renderer =
                (PlayerChatRenderer)
                    setCellRenderer.getListCellRendererComponent(
                        list, node, index, isSelected, cellHasFocus);
          } else {
            renderer =
                (DefaultListCellRenderer)
                    setCellRenderer.getListCellRendererComponent(
                        list, getDisplayString(node), index, isSelected, cellHasFocus);
          }
          if (chat.isIgnored(UserName.of(node.getUserName()))) {
            renderer.setIcon(ignoreIcon);
          }
          return renderer;
        });
  }

  private void layoutComponents() {
    setLayout(new BorderLayout());
    add(new JScrollPane(players), BorderLayout.CENTER);
  }

  private void setupListeners() {
    players.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseClicked(final MouseEvent e) {
            mouseOnPlayersList(e);
          }

          @Override
          public void mousePressed(final MouseEvent e) {
            mouseOnPlayersList(e);
          }

          @Override
          public void mouseReleased(final MouseEvent e) {
            mouseOnPlayersList(e);
          }
        });
    // Keyboard equivalent of the right-click menu so keyboard-only users can reach the player
    // actions (Slap/Ignore, and the moderator actions).
    players.addKeyListener(
        new KeyAdapter() {
          @Override
          public void keyPressed(final KeyEvent e) {
            if (e.getKeyCode() == KeyEvent.VK_CONTEXT_MENU
                || (e.isShiftDown() && e.getKeyCode() == KeyEvent.VK_F10)) {
              showActionMenuForSelection();
            }
          }
        });
    final JPanel panelReference = this;
    actionFactories.add(
        clickedOn -> {
          // you can't slap or ignore yourself
          if (clickedOn.getUserName().equals(chat.getLocalUserName())) {
            return List.of();
          }
          final boolean isIgnored = chat.isIgnored(UserName.of(clickedOn.getUserName()));
          final Action ignore =
              SwingAction.of(
                  isIgnored
                      ? I18n.text("lobby.ChatPlayerPanel.stopIgnoring")
                      : I18n.text("lobby.ChatPlayerPanel.ignore"),
                  e -> {
                    chat.setIgnored(UserName.of(clickedOn.getUserName()), !isIgnored);
                    repaint();
                  });
          final Action slap =
              SwingAction.of(
                  I18n.text("lobby.ChatPlayerPanel.slap", clickedOn.getUserName()),
                  e -> chat.sendSlap(UserName.of(clickedOn.getUserName())));

          // TODO: add check for if we are moderator
          final Action disconnect =
              SwingAction.of(
                  I18n.text("lobby.ChatPlayerPanel.disconnect", clickedOn.getUserName()),
                  e -> {
                    if (EventThreadJOptionPane.showConfirmDialog(
                        panelReference,
                        I18n.text(
                            "lobby.ChatPlayerPanel.disconnect.confirm", clickedOn.getUserName()),
                        I18n.text("lobby.ChatPlayerPanel.disconnect.title"),
                        EventThreadJOptionPane.ConfirmDialogType.YES_NO)) {
                      chat.getMessengers()
                          .sendToServer(ModeratorMessage.newDisconnect(clickedOn.getUserName()));
                    }
                  });
          // TODO: add check for if we are moderator

          final Action ban =
              SwingAction.of(
                  I18n.text("lobby.ChatPlayerPanel.ban", clickedOn.getUserName()),
                  e -> {
                    if (EventThreadJOptionPane.showConfirmDialog(
                        panelReference,
                        I18n.text("lobby.ChatPlayerPanel.ban.confirm", clickedOn.getUserName()),
                        I18n.text("lobby.ChatPlayerPanel.ban.title"),
                        EventThreadJOptionPane.ConfirmDialogType.YES_NO)) {
                      chat.getMessengers()
                          .sendToServer(ModeratorMessage.newBan(clickedOn.getUserName()));
                    }
                  });

          final Action mute =
              SwingAction.of(
                  I18n.text("lobby.ChatPlayerPanel.mute", clickedOn.getUserName()),
                  e ->
                      chat.getMessengers()
                          .sendToServer(ModeratorMessage.newToggleMute(clickedOn.getUserName())));

          List<Action> availableActions = new ArrayList<>(List.of(slap, ignore));

          boolean currentPlayerIsModerator = false;
          for (int i = 0, n = listModel.getSize(); i < n; i++) {
            var participant = listModel.get(i);
            if (chat.getLocalUserName().equals(participant.getUserName())) {
              currentPlayerIsModerator = participant.isModerator();
              break;
            }
          }

          // these two go to the host of a game, and the lobby adds its own moderator actions
          if (chat.isGameChat() && currentPlayerIsModerator && !clickedOn.isModerator()) {
            availableActions.addAll(List.of(mute, disconnect, ban));
          }
          return availableActions;
        });
  }

  /** The renderer will be passed in a string. */
  public void setPlayerRenderer(final ListCellRenderer<Object> renderer) {
    setCellRenderer = renderer;
    setDynamicPreferredSize();
  }

  private void mouseOnPlayersList(final MouseEvent e) {
    if (!e.isPopupTrigger()) {
      return;
    }
    final int index = players.locationToIndex(e.getPoint());
    if (index == -1) {
      return;
    }
    showActionMenu(index, e.getX(), e.getY());
  }

  private void showActionMenuForSelection() {
    final int index = players.getSelectedIndex();
    if (index == -1) {
      return;
    }
    final Rectangle cell = players.getCellBounds(index, index);
    showActionMenu(index, cell == null ? 0 : cell.x, cell == null ? 0 : cell.y + cell.height);
  }

  private void showActionMenu(final int index, final int x, final int y) {
    final ChatParticipant player = listModel.get(index);
    final JPopupMenu menu = new JPopupMenu();
    boolean hasActions = false;
    for (final IPlayerActionFactory factory : actionFactories) {
      final List<Action> actions = factory.mouseOnPlayer(player);
      if (actions != null && !actions.isEmpty()) {
        if (hasActions) {
          menu.addSeparator();
        }
        hasActions = true;
        for (final Action a : actions) {
          menu.add(a);
        }
      }
    }
    if (hasActions) {
      menu.show(players, x, y);
    }
  }

  @Override
  public synchronized void updatePlayerList(final Collection<ChatParticipant> updatedPlayers) {
    SwingAction.invokeNowOrLater(
        () -> {
          listModel.clear();
          updatedPlayers.stream()
              .sorted(
                  Comparator.comparing(
                      chatParticipant -> chatParticipant.getUserName().toUpperCase(Locale.ENGLISH)))
              .forEach(listModel::addElement);
        });
  }

  private String getDisplayString(final ChatParticipant chatParticipant) {
    if (chat == null) {
      return "";
    }

    final String extra = chatParticipant.isModerator() ? " " + TAG_MODERATOR : "";
    final String status =
        StringUtils.truncate(chat.getStatus(UserName.of(chatParticipant.getUserName())), 25);
    final String suffix = status.isEmpty() ? "" : " (" + status + ")";

    return chatParticipant.getUserName() + extra + suffix;
  }

  /**
   * Add an action factory that will be used to populate the pop up many when right clicking on a
   * player in the chat panel.
   */
  public void addActionFactory(final IPlayerActionFactory actionFactory) {
    actionFactories.add(actionFactory);
  }
}
