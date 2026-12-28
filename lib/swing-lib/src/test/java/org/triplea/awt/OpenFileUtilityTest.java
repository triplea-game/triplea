package org.triplea.awt;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.withSettings;

import java.awt.Desktop;
import javax.swing.JOptionPane;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;
import org.mockito.MockedStatic;
import org.triplea.swing.SwingAction;

final class OpenFileUtilityTest {
  /** A caller may exit the program right after, so a dialog that is only queued is never seen. */
  @Test
  void onTheSwingThreadTheUrlIsShownBeforeOpenUrlReturns() throws Exception {
    SwingAction.invokeAndWait(
        () -> {
          try (MockedStatic<Desktop> desktop =
                  mockStatic(Desktop.class, withSettings().mockMaker(MockMakers.INLINE));
              MockedStatic<JOptionPane> optionPane =
                  mockStatic(JOptionPane.class, withSettings().mockMaker(MockMakers.INLINE))) {
            desktop.when(Desktop::isDesktopSupported).thenReturn(false);

            OpenFileUtility.openUrl(null, "http://example.com");

            optionPane.verify(
                () ->
                    JOptionPane.showMessageDialog(
                        eq(null),
                        any(),
                        eq("Could not open web browser"),
                        eq(JOptionPane.INFORMATION_MESSAGE)));
          }
        });
  }
}
