package games.strategy.engine.lobby.client.ui;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.withSettings;

import com.google.common.collect.MoreCollectors;
import com.google.common.util.concurrent.Runnables;
import games.strategy.engine.lobby.client.login.LoginResult;
import games.strategy.net.Node;
import java.net.InetAddress;
import java.time.Instant;
import java.util.stream.Stream;
import javax.swing.JFrame;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;
import org.mockito.MockedStatic;
import org.triplea.http.client.lobby.game.lobby.watcher.LobbyGameListing;
import org.triplea.http.client.web.socket.client.connections.PlayerToLobbyConnection;
import org.triplea.java.Interruptibles;
import org.triplea.lobby.common.GameDescription;
import org.triplea.swing.SwingAction;

/** Games are sorted by host name, descending, so a game of host "z" is listed above all others. */
final class LobbyGamePanelTest {
  private final PlayerToLobbyConnection connection = mock(PlayerToLobbyConnection.class);
  private final LobbyGameListingModel listingModel = new LobbyGameListingModel(connection);

  @Test
  void shutdownSendsThePickedGameWhenAnotherOneTakesItsRowDuringTheQuestion() {
    addGame("picked", "m");

    click(openMenuOnFirstRow(), "Shutdown", JOptionPane.OK_OPTION, () -> addGame("other", "z"));

    verify(connection).sendShutdownRequest("picked");
    verify(connection, never()).sendShutdownRequest("other");
  }

  @Test
  void bootRemovesThePickedGameWhenAnotherOneTakesItsRowDuringTheQuestion() {
    addGame("picked", "m");

    click(openMenuOnFirstRow(), "Boot Game", JOptionPane.OK_OPTION, () -> addGame("other", "z"));

    verify(connection).bootGame("picked");
    verify(connection, never()).bootGame("other");
  }

  @Test
  void shutdownSendsThePickedGameWhenAnotherOneTakesItsRowWhileTheMenuIsOpen() {
    addGame("picked", "m");

    final JPopupMenu menu = openMenuOnFirstRow();
    addGame("other", "z");
    click(menu, "Shutdown", JOptionPane.OK_OPTION, Runnables.doNothing());

    verify(connection).sendShutdownRequest("picked");
    verify(connection, never()).sendShutdownRequest("other");
  }

  @Test
  void bootRemovesThePickedGameWhenAnotherOneTakesItsRowWhileTheMenuIsOpen() {
    addGame("picked", "m");

    final JPopupMenu menu = openMenuOnFirstRow();
    addGame("other", "z");
    click(menu, "Boot Game", JOptionPane.OK_OPTION, Runnables.doNothing());

    verify(connection).bootGame("picked");
    verify(connection, never()).bootGame("other");
  }

  @Test
  void cancelledQuestionsLeaveTheGameAlone() {
    addGame("picked", "m");

    final JPopupMenu menu = openMenuOnFirstRow();
    click(menu, "Shutdown", JOptionPane.CANCEL_OPTION, Runnables.doNothing());
    click(menu, "Boot Game", JOptionPane.CANCEL_OPTION, Runnables.doNothing());

    verify(connection, never()).sendShutdownRequest(anyString());
    verify(connection, never()).bootGame(anyString());
  }

  private JPopupMenu openMenuOnFirstRow() {
    final LobbyGamePanel panel =
        new LobbyGamePanel(
            mock(JFrame.class),
            LoginResult.builder().username(null).apiKey(null).moderator(true).build(),
            new LobbyGameTableModel(true, listingModel),
            listingModel);
    final JTable table = (JTable) ((JScrollPane) panel.getComponent(0)).getViewport().getView();
    table.setRowSelectionInterval(0, 0);
    return panel.createMenuForSelectedGame();
  }

  /** Clicks the menu item and lets the list change before the question is answered. */
  private static void click(
      final JPopupMenu menu, final String item, final int answer, final Runnable listChange) {
    try (MockedStatic<JOptionPane> optionPane =
        mockStatic(JOptionPane.class, withSettings().mockMaker(MockMakers.INLINE))) {
      optionPane
          .when(() -> JOptionPane.showConfirmDialog(any(), any(), any(), anyInt()))
          .thenAnswer(
              invocation -> {
                listChange.run();
                return answer;
              });
      Stream.of(menu.getComponents())
          .filter(JMenuItem.class::isInstance)
          .map(JMenuItem.class::cast)
          .filter(menuItem -> menuItem.getText().equals(item))
          .collect(MoreCollectors.onlyElement())
          .doClick(0);
    }
  }

  private void addGame(final String gameId, final String host) {
    listingModel
        .getLobbyGameBroadcaster()
        .gameUpdated(
            LobbyGameListing.builder()
                .gameId(gameId)
                .lobbyGame(
                    GameDescription.builder()
                        .hostedBy(new Node(host, InetAddress.getLoopbackAddress(), 10))
                        .startDateTime(Instant.EPOCH)
                        .status(GameDescription.GameStatus.IN_PROGRESS)
                        .build()
                        .toLobbyGame())
                .build());
    // The table hears about the new game on the Swing thread.
    Interruptibles.await(() -> SwingAction.invokeAndWait(Runnables.doNothing()));
  }
}
