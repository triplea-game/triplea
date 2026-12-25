package games.strategy.engine.auto.update;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.withSettings;

import java.awt.Component;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;
import org.mockito.MockedStatic;
import org.mockito.verification.VerificationMode;
import org.triplea.awt.OpenFileUtility;
import org.triplea.http.client.latest.version.LatestVersionResponse;

final class OutOfDateDialogTest {
  private static final String DOWNLOAD_PAGE_URL = "https://example.com/download";
  private static final int DOWNLOAD_BUTTON = 0;

  @Test
  void clickingTheButtonOpensTheDownloadPage() {
    verifyDownloadPageOpened(DOWNLOAD_BUTTON, times(1));
  }

  @Test
  void closingTheDialogDoesNotOpenTheDownloadPage() {
    verifyDownloadPageOpened(JOptionPane.CLOSED_OPTION, never());
  }

  private static void verifyDownloadPageOpened(
      final int dialogResult, final VerificationMode expected) {
    final Component parent = new JPanel();
    try (MockedStatic<JOptionPane> optionPane =
            mockStatic(JOptionPane.class, withSettings().mockMaker(MockMakers.INLINE));
        MockedStatic<OpenFileUtility> openFileUtility =
            mockStatic(OpenFileUtility.class, withSettings().mockMaker(MockMakers.INLINE))) {
      optionPane
          .when(
              () ->
                  JOptionPane.showOptionDialog(
                      any(), any(), any(), anyInt(), anyInt(), any(), any(), any()))
          .thenReturn(dialogResult);

      OutOfDateDialog.showOutOfDateComponent(
          parent,
          LatestVersionResponse.builder()
              .recommendedUpdateAction("UPDATE_RECOMMENDED")
              .upgradeMessageHtml("<html>100% new version</html>")
              .downloadPageUrl(DOWNLOAD_PAGE_URL)
              .build());

      openFileUtility.verify(() -> OpenFileUtility.openUrl(parent, DOWNLOAD_PAGE_URL), expected);
    }
  }
}
