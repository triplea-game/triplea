package games.strategy.triplea.ui.history;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

import games.strategy.engine.data.GameData;
import games.strategy.engine.history.HistoryNode;
import games.strategy.engine.history.HistoryWriter;
import games.strategy.triplea.ui.UiContext;
import games.strategy.triplea.xml.TestMapGameData;
import java.awt.Component;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.TreePath;
import org.junit.jupiter.api.Test;

final class HistoryPanelTest {
  private final GameData data = TestMapGameData.REVISED.getGameData();
  private final List<Boolean> pastShown = new ArrayList<>();
  private HistoryPanel panel;

  @Test
  void tellsWhenThePlayerLooksAtThePast() throws Exception {
    data.forceChangesOnlyInSwingEventThread();
    SwingUtilities.invokeAndWait(
        () -> {
          final HistoryWriter writer = data.getHistory().getHistoryWriter();
          writer.startNextStep("germansCombat", "battle", germans(data), "Combat");
          writer.startEvent("first");
          writer.startEvent("second");
          panel =
              new HistoryPanel(
                  data,
                  null,
                  mock(UiContext.class, RETURNS_DEEP_STUBS),
                  () -> {
                    if (panel != null) {
                      pastShown.add(panel.isPastShown());
                    }
                  });

          final HistoryNode second = data.getHistory().getLastNode();
          tree()
              .setSelectionPath(
                  new TreePath(((HistoryNode) second.getPreviousSibling()).getPath()));
          assertThat(pastShown).containsExactly(true);

          writer.startEvent("third");
          assertThat(pastShown).last().isEqualTo(false);
        });
  }

  private JTree tree() {
    for (final Component component : panel.getComponents()) {
      if (component instanceof JScrollPane scroll) {
        return (JTree) scroll.getViewport().getView();
      }
    }
    throw new AssertionError("no tree in " + Arrays.toString(panel.getComponents()));
  }
}
