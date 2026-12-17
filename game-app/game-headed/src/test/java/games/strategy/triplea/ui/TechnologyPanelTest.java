package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.triplea.xml.TestMapGameData;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TechnologyPanelTest {
  @Test
  @DisplayName("Keep technology names readable when there are many player columns")
  void keepTechnologyNamesReadableWhenThereAreManyPlayerColumns() {
    final GameData gameData = TestMapGameData.TWW.getGameData();
    final TechnologyPanel panel = new TechnologyPanel(gameData, null);
    final JScrollPane scrollPane = (JScrollPane) panel.getComponent(0);
    final JTable table = (JTable) scrollPane.getViewport().getView();

    panel.setSize(545, 376);
    panel.doLayout();
    scrollPane.doLayout();
    scrollPane.getViewport().doLayout();
    table.doLayout();

    assertThat(table.getValueAt(0, 0)).isEqualTo("Tokens");
    assertThat(table.getColumnModel().getColumn(0).getWidth())
        .as("the technology name column keeps its preferred width")
        .isEqualTo(500);
    assertThat(table.getWidth())
        .as("the player columns use horizontal scrolling instead of compressing technology names")
        .isGreaterThan(scrollPane.getViewport().getWidth());
  }
}
