package games.strategy.engine.lobby.client.ui;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.framework.GameProcess;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.startup.ui.ServerOptions;
import games.strategy.engine.lobby.client.login.LoginResult;
import games.strategy.engine.lobby.client.ui.action.ShowPlayersAction;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.MouseEvent;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JToolBar;
import javax.swing.ListSelectionModel;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableRowSorter;
import org.triplea.lobby.common.GameDescription;
import org.triplea.swing.MouseListenerBuilder;
import org.triplea.swing.SwingAction;

class LobbyGamePanel extends JPanel {
  private static final long serialVersionUID = -2576314388949606337L;
  private final JFrame parent;
  private final JButton joinGameButton;
  private final LobbyGameTableModel gameTableModel;
  private final LobbyGameListingModel gameListingModel;
  private final LoginResult loginResult;
  private final JTable gameTable;

  LobbyGamePanel(
      final JFrame parent,
      final LoginResult loginResult,
      final LobbyGameTableModel lobbyGameTableModel,
      final LobbyGameListingModel gameListingModel) {
    this.parent = parent;
    this.loginResult = loginResult;
    this.gameTableModel = lobbyGameTableModel;
    this.gameListingModel = gameListingModel;

    final JButton hostGameButton = new JButton(I18n.text("lobby.LobbyGamePanel.hostGame"));
    joinGameButton = new JButton(I18n.text("lobby.LobbyGamePanel.joinGame"));

    gameTable =
        new JTable(gameTableModel) {
          @Override
          // Italic font for bot rows; zebra striping for unselected rows.
          public Component prepareRenderer(
              final TableCellRenderer renderer, final int rowIndex, final int colIndex) {

            final Component component = super.prepareRenderer(renderer, rowIndex, colIndex);
            final var gameDescription = lobbyGameTableModel.get(convertRowIndexToModel(rowIndex));
            component.setFont(
                gameDescription.isBot()
                    ? UIManager.getDefaults().getFont("Table.font").deriveFont(Font.ITALIC)
                    : UIManager.getDefaults().getFont("Table.font"));
            if (!isRowSelected(rowIndex)) {
              component.setBackground(
                  rowIndex % 2 == 0
                      ? getBackground()
                      : UIManager.getColor("Table.alternateRowColor"));
            }
            return component;
          }

          @Override
          // The Host, Name and Comments columns truncate with an ellipsis; show the full text on
          // hover so two similarly-named games remain distinguishable.
          public String getToolTipText(final MouseEvent event) {
            final int viewRow = rowAtPoint(event.getPoint());
            final int viewColumn = columnAtPoint(event.getPoint());
            if (viewRow < 0 || viewColumn < 0) {
              return null;
            }
            final int modelColumn = convertColumnIndexToModel(viewColumn);
            if (modelColumn == lobbyGameTableModel.getColumnIndex(LobbyGameTableModel.Column.Host)
                || modelColumn
                    == lobbyGameTableModel.getColumnIndex(LobbyGameTableModel.Column.Name)
                || modelColumn
                    == lobbyGameTableModel.getColumnIndex(LobbyGameTableModel.Column.Comments)) {
              final Object value = getValueAt(viewRow, viewColumn);
              final String text = value == null ? "" : value.toString();
              return text.isEmpty() ? null : text;
            }
            return null;
          }
        };
    gameTable.setRowHeight(28);
    gameTable.setShowGrid(false);
    gameTable.setIntercellSpacing(new Dimension(0, 0));
    gameTable
        .getSelectionModel()
        .addListSelectionListener(
            e -> {
              final boolean selected = gameTable.getSelectedRow() >= 0;
              joinGameButton.setEnabled(selected);
            });
    gameTable.addMouseListener(
        new MouseListenerBuilder()
            .mouseClicked(this::mouseClicked)
            .mousePressed(this::mousePressed)
            .mouseReleased(this::mouseOnGamesList)
            .build());

    final TableRowSorter<LobbyGameTableModel> tableSorter = new TableRowSorter<>(gameTableModel);
    // by default, sort by host
    final int hostColumn = gameTableModel.getColumnIndex(LobbyGameTableModel.Column.Host);
    tableSorter.setSortKeys(List.of(new RowSorter.SortKey(hostColumn, SortOrder.DESCENDING)));
    gameTable.setRowSorter(tableSorter);

    // only allow one row to be selected
    gameTable.setColumnSelectionAllowed(false);
    gameTable.setCellSelectionEnabled(false);
    gameTable.setRowSelectionAllowed(true);
    gameTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    // these should add up to 700 at most
    gameTable
        .getColumnModel()
        .getColumn(gameTableModel.getColumnIndex(LobbyGameTableModel.Column.Players))
        .setPreferredWidth(55);
    gameTable
        .getColumnModel()
        .getColumn(gameTableModel.getColumnIndex(LobbyGameTableModel.Column.Round))
        .setPreferredWidth(45);
    gameTable
        .getColumnModel()
        .getColumn(gameTableModel.getColumnIndex(LobbyGameTableModel.Column.P))
        .setPreferredWidth(12);
    if (loginResult.isModerator()) {
      gameTable
          .getColumnModel()
          .getColumn(gameTableModel.getColumnIndex(LobbyGameTableModel.Column.Started))
          .setPreferredWidth(55);
    }
    gameTable
        .getColumnModel()
        .getColumn(gameTableModel.getColumnIndex(LobbyGameTableModel.Column.Status))
        .setPreferredWidth(112);
    gameTable
        .getColumnModel()
        .getColumn(gameTableModel.getColumnIndex(LobbyGameTableModel.Column.Name))
        .setPreferredWidth(156);
    gameTable
        .getColumnModel()
        .getColumn(gameTableModel.getColumnIndex(LobbyGameTableModel.Column.Comments))
        .setPreferredWidth(142);
    gameTable
        .getColumnModel()
        .getColumn(gameTableModel.getColumnIndex(LobbyGameTableModel.Column.Host))
        .setPreferredWidth(67);

    // Render the password column as a centred lock symbol instead of a raw "*".
    final var passwordColumn =
        gameTable
            .getColumnModel()
            .getColumn(gameTableModel.getColumnIndex(LobbyGameTableModel.Column.P));
    passwordColumn.setHeaderValue("🔒");
    passwordColumn.setCellRenderer(
        new DefaultTableCellRenderer() {
          @Override
          public Component getTableCellRendererComponent(
              final JTable table,
              final Object value,
              final boolean isSelected,
              final boolean hasFocus,
              final int row,
              final int column) {
            final JLabel label =
                (JLabel)
                    super.getTableCellRendererComponent(
                        table, value, isSelected, hasFocus, row, column);
            label.setText("*".equals(value) ? "🔒" : "");
            label.setHorizontalAlignment(SwingConstants.CENTER);
            return label;
          }
        });

    final JScrollPane scroll = new JScrollPane(gameTable);
    setLayout(new BorderLayout());
    add(scroll, BorderLayout.CENTER);
    final JToolBar toolBar = new JToolBar();
    toolBar.add(hostGameButton);
    toolBar.add(joinGameButton);
    toolBar.setFloatable(false);
    add(toolBar, BorderLayout.SOUTH);

    hostGameButton.addActionListener(e -> hostGame());
    joinGameButton.addActionListener(e -> joinGame());
  }

  private void mouseClicked(final MouseEvent mouseEvent) {
    if (mouseEvent.getClickCount() == 2) {
      joinGame();
    }
    mouseOnGamesList(mouseEvent);
  }

  private void mousePressed(final MouseEvent mouseEvent) {
    // right clicks do not 'select' a row by default. so force a row selection at the mouse
    // point.
    final int r = gameTable.rowAtPoint(mouseEvent.getPoint());
    if (r >= 0 && r < gameTable.getRowCount()) {
      gameTable.setRowSelectionInterval(r, r);
    } else {
      gameTable.clearSelection();
    }
    mouseOnGamesList(mouseEvent);
  }

  private void mouseOnGamesList(final MouseEvent mouseEvent) {
    if (!mouseEvent.isPopupTrigger()) {
      return;
    }
    if (!SwingUtilities.isRightMouseButton(mouseEvent)) {
      return;
    }
    final int selectedIndex = gameTable.getSelectedRow();
    if (selectedIndex == -1) {
      return;
    }

    final JPopupMenu menu = new JPopupMenu();

    List.of(
            SwingAction.of(I18n.text("lobby.LobbyGamePanel.joinGame"), this::joinGame),
            SwingAction.of(I18n.text("lobby.LobbyGamePanel.hostGame"), this::hostGame),
            ShowPlayersAction.builder()
                .parentWindow(parent)
                .gameIdSelection(
                    () ->
                        gameTableModel.getGameListingForRow(
                            gameTable.convertRowIndexToModel(gameTable.getSelectedRow())))
                .playerToLobbyConnection(gameListingModel.getConnection())
                .build()
                .buildSwingAction())
        .forEach(menu::add);

    if (loginResult.isModerator()) {
      menu.addSeparator();
      List.of(
              SwingAction.of(I18n.text("lobby.LobbyGamePanel.bootGame"), e -> bootGame()),
              SwingAction.of(I18n.text("lobby.LobbyGamePanel.shutdown"), e -> shutdownGame()))
          .forEach(menu::add);
    }

    if (menu.getComponentCount() > 0) {
      menu.show(gameTable, mouseEvent.getX(), mouseEvent.getY());
    }
  }

  private void joinGame() {
    final int selectedIndex = gameTable.getSelectedRow();
    if (selectedIndex == -1) {
      return;
    }
    // we sort the table, so get the correct index
    final var description = gameTableModel.get(gameTable.convertRowIndexToModel(selectedIndex));
    if (description.getStatus() == GameDescription.GameStatus.LAUNCHING) {
      // GameProcess.joinGame silently no-ops on a launching game; tell the user why so they
      // don't re-click into a dead action believing the click missed.
      JOptionPane.showMessageDialog(
          JOptionPane.getFrameForComponent(this),
          I18n.text("lobby.LobbyGamePanel.gameStarting.message"),
          I18n.text("lobby.LobbyGamePanel.gameStarting.title"),
          JOptionPane.INFORMATION_MESSAGE);
      return;
    }
    GameProcess.joinGame(description, loginResult.getUsername());
  }

  private void hostGame() {
    final ServerOptions options =
        new ServerOptions(
            JOptionPane.getFrameForComponent(this), loginResult.getUsername(), 3300, true);
    options.setLocationRelativeTo(JOptionPane.getFrameForComponent(this));
    options.setNameEditable(false);
    options.setVisible(true);
    if (!options.getOkPressed()) {
      return;
    }
    GameProcess.hostGame(
        options.getPort(),
        options.getName(),
        options.getComments(),
        options.getPassword(),
        ClientSetting.lobbyUri.getValueOrThrow());
  }

  @VisibleForTesting
  void bootGame() {
    final int selectedIndex = gameTable.getSelectedRow();
    if (selectedIndex == -1) {
      return;
    }
    // The list keeps updating while the question is open, so the row can become another game.
    final String gameId =
        gameTableModel.getGameIdForRow(gameTable.convertRowIndexToModel(selectedIndex));
    final int result =
        JOptionPane.showConfirmDialog(
            null,
            I18n.text("lobby.LobbyGamePanel.bootGame.confirm"),
            I18n.text("lobby.LobbyGamePanel.bootGame.title"),
            JOptionPane.OK_CANCEL_OPTION);
    if (result != JOptionPane.OK_OPTION) {
      return;
    }
    gameListingModel.bootGame(gameId);
    JOptionPane.showMessageDialog(null, I18n.text("lobby.LobbyGamePanel.bootGame.done"));
  }

  @VisibleForTesting
  void shutdownGame() {
    final int selectedIndex = gameTable.getSelectedRow();
    if (selectedIndex == -1) {
      return;
    }
    // The list keeps updating while the question is open, so the row can become another game.
    final String gameId =
        gameTableModel.getGameIdForRow(gameTable.convertRowIndexToModel(selectedIndex));
    final int result =
        JOptionPane.showConfirmDialog(
            null,
            I18n.text("lobby.LobbyGamePanel.shutdown.confirm"),
            I18n.text("lobby.LobbyGamePanel.shutdown.title"),
            JOptionPane.OK_CANCEL_OPTION);
    if (result != JOptionPane.OK_OPTION) {
      return;
    }
    gameListingModel.sendShutdownRequest(gameId);
    JOptionPane.showMessageDialog(parent, I18n.text("lobby.LobbyGamePanel.shutdown.done"));
  }
}
