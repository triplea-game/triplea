package games.strategy.engine.lobby.moderator.toolbox.tabs.access.log;

import games.strategy.engine.framework.I18n;
import games.strategy.engine.lobby.client.ui.action.RecordInfractionAction;
import games.strategy.engine.lobby.moderator.toolbox.tabs.Pager;
import java.util.List;
import java.util.function.BiConsumer;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import lombok.extern.slf4j.Slf4j;
import org.triplea.http.client.lobby.moderator.toolbox.log.AccessLogSearchRequest;
import org.triplea.java.concurrency.AsyncRunner;
import org.triplea.swing.JTableBuilder;
import org.triplea.swing.SwingComponents;

@Slf4j
class AccessLogTabActions {
  private static final int PAGE_SIZE = 50;

  private final JFrame parentFrame;

  private final AccessLogTabModel accessLogTabModel;
  private Pager pager;

  AccessLogTabActions(final JFrame parentFrame, final AccessLogTabModel accessLogTabModel) {
    this.parentFrame = parentFrame;
    this.accessLogTabModel = accessLogTabModel;

    pager =
        Pager.builder().dataFetcher(accessLogTabModel::fetchTableData).pageSize(PAGE_SIZE).build();
  }

  void reload(final JTable table, final JButton loadMoreButton) {
    final List<List<String>> tableData = pager.getTableData();
    disableButtonIfEndOfData(tableData, loadMoreButton);
    JTableBuilder.setData(table, tableData);
  }

  void loadMore(final JTable table, final JButton loadMoreButton) {
    final List<List<String>> moreData = pager.loadMoreData();
    disableButtonIfEndOfData(moreData, loadMoreButton);
    JTableBuilder.addRows(table, moreData);
  }

  void search(
      final AccessLogSearchRequest accessLogSearchRequest,
      final JTable table,
      final JButton loadMoreButton) {
    AsyncRunner.runAsync(() -> runSearch(accessLogSearchRequest, table, loadMoreButton))
        .exceptionally(
            e -> log.error("Error running search with request: " + accessLogSearchRequest, e));
  }

  private void runSearch(
      final AccessLogSearchRequest accessLogSearchRequest,
      final JTable table,
      final JButton loadMoreButton) {
    pager =
        Pager.builder()
            .pageSize(PAGE_SIZE)
            .dataFetcher(
                pagingParams ->
                    accessLogTabModel.fetchSearchData(accessLogSearchRequest, pagingParams))
            .build();

    final List<List<String>> tableData = pager.getTableData();
    SwingUtilities.invokeLater(
        () -> {
          disableButtonIfEndOfData(tableData, loadMoreButton);
          JTableBuilder.setData(table, tableData);
        });
  }

  private void disableButtonIfEndOfData(
      final List<List<String>> tableData, final JButton loadMoreButton) {
    loadMoreButton.setEnabled(tableData.size() >= PAGE_SIZE);
  }

  BiConsumer<Integer, DefaultTableModel> banUserName() {
    return (rowNumber, tableModel) -> {
      final String username = String.valueOf(tableModel.getValueAt(rowNumber, 1));

      SwingComponents.promptUser(
          I18n.text("lobby.AccessLogTabActions.banUsername.title"),
          I18n.text("lobby.AccessLogTabActions.banUsername.message", username),
          () -> accessLogTabModel.banUserName(username));
    };
  }

  BiConsumer<Integer, DefaultTableModel> recordInfraction() {
    return (rowNumber, tableModel) -> {
      final String username = String.valueOf(tableModel.getValueAt(rowNumber, 1));
      final String ip = String.valueOf(tableModel.getValueAt(rowNumber, 2));
      final String systemId = String.valueOf(tableModel.getValueAt(rowNumber, 3));

      RecordInfractionAction.builder()
          .parent(parentFrame)
          .playerName(username)
          .playerLookup(() -> accessLogTabModel.fetchInfractions(systemId))
          .playerIdentifier(request -> request.username(username).ip(ip).systemId(systemId))
          .requestSender(accessLogTabModel::recordInfraction)
          .build()
          .showDialog();
    };
  }
}
