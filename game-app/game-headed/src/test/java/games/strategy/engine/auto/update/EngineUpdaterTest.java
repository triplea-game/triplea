package games.strategy.engine.auto.update;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.withSettings;

import com.install4j.api.Util;
import com.install4j.api.launcher.ApplicationLauncher;
import com.install4j.api.update.UpdateChecker;
import com.sun.net.httpserver.HttpServer;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.function.BooleanSupplier;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockMakers;
import org.mockito.MockedStatic;

/**
 * Lets install4j itself decide, from the files that it finds next to an installed 16071: only the
 * start of its processes is replaced. Unless a test says otherwise, 16072 is downloaded and still
 * on the server, but 16073 is out.
 */
final class EngineUpdaterTest extends AbstractClientSettingTestCase {
  /** install4j looks up its folders once, so all tests share them. */
  @TempDir private static Path folder;

  private HttpServer server;
  private int answer = 200;
  private final MockedStatic<UpdateChecker> install4j =
      mockStatic(
          UpdateChecker.class,
          withSettings()
              .mockMaker(MockMakers.INLINE)
              .defaultAnswer(
                  call ->
                      call.getMethod().getName().equals("executeScheduledUpdate")
                          ? null
                          : call.callRealMethod()));
  private final MockedStatic<ApplicationLauncher> updater = mockAll(ApplicationLauncher.class);
  private final MockedStatic<Util> folders = mockAll(Util.class);
  private final MockedStatic<OtherTripleAProcesses> processes =
      mockAll(OtherTripleAProcesses.class);

  private static <T> MockedStatic<T> mockAll(final Class<T> type) {
    return mockStatic(type, withSettings().mockMaker(MockMakers.INLINE));
  }

  @BeforeAll
  static void installVersion16071() throws IOException {
    System.setProperty("install4j.runtimeDir", folder.toString());
    System.setProperty("install4j.updateStorageDir", folder.toString());
    Files.writeString(
        folder.resolve("i4jparams.conf"),
"""
<config>
  <general applicationVersion="2026-12.16.16071" mediaSetId="36" applicationId="1" />
</config>""");
  }

  @AfterAll
  static void clearFolders() {
    System.clearProperty("install4j.runtimeDir");
    System.clearProperty("install4j.updateStorageDir");
  }

  @BeforeEach
  void downloadUpdate() throws Exception {
    folders.when(() -> Util.isDirectoryWritable(any())).thenReturn(true);
    Files.writeString(folder.resolve("installer"), "");
    writeSchedule("2026-12.16.16072", "907", 0, Instant.EPOCH);
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext("/release", exchange -> exchange.sendResponseHeaders(answer, -1));
    server.start();
    serverOffers("2026-12.16.16073");
    ClientSetting.downloadedUpdate.setValue(serverUrl() + "/release/16072");
  }

  @AfterEach
  void cleanUp() {
    server.stop(0);
    install4j.close();
    updater.close();
    folders.close();
    processes.close();
  }

  @Test
  void installsADownloadThoughANewerVersionIsOut() {
    assertThatUpdateIsInstalled(true);
  }

  @Test
  void followsARedirectToTheDownload() {
    server.createContext(
        "/moved",
        exchange -> {
          exchange.getResponseHeaders().add("Location", "/release/16072");
          exchange.sendResponseHeaders(302, -1);
        });
    ClientSetting.downloadedUpdate.setValue(serverUrl() + "/moved");

    assertThatUpdateIsInstalled(true);
  }

  @Test
  void neverInstallsARecalledVersion() {
    answer = 404;

    assertThatUpdateIsInstalled(false);

    answer = 200;
    assertThatUpdateIsInstalled(false);
  }

  @ParameterizedTest
  @ValueSource(ints = {403, 429, 500, 503})
  void installsAtALaterStartIfTheServerHasATemporaryProblem(final int status) {
    answer = status;

    assertThatUpdateIsInstalled(false);

    answer = 200;
    assertThatUpdateIsInstalled(true);
  }

  @Test
  void doesNotInstallWithoutAConnection() {
    server.stop(0);

    assertThatUpdateIsInstalled(false);
  }

  @Test
  void doesNotReplaceANewerVersionThatThePlayerInstalled() throws Exception {
    writeSchedule("2026-12.16.16070", "907", 0, Instant.EPOCH);

    assertThatUpdateIsInstalled(false);
  }

  /** The limit for the number of tries is one that 'build.install4j' sets. */
  @ParameterizedTest
  @ValueSource(strings = {"907", "911"})
  void anUpdateThatAlwaysFailsIsTriedOnceADayAndNotDownloadedAgain(final String scheduleAction)
      throws Exception {
    serverOffers("2026-12.16.16072");
    writeSchedule(
        "2026-12.16.16072", scheduleAction, 100, Instant.now().minus(Duration.ofHours(23)));

    assertThatUpdateIsInstalled(false);
    assertThatUpdateIsDownloaded(false);

    writeSchedule(
        "2026-12.16.16072", scheduleAction, 100, Instant.now().minus(Duration.ofHours(25)));

    assertThatUpdateIsInstalled(true);
  }

  @Test
  void downloadsANewerVersionAndRemembersItsAddress() {
    updater
        .when(
            () -> ApplicationLauncher.launchApplicationInProcess(any(), any(), any(), any(), any()))
        .then(
            call -> System.setProperty(EngineUpdater.ADDRESS_PROPERTY, "https://example.com/new"));

    assertThatUpdateIsDownloaded(true);

    assertThat(ClientSetting.downloadedUpdate.getValue()).contains("https://example.com/new");
    assertThat(Path.of("build.install4j"))
        .as("the 'Updater' sets the property")
        .content()
        .contains("System.setProperty(\"" + EngineUpdater.ADDRESS_PROPERTY + "\"");
  }

  /** Without its address, the update would never be installed. */
  @Test
  void remembersTheAddressOfADownloadAfterWhichTripleaEndedAtOnce() throws Exception {
    serverOffers("2026-12.16.16072");
    ClientSetting.downloadedUpdate.resetValue();

    assertThatUpdateIsDownloaded(false);

    assertThat(ClientSetting.downloadedUpdate.getValue())
        .contains(serverUrl() + "/release/installer");
  }

  /** The rule that install4j has on macOS. */
  @ParameterizedTest
  @CsvSource({"true, false, true", "false, true, true", "false, false, false"})
  void onlyAdministratorsUpdateAMacAppOutsideTheHomeFolderWithoutAPassword(
      final boolean isInHomeFolder, final boolean isAdmin, final boolean expected) {
    final String home = isInHomeFolder ? System.getProperty("user.home") : "/Volumes/Games";
    folders.when(Util::isAdminGroup).thenReturn(isAdmin);
    final String java = System.getProperty("java.home");
    System.setProperty("java.home", home + "/TripleA.app/Contents/Resources/jre");
    try {
      assertThat(EngineUpdater.canInstallQuietly()).isEqualTo(expected);
    } finally {
      System.setProperty("java.home", java);
    }
  }

  @Test
  void doesNotInstallRightAfterAFailure() {
    ClientSetting.versionBeforeUpdate.setValue("0.0+00000");

    assertThatUpdateIsInstalled(false);

    assertThat(EngineVersionCheck.hasLastUpdateFailed())
        .as("the player still has to be told")
        .isTrue();
  }

  @Test
  void thePlayerIsToldIfTheInstallerDoesNotStart() {
    assertThatUpdateIsInstalled(true);

    assertThat(EngineVersionCheck.hasLastUpdateFailed()).isTrue();
  }

  @Test
  void doesNotInstallWhileAnotherTripleARuns() {
    processes.when(OtherTripleAProcesses::isAnyRunning).thenReturn(true);

    assertThatUpdateIsInstalled(false);
  }

  @Test
  void doesNotInstallWhereThatNeedsAPassword() {
    folders.when(() -> Util.isDirectoryWritable(any())).thenReturn(false);

    assertThatUpdateIsInstalled(false);
  }

  @Test
  void doesNotInstallWhenOpenedWithASave() {
    assertThatUpdateIsInstalled(false, () -> true);
  }

  /** On macOS, the save comes as an event, possibly while the server is asked. */
  @Test
  void doesNotInstallWhenASaveArrivesInTheMeantime() {
    final boolean[] isAsked = {false};

    assertThatUpdateIsInstalled(
        false,
        () -> {
          final boolean isLaterCall = isAsked[0];
          isAsked[0] = true;
          return isLaterCall;
        });
  }

  @Test
  void tripleaOpensWhateverIsWrongWithAnUpdate() {
    folders.when(() -> Util.isDirectoryWritable(any())).thenThrow(new IllegalStateException());

    assertThatUpdateIsInstalled(false);
  }

  private void assertThatUpdateIsInstalled(final boolean expected) {
    assertThatUpdateIsInstalled(expected, () -> false);
  }

  private void assertThatUpdateIsInstalled(
      final boolean expected, final BooleanSupplier isOpeningFile) {
    EngineUpdater.installScheduledUpdate(isOpeningFile);

    install4j.verify(
        () -> UpdateChecker.executeScheduledUpdate(any(), anyBoolean(), any(), any()),
        times(expected ? 1 : 0));
  }

  private void assertThatUpdateIsDownloaded(final boolean expected) {
    EngineUpdater.downloadNewest(updatesUrl());

    updater.verify(
        () -> ApplicationLauncher.launchApplicationInProcess(any(), any(), any(), any(), any()),
        times(expected ? 1 : 0));
  }

  private String serverUrl() {
    return "http://localhost:" + server.getAddress().getPort();
  }

  private static String updatesUrl() {
    return folder.resolve("updates.xml").toUri().toString();
  }

  private void serverOffers(final String version) throws IOException {
    Files.writeString(
        folder.resolve("updates.xml"),
        String.format(
"""
<updateDescriptor baseUrl="%s/release/">
  <entry targetMediaFileId="36" newVersion="%s" fileName="installer" fileSize="1" />
</updateDescriptor>""",
            serverUrl(), version));
  }

  /** What install4j's action 'Schedule update installation' and later tries write. */
  private static void writeSchedule(
      final String version, final String scheduleAction, final int tryCount, final Instant lastTry)
      throws Exception {
    final var properties = "//action[@id='" + scheduleAction + "']//property[@name='%s']/@value";
    final var buildConfig =
        DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(Path.of("build.install4j").toFile());
    final var xpath = XPathFactory.newInstance().newXPath();
    Files.writeString(
        folder.resolve("config.xml"),
        String.format(
"""
<updateConfig version="%s" file="%s" retryInhibition="1440" checkNewerVersion="%s"
    maxTries="%s" maxCancelCount="%s" tryCount="%s" cancelCount="%s" installTimestamp="%s" />""",
            version,
            folder.resolve("installer"),
            xpath.evaluate(String.format(properties, "checkNewerVersion"), buildConfig),
            xpath.evaluate(String.format(properties, "maxTries"), buildConfig),
            xpath.evaluate(String.format(properties, "maxCancelCount"), buildConfig),
            tryCount,
            tryCount,
            lastTry.toEpochMilli()));
  }
}
