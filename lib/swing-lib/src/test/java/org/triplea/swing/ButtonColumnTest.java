package org.triplea.swing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JTable;
import org.junit.jupiter.api.Test;

class ButtonColumnTest {
  private final List<Integer> clickedRows = new ArrayList<>();
  private final JTable table =
      JTableBuilder.builder()
          .columnNames("Name", "")
          .tableData(List.of(List.of("first", "Remove"), List.of("second", "Remove")))
          .build();

  @Test
  void clickingAButtonCallsTheListenerWithItsRow() {
    ButtonColumn.attachButtonColumn(table, 1, (row, model) -> clickedRows.add(row));

    assertThat(table.editCellAt(1, 1)).isTrue();
    ((JButton) table.getEditorComponent()).doClick();

    assertThat(clickedRows).containsExactly(1);
  }

  @Test
  void otherColumnsStayReadOnly() {
    ButtonColumn.attachButtonColumn(table, 1, (row, model) -> clickedRows.add(row));

    assertThat(table.editCellAt(1, 0)).isFalse();
  }
}
