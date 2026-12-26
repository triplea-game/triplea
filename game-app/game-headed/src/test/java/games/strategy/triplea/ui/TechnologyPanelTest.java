package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.triplea.xml.TestMapGameData;
import java.util.stream.IntStream;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JViewport;
import javax.swing.table.DefaultTableCellRenderer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TechnologyPanelTest {
  @Test
  @DisplayName("Keep technology names readable when there are many player columns")
  void keepTechnologyNamesReadableWhenThereAreManyPlayerColumns() {
    final JTable table = layOutTechTable(TestMapGameData.TWW, 300);

    assertThat(table.getValueAt(0, 0)).isEqualTo("Tokens");
    final int longestNameWidth =
        IntStream.range(0, table.getRowCount())
            .map(row -> getTextWidth(table, table.getValueAt(row, 0)))
            .max()
            .orElseThrow();
    assertThat(table.getCellRect(0, 0, false).width)
        .as("the longest name fits, without spare room that pushes the players out of view")
        .isEqualTo(longestNameWidth);
    assertThat(table.getWidth())
        .as("the player columns use horizontal scrolling instead of compressing technology names")
        .isGreaterThan(table.getParent().getWidth());
  }

  @Test
  @DisplayName("Leave room in the player columns for token counts to reach two digits")
  void playerColumnsFitTwoDigitTokenCounts() {
    final JTable table = layOutTechTable(TestMapGameData.TWW, 300);

    assertThat(table.getValueAt(0, 1)).isEqualTo("0");
    assertThat(table.getCellRect(0, 1, false).width)
        .isGreaterThanOrEqualTo(getTextWidth(table, "99"));
  }

  private static JTable layOutTechTable(final TestMapGameData map, final int panelWidth) {
    final TechnologyPanel panel = new TechnologyPanel(map.getGameData(), null);
    final JScrollPane scrollPane = (JScrollPane) panel.getComponent(0);
    final JViewport viewport = scrollPane.getViewport();
    final JTable table = (JTable) viewport.getView();
    panel.setSize(panelWidth, 376);
    panel.doLayout();
    scrollPane.doLayout();
    viewport.doLayout();
    table.doLayout();
    return table;
  }

  private static int getTextWidth(final JTable table, final Object text) {
    return new DefaultTableCellRenderer()
        .getTableCellRendererComponent(table, text, false, false, 0, 0)
        .getPreferredSize()
        .width;
  }
}
