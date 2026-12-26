package games.strategy.engine.framework.map.download;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpServer;
import games.strategy.engine.framework.map.download.DownloadFile.DownloadState;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.triplea.http.client.lobby.maps.listing.MapDownloadItem;

class DownloadFileTest extends AbstractClientSettingTestCase {
  private final Logger logger = (Logger) LoggerFactory.getLogger(DownloadFile.class);
  private final ListAppender<ILoggingEvent> logEvents = new ListAppender<>();

  @BeforeEach
  void captureLogEvents() {
    logEvents.start();
    logger.setLevel(Level.WARN);
    logger.addAppender(logEvents);
  }

  @AfterEach
  void stopCapturingLogEvents() {
    logger.detachAppender(logEvents);
    logger.setLevel(null);
  }

  @Test
  void testBasicStartCancel() {
    final MapDownloadItem mapDownloadItem =
        MapDownloadItem.builder()
            .downloadUrl("url")
            .previewImageUrl("preview-url")
            .description("description")
            .mapName("mapName")
            .lastCommitDateEpochMilli(60L)
            .downloadSizeInBytes(100L)
            .build();
    final DownloadListener listener = mock(DownloadListener.class);
    final DownloadFile testObj = new DownloadFile(mapDownloadItem, listener);
    assertThat(testObj.getDownloadState()).isEqualTo(DownloadState.NOT_STARTED);

    final List<Runnable> startedDownloads = new ArrayList<>();
    testObj.startAsyncDownload(startedDownloads::add);
    assertThat(testObj.getDownloadState()).isEqualTo(DownloadState.DOWNLOADING);

    testObj.cancelDownload();
    assertThat(testObj.getDownloadState()).isEqualTo(DownloadState.CANCELLED);

    startedDownloads.forEach(Runnable::run);
    assertThat(testObj.getDownloadState()).isEqualTo(DownloadState.CANCELLED);
    verifyNoInteractions(listener);
  }

  @Test
  void unexpectedErrorIsReportedAsFailed() {
    final MapDownloadItem mapDownloadItem =
        MapDownloadItem.builder()
            .downloadUrl("not a valid url")
            .previewImageUrl("preview-url")
            .description("description")
            .mapName("mapName")
            .lastCommitDateEpochMilli(60L)
            .downloadSizeInBytes(100L)
            .build();
    final DownloadListener listener = mock(DownloadListener.class);
    final DownloadFile testObj = new DownloadFile(mapDownloadItem, listener);

    testObj.startAsyncDownload(Runnable::run);

    assertThat(testObj.getDownloadState()).isEqualTo(DownloadState.FAILED);
    verify(listener).downloadFailed(mapDownloadItem);
    assertThat(logEvents.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.ERROR);
  }

  @Test
  void mapThatCannotBeExtractedIsReportedAsFailed(@TempDir final Path mapsFolder)
      throws IOException {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    final HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext(
        "/map.zip",
        exchange -> {
          exchange.sendResponseHeaders(200, 0);
          exchange.getResponseBody().write("not a zip".getBytes(StandardCharsets.UTF_8));
          exchange.close();
        });
    server.start();
    final MapDownloadItem mapDownloadItem =
        MapDownloadItem.builder()
            .downloadUrl("http://localhost:" + server.getAddress().getPort() + "/map.zip")
            .previewImageUrl("preview-url")
            .description("description")
            .mapName("mapName")
            .lastCommitDateEpochMilli(60L)
            .downloadSizeInBytes(100L)
            .build();
    final DownloadListener listener = mock(DownloadListener.class);
    final DownloadFile testObj = new DownloadFile(mapDownloadItem, listener);

    testObj.startAsyncDownload(Runnable::run);
    server.stop(0);

    assertThat(testObj.getDownloadState()).isEqualTo(DownloadState.FAILED);
    verify(listener).downloadFailed(mapDownloadItem);
    verify(listener, never()).downloadComplete(mapDownloadItem);
    assertThat(logEvents.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.WARN);
  }

  @Test
  void flattenSingleSubfolder(@TempDir final Path installedMap) throws IOException {
    final Path subfolder = installedMap.resolve("map-master");
    Files.createDirectories(subfolder);
    Files.writeString(subfolder.resolve("map.yml"), "map: test");

    assertThat(DownloadFile.moveUpSubfolderFilesHasErrors(installedMap)).isFalse();

    assertThat(installedMap.resolve("map.yml")).exists();
    assertThat(subfolder).doesNotExist();
  }

  @Test
  void flattenDuplicateNestedFolder(@TempDir final Path installedMap) throws IOException {
    final Path nestedFolder = installedMap.resolve("map-master").resolve("map-master");
    Files.createDirectories(nestedFolder);
    Files.writeString(nestedFolder.resolve("map.yml"), "map: test");

    assertThat(DownloadFile.moveUpSubfolderFilesHasErrors(installedMap)).isFalse();

    assertThat(installedMap.resolve("map.yml")).exists();
    assertThat(installedMap.resolve("map-master")).doesNotExist();
  }

  @Test
  void flattenDuplicateNestedFolderWithSiblingFiles(@TempDir final Path installedMap)
      throws IOException {
    final Path outerFolder = installedMap.resolve("map-master");
    final Path nestedFolder = outerFolder.resolve("map-master");
    Files.createDirectories(nestedFolder);
    Files.writeString(nestedFolder.resolve("map.yml"), "map: test");
    // several siblings, because the listing order of the folder is up to the file system
    for (int i = 0; i < 20; i++) {
      Files.writeString(outerFolder.resolve("sibling" + i), "");
    }

    assertThat(DownloadFile.moveUpSubfolderFilesHasErrors(installedMap)).isFalse();

    assertThat(installedMap.resolve("map.yml")).exists();
    assertThat(installedMap.resolve("sibling0")).exists();
    assertThat(installedMap.resolve("map-master")).doesNotExist();
  }

  @Test
  void filesThatCannotBeMovedAreAWarning(@TempDir final Path installedMap) throws IOException {
    final Path outerFolder = installedMap.resolve("map-master");
    final Path nestedFolder = outerFolder.resolve("map-master");
    Files.createDirectories(nestedFolder);
    Files.writeString(nestedFolder.resolve("map.yml"), "map: test");
    Files.writeString(outerFolder.resolve("map.yml"), "already here");

    assertThat(DownloadFile.moveUpSubfolderFilesHasErrors(installedMap)).isTrue();

    assertThat(logEvents.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.WARN);
  }

  @Test
  void accessDeniedIsRetried() throws IOException {
    final AtomicInteger attempts = new AtomicInteger();

    DownloadFile.retryOnAccessDenied(
        () -> {
          if (attempts.incrementAndGet() == 1) {
            throw new AccessDeniedException("map");
          }
        });

    assertThat(attempts).hasValue(2);
  }

  @Test
  void permanentAccessDeniedIsReported() {
    assertThatThrownBy(
            () ->
                DownloadFile.retryOnAccessDenied(
                    () -> {
                      throw new AccessDeniedException("map");
                    }))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  void normalizeMapName() {
    assertThat(DownloadFile.normalizeMapName("valid-name")).isEqualTo("valid-name");
    assertThat(DownloadFile.normalizeMapName("also_valid")).isEqualTo("also_valid");
    assertThat(DownloadFile.normalizeMapName("a&b"))
        .as("Ampersand is a valid map name but scary in a file system, should be stripped")
        .isEqualTo("ab");
  }

  @ParameterizedTest
  @ValueSource(strings = {"*", ".", "\"", "/", "\\", "[", "]", ":", ";", "|", ","})
  void invalidCharactersAreStripped(final String invalidCharacter) {
    assertThat(DownloadFile.normalizeMapName(invalidCharacter)).isEqualTo("");
  }
}
