package games.strategy.engine.auto.update;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.withSettings;

import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.Component;
import java.util.Optional;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockMakers;
import org.mockito.MockedStatic;
import org.triplea.awt.OpenFileUtility;
import org.triplea.http.client.latest.version.LatestVersionClient;
import org.triplea.http.client.latest.version.LatestVersionResponse;
import org.triplea.swing.SwingComponents;

final class EngineVersionCheckTest extends AbstractClientSettingTestCase {
  private static final String DOWNLOAD_PAGE_URL = "https://example.com/download";

  private final Component parent = new JPanel();
  private final MockedStatic<LatestVersionClient> server = mockAll(LatestVersionClient.class);
  private final MockedStatic<SwingComponents> messages = mockAll(SwingComponents.class);
  private final MockedStatic<JOptionPane> questions = mockAll(JOptionPane.class);
  private final MockedStatic<OpenFileUtility> browser = mockAll(OpenFileUtility.class);

  private static <T> MockedStatic<T> mockAll(final Class<T> type) {
    return mockStatic(type, withSettings().mockMaker(MockMakers.INLINE));
  }

  @AfterEach
  void cleanUp() {
    server.close();
    messages.close();
    questions.close();
    browser.close();
  }

  @ParameterizedTest
  @CsvSource({
    "false, false, false",
    "false, true,  true",
    "true,  false, true",
    "true,  true,  true",
  })
  void asksForEveryBuildIfThePlayerAsksOrChoseThatForTheStart(
      final boolean askedByPlayer, final boolean everyBuildSetting, final boolean everyBuild) {
    ClientSetting.updateToEveryBuild.setValue(everyBuildSetting);

    EngineVersionCheck.check(parent, askedByPlayer);

    server.verify(
        () -> LatestVersionClient.fetchLatestBuild(any(), any()), times(everyBuild ? 1 : 0));
    server.verify(
        () -> LatestVersionClient.fetchLatestVersion(any(), any()), times(everyBuild ? 0 : 1));
  }

  @ParameterizedTest
  @CsvSource({"true, 1", "false, 0"})
  void onlyAPlayerWhoAsksIsToldThatThereIsNoUpdate(final boolean askedByPlayer, final int told) {
    serverAnswers("NO_UPDATE");

    EngineVersionCheck.check(parent, askedByPlayer);

    messages.verify(
        () -> SwingComponents.showDialog(any(), any(), contains("There is no newer version")),
        times(told));
  }

  @ParameterizedTest
  @CsvSource({"true, 1", "false, 0"})
  void onlyAPlayerWhoAsksIsToldThatTheServerDidNotAnswer(
      final boolean askedByPlayer, final int told) {
    EngineVersionCheck.check(parent, askedByPlayer);

    messages.verify(
        () -> SwingComponents.showError(any(), any(), contains("Could not reach")), times(told));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void theButtonOpensTheDownloadPage(final boolean askedByPlayer) {
    serverAnswers("UPDATE_RECOMMENDED");
    playerChooses(0);

    EngineVersionCheck.check(parent, askedByPlayer);

    browser.verify(() -> OpenFileUtility.openUrl(parent, DOWNLOAD_PAGE_URL));
  }

  @Test
  void closingTheDialogDoesNotOpenTheDownloadPage() {
    serverAnswers("UPDATE_RECOMMENDED");
    playerChooses(JOptionPane.CLOSED_OPTION);

    EngineVersionCheck.check(parent, true);

    browser.verifyNoInteractions();
  }

  private void serverAnswers(final String recommendedUpdateAction) {
    final var answer =
        Optional.of(
            LatestVersionResponse.builder()
                .recommendedUpdateAction(recommendedUpdateAction)
                .upgradeMessageHtml("<html>100% new version</html>")
                .downloadPageUrl(DOWNLOAD_PAGE_URL)
                .build());
    server.when(() -> LatestVersionClient.fetchLatestVersion(any(), any())).thenReturn(answer);
    server.when(() -> LatestVersionClient.fetchLatestBuild(any(), any())).thenReturn(answer);
  }

  private void playerChooses(final int option) {
    questions
        .when(
            () ->
                JOptionPane.showOptionDialog(
                    any(), any(), any(), anyInt(), anyInt(), any(), any(), any()))
        .thenReturn(option);
  }
}
