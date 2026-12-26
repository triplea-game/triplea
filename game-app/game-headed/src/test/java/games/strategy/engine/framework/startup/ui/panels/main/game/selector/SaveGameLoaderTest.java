package games.strategy.engine.framework.startup.ui.panels.main.game.selector;

import static games.strategy.triplea.xml.TestMapInstaller.installMap;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.withSettings;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.OtherMapVersion;
import games.strategy.engine.framework.SavedMapException;
import games.strategy.engine.framework.map.download.DownloadMapsWindow;
import games.strategy.engine.framework.map.listing.MapListingFetcher;
import games.strategy.engine.framework.ui.MainFrame;
import games.strategy.engine.framework.ui.background.BackgroundTaskRunner;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.awt.EventQueue;
import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.JOptionPane;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockMakers;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.triplea.http.client.lobby.maps.listing.MapDownloadItem;
import org.triplea.io.FileUtils;
import org.triplea.swing.SwingComponents;

/** The windows are mocked, because what counts is whether the save is loaded after them. */
class SaveGameLoaderTest extends AbstractClientSettingTestCase {
  @TempDir private Path mapsFolder;
  @TempDir private Path savesFolder;
  private Path save;
  private final GameSelectorModel model = new GameSelectorModel();
  private SaveGameLoader loader;

  private final List<MockedStatic<?>> mockedClasses = new ArrayList<>();
  private final MockedStatic<MainFrame> mainFrame = mockClass(MainFrame.class);
  private final MockedStatic<JOptionPane> question = mockClass(JOptionPane.class);
  private final MockedStatic<DownloadMapsWindow> downloadWindow =
      mockClass(DownloadMapsWindow.class);
  private final MockedStatic<SwingComponents> messages = mockClass(SwingComponents.class);

  /** Is set once the player has asked for the map, and stands for the end of the download. */
  private Runnable whenInstalled;

  private <T> MockedStatic<T> mockClass(final Class<T> type) {
    final MockedStatic<T> mocked = mockStatic(type, withSettings().mockMaker(MockMakers.INLINE));
    mockedClasses.add(mocked);
    return mocked;
  }

  /** Its static fields can only be made on the event thread. */
  @BeforeAll
  static void initializeDownloadWindow() throws Exception {
    EventQueue.invokeAndWait(
        () -> {
          try {
            MethodHandles.lookup().ensureInitialized(DownloadMapsWindow.class);
          } catch (final IllegalAccessException e) {
            throw new IllegalStateException(e);
          }
        });
  }

  @AfterEach
  void endMocks() {
    mockedClasses.forEach(MockedStatic::close);
  }

  @BeforeEach
  void saveGame() throws IOException {
    ClientSetting.mapFolderOverride.setValue(mapsFolder);
    model.setReadyForSaveLoad();
    final Path gameXml = installMap(mapsFolder, "Revised", "revised_test.xml");
    final GameData game = GameParser.parse(gameXml, false).orElseThrow();
    save = savesFolder.resolve("game.tsvg");
    GameDataManager.saveGameText(Files.newOutputStream(save), game);

    loader =
        mock(
            SaveGameLoader.class,
            withSettings()
                .mockMaker(MockMakers.INLINE)
                .spiedInstance(new SaveGameLoader(model, save, () -> {}))
                .defaultAnswer(Mockito.CALLS_REAL_METHODS));
    doNothing().when(loader).load(any(OtherMapVersion.class));

    final MapDownloadItem download =
        MapDownloadItem.builder()
            .downloadUrl("")
            .previewImageUrl("")
            .mapName("Revised")
            .description("")
            .lastCommitDateEpochMilli(1L)
            .downloadSizeInBytes(1L)
            .build();
    mockClass(MapListingFetcher.class)
        .when(MapListingFetcher::getMapDownloadList)
        .thenReturn(List.of(download));
    mockClass(BackgroundTaskRunner.class)
        .when(() -> BackgroundTaskRunner.runInBackgroundAndReturn(anyString(), any(Supplier.class)))
        .then(invocation -> invocation.<Supplier<?>>getArgument(1).get());
    downloadWindow
        .when(() -> DownloadMapsWindow.downloadAndRun(eq("Revised"), any()))
        .then(invocation -> whenInstalled = invocation.getArgument(1));
  }

  /** Opens the save where its map is missing, and answers the question about that. */
  private void openAndAnswer(final int option) throws IOException {
    FileUtils.deleteDirectory(mapsFolder.resolve("Revised"));
    question
        .when(
            () ->
                JOptionPane.showOptionDialog(
                    any(), any(), any(), anyInt(), anyInt(), any(), any(), any()))
        .thenReturn(option);
    loader.askAboutMap(
        catchThrowableOfType(
            SavedMapException.class, () -> model.loadSave(save, OtherMapVersion.REFUSED)));
  }

  private static final int DOWNLOAD = 0;

  @Test
  void anotherVersionIsNotAcceptedUnaskedAfterTheDownload() throws Exception {
    mainFrame.when(MainFrame::isFreeForSave).thenReturn(true);
    openAndAnswer(DOWNLOAD);

    whenInstalled.run();

    verify(loader).load(OtherMapVersion.REFUSED);
  }

  @Test
  void saveLeavesTheGameAloneThatThePlayerStartedDuringTheDownload() throws Exception {
    mainFrame.when(MainFrame::isFreeForSave).thenReturn(false);
    openAndAnswer(DOWNLOAD);

    whenInstalled.run();

    verify(loader, never()).load(any(OtherMapVersion.class));
    messages.verify(
        () ->
            SwingComponents.showDialog(
                any(), any(), contains("map for the save game &#39;game.tsvg&#39; is installed")));
  }

  @Test
  void saveIsNotOpenedForPlayerWhoJoinedNetworkGameDuringTheDownload() throws Exception {
    mainFrame.when(MainFrame::isFreeForSave).thenReturn(true);
    openAndAnswer(DOWNLOAD);
    model.setCanSelect(false);

    whenInstalled.run();

    verify(loader, never()).load(any(OtherMapVersion.class));
    messages.verify(() -> SwingComponents.showDialog(any(), any(), contains("is installed now")));
  }

  @Test
  void closingTheQuestionIsNoAnswer() throws Exception {
    openAndAnswer(JOptionPane.CLOSED_OPTION);

    downloadWindow.verify(() -> DownloadMapsWindow.downloadAndRun(any(), any()), never());
    verify(loader, never()).load(any(OtherMapVersion.class));
  }
}
