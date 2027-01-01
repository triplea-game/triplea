package games.strategy.engine.auto.update;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.withSettings;

import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.Component;
import java.nio.file.Path;
import java.util.Optional;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockMakers;
import org.mockito.MockedStatic;
import org.mockito.invocation.InvocationOnMock;
import org.triplea.awt.OpenFileUtility;
import org.triplea.http.client.latest.version.LatestVersionClient;
import org.triplea.http.client.latest.version.LatestVersionResponse;
import org.triplea.java.ThreadRunner;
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
    System.clearProperty("install4j.launcherId");
  }

  @Test
  void updaterIsOffByDefault() {
    System.setProperty("install4j.launcherId", "33");

    assertThat(EngineVersionCheck.hasUpdater()).isFalse();
  }

  @Test
  void anInstalledCopyHasTheUpdaterOnceThePlayerTurnsItOn() {
    System.setProperty("install4j.launcherId", "33");
    ClientSetting.useInstall4jUpdater.setValue(true);

    assertThat(EngineVersionCheck.hasUpdater()).isTrue();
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

  /** The test has no install4j launcher, just like a zip and a development build. */
  @ParameterizedTest
  @CsvSource({"true, true", "true, false", "false, true", "false, false"})
  void withoutInstall4jsLauncherTheButtonOpensTheDownloadPage(
      final boolean askedByPlayer, final boolean updaterSetting) {
    ClientSetting.useInstall4jUpdater.setValue(updaterSetting);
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

  @ParameterizedTest
  @CsvSource({"0, 1", "1, 0"})
  void looksForANeededUpdateOnlyIfThePlayerWantsTo(final int chosenButton, final int checks) {
    // Static mocks work only on the thread that made them, so the dialog and the check stay on it.
    try (var swing = mockAll(SwingUtilities.class);
        var threads = mockAll(ThreadRunner.class)) {
      swing.when(() -> SwingUtilities.invokeLater(any())).then(EngineVersionCheckTest::runNow);
      threads.when(() -> ThreadRunner.runInNewThread(any())).then(EngineVersionCheckTest::runNow);
      playerChooses(chosenButton);

      EngineVersionCheck.offerNeededUpdate(parent, "This game needs a newer version.");
    }

    server.verify(() -> LatestVersionClient.fetchLatestBuild(any(), any()), times(checks));
  }

  private static Object runNow(final InvocationOnMock call) {
    call.<Runnable>getArgument(0).run();
    return null;
  }

  @Test
  void aFailedUpdateIsReportedOnceAtTheStart() {
    ClientSetting.versionBeforeUpdate.setValue("0.0+00000");

    EngineVersionCheck.checkAtStartup(parent);
    EngineVersionCheck.checkAtStartup(parent);

    messages.verify(
        () -> SwingComponents.showWarning(any(), any(), contains("You still have 0.0+00000")),
        times(1));
  }

  @Test
  void anUpdateThatArrivedIsNotReported() {
    ClientSetting.versionBeforeUpdate.setValue("2026-12.16.16060");

    EngineVersionCheck.checkAtStartup(parent);

    messages.verify(() -> SwingComponents.showWarning(any(), any(), any()), never());
    assertThat(ClientSetting.versionBeforeUpdate.isSet()).isFalse();
  }

  @ParameterizedTest
  @CsvSource({
    "false, true,  1, 0",
    "false, false, 0, 1",
    "true,  true,  0, 1",
  })
  void onlyTheCheckAtTheStartDownloadsWithoutAsking(
      final boolean askedByPlayer,
      final boolean canInstallQuietly,
      final int downloads,
      final int questionsAsked) {
    System.setProperty("install4j.launcherId", "33");
    ClientSetting.useInstall4jUpdater.setValue(true);
    serverAnswers("UPDATE_RECOMMENDED");
    playerChooses(JOptionPane.CLOSED_OPTION);
    try (MockedStatic<EngineUpdater> updater = mockAll(EngineUpdater.class)) {
      updater
          .when(() -> EngineUpdater.findNewVersion(any()))
          .thenReturn(Optional.of("2026-12.16.16071"));
      updater.when(EngineUpdater::canInstallQuietly).thenReturn(canInstallQuietly);

      EngineVersionCheck.check(parent, askedByPlayer);

      updater.verify(() -> EngineUpdater.downloadForNextStart(any(), any()), times(downloads));
      updater.verify(() -> EngineUpdater.update(any(), any(), any()), never());
    }
    questions.verify(
        () ->
            JOptionPane.showOptionDialog(
                any(), any(), any(), anyInt(), anyInt(), any(), any(), any()),
        times(questionsAsked));
  }

  @ParameterizedTest
  @CsvSource({"true, 1", "false, 0"})
  void aScheduledUpdateIsOnlyInstalledWithTheUpdaterOn(
      final boolean updaterSetting, final int installs) {
    System.setProperty("install4j.launcherId", "33");
    ClientSetting.useInstall4jUpdater.setValue(updaterSetting);
    try (MockedStatic<EngineUpdater> updater = mockAll(EngineUpdater.class)) {
      EngineVersionCheck.installScheduledUpdate(() -> false);

      updater.verify(() -> EngineUpdater.installScheduledUpdate(any()), times(installs));
    }
  }

  @ParameterizedTest
  @CsvSource({"0.0+00000, true", "2026-12.16.16060, false"})
  void onlyTheOldVersionWaitsForTheInstaller(
      final String versionBeforeUpdate, final boolean isWaiting) {
    ClientSetting.versionBeforeUpdate.setValue(versionBeforeUpdate);
    try (MockedStatic<OtherTripleAProcesses> processes = mockAll(OtherTripleAProcesses.class)) {
      processes.when(OtherTripleAProcesses::isInstallerRunning).thenReturn(true);

      assertThat(EngineVersionCheck.isBeingReplaced()).isEqualTo(isWaiting);
    }
  }

  /**
   * The support server lists the installers under these IDs, and installed copies look for them.
   */
  @ParameterizedTest
  @CsvSource({
    EngineUpdater.UPDATER_ID + ", application, Updater",
    "87,  windows, Windows 64 bit",
    "557, macosArchive, macOS Single Bundle Archive",
    "36,  unixInstaller, Unix",
  })
  void idsInTheInstallerConfigStayTheSame(
      final String id, final String element, final String expectedName) throws Exception {
    final var config =
        DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(Path.of("build.install4j").toFile());

    assertThat(
            XPathFactory.newInstance()
                .newXPath()
                .evaluate("//" + element + "[@id='" + id + "']/@name", config))
        .isEqualTo(expectedName);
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
