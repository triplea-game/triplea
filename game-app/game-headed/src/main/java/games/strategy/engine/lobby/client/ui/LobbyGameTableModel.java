package games.strategy.engine.lobby.client.ui;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.framework.I18n;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.FormatStyle;
import javax.swing.table.AbstractTableModel;
import org.triplea.http.client.lobby.game.lobby.watcher.LobbyGameListing;
import org.triplea.lobby.common.GameDescription;
import org.triplea.lobby.common.LobbyGameUpdateListener;

class LobbyGameTableModel extends AbstractTableModel {
  private static final long serialVersionUID = 6399458368730633993L;

  enum Column {
    Host,
    Name,
    Round,
    Players,
    P,
    Status,
    Comments,
    Started,
    UUID
  }

  private final boolean admin;
  private final LobbyGameListingModel listingModel;

  LobbyGameTableModel(final boolean admin, final LobbyGameListingModel listingModel) {
    this.admin = admin;
    this.listingModel = listingModel;
    // The list changes on the EDT. Posting this to the EDT again would let a repaint run first,
    // with a row count that no longer matches the list.
    listingModel.addChangeListener(this::fireTableDataChanged);
  }

  @VisibleForTesting
  LobbyGameUpdateListener getLobbyGameBroadcaster() {
    return listingModel.getLobbyGameBroadcaster();
  }

  GameDescription get(final int i) {
    return listingModel.getGameDescriptionForRow(i);
  }

  LobbyGameListing getGameListingForRow(final int i) {
    return listingModel.getGameListingForRow(i);
  }

  String getGameIdForRow(final int i) {
    return listingModel.getGameIdForRow(i);
  }

  int getColumnIndex(final Column column) {
    return column.ordinal();
  }

  @Override
  public String getColumnName(final int column) {
    return switch (Column.values()[column]) {
      case Host -> I18n.text("lobby.LobbyGameTableModel.host");
      case Name -> I18n.text("lobby.LobbyGameTableModel.name");
      case Round -> I18n.text("lobby.LobbyGameTableModel.round");
      case Players -> I18n.text("lobby.LobbyGameTableModel.players");
      case Status -> I18n.text("lobby.LobbyGameTableModel.status");
      case Comments -> I18n.text("lobby.LobbyGameTableModel.comments");
      case Started -> I18n.text("lobby.LobbyGameTableModel.started");
      // the password column shows a lock as its title
      case P, UUID -> Column.values()[column].toString();
    };
  }

  @Override
  public Class<?> getColumnClass(final int columnIndex) {
    // The Started column carries a Comparable sort key so header-click sorting is chronological
    // rather than a lexicographic compare of the formatted time strings.
    return Column.values()[columnIndex] == Column.Started ? StartTime.class : Object.class;
  }

  @Override
  public int getColumnCount() {
    final int adminHiddenColumns = admin ? 0 : -1;
    // -1 so we don't display the UUID
    // -1 again if we are not admin to hide the 'started' column
    return Column.values().length - 1 + adminHiddenColumns;
  }

  @Override
  public int getRowCount() {
    return listingModel.getRowCount();
  }

  @Override
  public Object getValueAt(final int rowIndex, final int columnIndex) {
    final Column column = Column.values()[columnIndex];
    final var lobbyGame = listingModel.getGameListingForRow(rowIndex).getLobbyGame();
    return switch (column) {
      case Host -> lobbyGame.getHostName();
      case Round -> {
        final int round = lobbyGame.getGameRound();
        yield round == 0 ? "-" : String.valueOf(round);
      }
      case Name -> lobbyGame.getMapName();
      case Players -> lobbyGame.getPlayerCount();
      case P -> (lobbyGame.getPassworded() ? "*" : "");
      case Status ->
          // We derive status client side so a headless game doesn't report a new status as
          // players leave or join; a connected-player count of 0 is normal for headless games.
          // Only override to "Available" before the game has started (round 0) so a bot game
          // already in progress keeps its real status instead of looking joinable-and-empty.
          toDisplayStatus(
              (lobbyGame.getPlayerCount() == 0 && lobbyGame.getGameRound() == 0)
                  ? "Available"
                  : lobbyGame.getStatus());
      case Comments -> lobbyGame.getComments();
      case Started -> new StartTime(lobbyGame.getEpochMilliTimeStarted());
      case UUID -> listingModel.getGameIdForRow(rowIndex);
      default -> throw new IllegalStateException("Unknown column: " + column);
    };
  }

  /** The lobby and the games exchange the English status, so it is translated only here. */
  private static String toDisplayStatus(final String status) {
    return switch (status) {
      case "Available" -> I18n.text("lobby.LobbyGameTableModel.status.available");
      case "Launching" -> I18n.text("lobby.LobbyGameTableModel.status.launching");
      case "In Progress" -> I18n.text("lobby.LobbyGameTableModel.status.inProgress");
      case "Waiting For Players" -> I18n.text("lobby.LobbyGameTableModel.status.waitingForPlayers");
      default -> status;
    };
  }

  @VisibleForTesting
  static String formatBotStartTime(final long milliEpoch) {
    final var instant = Instant.ofEpochMilli(milliEpoch);
    return new DateTimeFormatterBuilder()
        .appendLocalized(null, FormatStyle.SHORT)
        .toFormatter()
        .format(LocalDateTime.ofInstant(instant, ZoneOffset.systemDefault()));
  }

  /** Started-column value that renders as a localized time but sorts chronologically. */
  record StartTime(long epochMilli) implements Comparable<StartTime> {
    @Override
    public int compareTo(final StartTime other) {
      return Long.compare(epochMilli, other.epochMilli);
    }

    @Override
    public String toString() {
      return formatBotStartTime(epochMilli);
    }
  }
}
