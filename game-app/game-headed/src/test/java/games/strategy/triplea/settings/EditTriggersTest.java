package games.strategy.triplea.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JComboBox;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

final class EditTriggersTest {
  @Test
  void arrowKeysInAnOpenPopupCountOnceItCloses() throws Exception {
    final AtomicInteger edits = new AtomicInteger();
    final ComboBoxWithPopup comboBox = new ComboBoxWithPopup("a", "b", "c");
    SwingUtilities.invokeAndWait(
        () -> {
          EditTriggers.onChoice(comboBox, edits::incrementAndGet);
          comboBox.popupOpen = true;
          comboBox.setSelectedItem("b");
          comboBox.setSelectedItem("c");
          assertThat(edits).hasValue(0);

          comboBox.popupOpen = false;
          comboBox.firePopupMenuWillBecomeInvisible();
        });
    // the edit follows on a later event
    SwingUtilities.invokeAndWait(() -> assertThat(edits).hasValue(1));
  }

  @Test
  void arrowKeysWithoutAPopupCountAtOnce() throws Exception {
    final AtomicInteger edits = new AtomicInteger();
    SwingUtilities.invokeAndWait(
        () -> {
          final ComboBoxWithPopup comboBox = new ComboBoxWithPopup("a", "b");
          EditTriggers.onChoice(comboBox, edits::incrementAndGet);

          comboBox.setSelectedItem("b");

          assertThat(edits).hasValue(1);
        });
  }

  /** A real popup only opens in a visible window. */
  private static final class ComboBoxWithPopup extends JComboBox<String> {
    private static final long serialVersionUID = 1L;
    private boolean popupOpen;

    ComboBoxWithPopup(final String... items) {
      super(items);
    }

    @Override
    public boolean isPopupVisible() {
      return popupOpen;
    }
  }
}
