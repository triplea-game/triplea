package games.strategy.engine.framework;

import static games.strategy.triplea.delegate.GameDataTestUtil.battleDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.xml.TestMapInstaller.installMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 'SaveAfterHostLostTest' in smoke-testing plays on from such a save. */
class ClientGameSaveTest extends AbstractClientSettingTestCase {
  @TempDir private Path folder;
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final Messengers messengers = mock(Messengers.class);

  @BeforeEach
  void setUp() {
    when(messengers.getLocalNode()).thenReturn(mock(INode.class));
  }

  private void hostAnswers(final IServerRemote host) {
    when(messengers.invokeRemoteMessage(any(), isA(IServerRemote.GetSavedGameRequest.class), any()))
        .thenAnswer(invocation -> new IServerRemote.GetSavedGameResponse(host.getSavedGame()));
  }

  private void saveGame(final IServerRemote host, final Path file) throws IOException {
    hostAnswers(host);
    new ClientGame(gameData, Set.of(), Map.of(), messengers).saveGame(file);
  }

  private static byte[] fail() {
    throw new IllegalStateException("Exception on remote");
  }

  @Test
  void hostSavesTheGameWhileItIsThere() throws Exception {
    final Path file = folder.resolve("save.tsvg");
    when(messengers.isConnected()).thenReturn(true);

    saveGame(() -> new byte[] {1, 2, 3}, file);

    assertThat(file).hasBinaryContent(new byte[] {1, 2, 3});
  }

  @Test
  void saveFailsWhenTheHostIsThereButCannotSave() {
    final Path file = folder.resolve("save.tsvg");
    when(messengers.isConnected()).thenReturn(true);

    assertThatThrownBy(() -> saveGame(ClientGameSaveTest::fail, file))
        .hasMessage("Exception on remote");

    assertThat(file).doesNotExist();
  }

  @Test
  void saveFailsAndKeepsTheExistingFileWhenTheHostSendsNothing() throws Exception {
    final Path existingSave = Files.writeString(folder.resolve("existing.tsvg"), "earlier save");

    assertThatThrownBy(() -> saveGame(() -> new byte[0], existingSave))
        .isInstanceOf(IOException.class);

    assertThat(existingSave).hasContent("earlier save");
  }

  @Test
  void javaSaveOverARelayIsRefused() {
    final Path file = folder.resolve("save.tsvg");
    when(messengers.isConnected()).thenReturn(true);
    when(messengers.sendsJson()).thenReturn(true);

    assertThatThrownBy(() -> saveGame(gameData::toBytes, file))
        .isInstanceOf(IllegalStateException.class);

    assertThat(file).doesNotExist();
  }

  @Test
  void saveOfAGameOverARelayIsAJavaSave() throws Exception {
    ClientSetting.mapFolderOverride.setValue(folder);
    final GameData game =
        GameParser.parse(installMap(folder, "Revised", "revised_test.xml"), false).orElseThrow();
    final Path file = folder.resolve("save.tsvg");
    when(messengers.sendsJson()).thenReturn(true);
    final byte[] text = GameDataManager.copyAsTextOnly(game).get();

    saveGame(() -> text, file);

    try (InputStream save = new GZIPInputStream(Files.newInputStream(file))) {
      assertThat(GameDataManager.loadGameUncompressed(save)).as("a Java save").isPresent();
    }
  }

  @Test
  void savesOwnCopyOfAGameThatTheHostEndedThoughTheHostPlaysTheNextOne() throws Exception {
    final Path file = folder.resolve("save.tsvg");
    when(messengers.isConnected()).thenReturn(true);
    hostAnswers(() -> new byte[] {1, 2, 3});
    final ClientGame game = new ClientGame(gameData, Set.of(), Map.of(), messengers);

    game.gameModifiedChannel.shutDown();
    game.saveGame(file);

    assertThat(GameDataManager.loadGame(file)).isPresent();
  }

  @Test
  void saveWithoutTheHostForgetsWhatDelegatesDidBeforeTheGameWasSentHere() throws Exception {
    final Path file = folder.resolve("save.tsvg");
    when(messengers.isConnected()).thenReturn(false);
    battleDelegate(gameData)
        .getBattleTracker()
        .addNoBombardAllowedFromHere(territory("5 Sea Zone", gameData));

    saveGame(ClientGameSaveTest::fail, file);

    final GameData loaded = GameDataManager.loadGame(file).orElseThrow();
    assertThat(loaded.getDelegates()).hasSameSizeAs(gameData.getDelegates());
    assertThat(
            battleDelegate(loaded)
                .getBattleTracker()
                .noBombardAllowedFromHere(territory("5 Sea Zone", loaded)))
        .isFalse();
  }
}
