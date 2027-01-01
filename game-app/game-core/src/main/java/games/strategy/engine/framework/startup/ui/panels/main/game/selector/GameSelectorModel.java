package games.strategy.engine.framework.startup.ui.panels.main.game.selector;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Preconditions;
import games.strategy.engine.ClientFileSystemHelper;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.data.gameparser.GameParsingValidation;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameRunner;
import games.strategy.engine.framework.GameShutdownRegistry;
import games.strategy.engine.framework.HeadlessAutoSaveFileUtils;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.OtherMapVersion;
import games.strategy.engine.framework.SavedMapException;
import games.strategy.engine.framework.startup.mc.ClientModel;
import games.strategy.engine.framework.startup.mc.GameSelector;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Observable;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.triplea.java.ThreadRunner;

/**
 * Model class that tracks the currently 'selected' game. This is the info that appears in the game
 * selector panel on the staging screens, eg: map, round, filename.
 */
@Slf4j
public class GameSelectorModel extends Observable implements GameSelector {
  @Nullable
  @Getter(onMethod_ = {@Override})
  private GameData gameData = null;

  @Getter private String gameName = "-";
  @Getter private String gameRound = "-";
  @Nullable private String fileName;

  /** The game XML {@link #gameData} was parsed from; null for a save or data from a host. */
  @Nullable private GameXml gameXml;

  @Getter private boolean canSelect = true;
  @Getter private boolean hostIsHeadlessBot = false;
  // just for host bots, so we can get the actions for loading/saving games on the bots from this
  // model
  @Setter @Getter private ClientModel clientModelForHostBots = null;

  // Don't load a save game before the startup task to load the initial map has run, else that task
  // may "lose" the race and overwrite the loaded saved game.
  private final CountDownLatch readyForSaveLoad = new CountDownLatch(1);

  /** A game XML as it was at one moment; a map update or a map maker's edit makes it differ. */
  private record GameXml(Path file, long lastModified) {
    static GameXml of(final Path file) {
      final Path normalized = file.toAbsolutePath().normalize();
      return new GameXml(normalized, normalized.toFile().lastModified());
    }
  }

  public GameSelectorModel() {}

  public boolean loadMap(final Path xmlFile) {
    final Optional<GameData> gameData = parseMap(xmlFile);
    selectMap(xmlFile, gameData.orElse(null));
    return gameData.isPresent();
  }

  /** Reads a map without selecting it. Returns empty if it has errors, which are logged. */
  public static Optional<GameData> parseMap(final Path xmlFile) {
    ensureExists(xmlFile);
    return Optional.ofNullable(parseAndValidate(xmlFile))
        .filter(gameData -> gameData.getGameName() != null);
  }

  /** Selects the result of {@link #parseMap}, where null leaves no game selected. */
  public void selectMap(final Path xmlFile, @Nullable final GameData gameData) {
    fileName = null;
    setGameData(gameData, gameData == null ? null : GameXml.of(xmlFile));
    setDefaultGame(xmlFile, gameData);
  }

  /**
   * Whether the selected game is a new, unsaved game parsed from the given game XML as it is now.
   * Choosing that XML again would only throw away the setup.
   */
  public synchronized boolean isNewGameOf(final Path xmlFile) {
    return GameXml.of(xmlFile).equals(gameXml);
  }

  /**
   * Loads a save game where nobody can be asked about its map, eg: on a bot. If there is a {@link
   * SavedMapException.Problem}, this logs that and returns false.
   */
  public boolean loadSave(Path saveFile) {
    try {
      return loadSave(saveFile, OtherMapVersion.REFUSED);
    } catch (final SavedMapException e) {
      log.warn(e.getMessage());
      return false;
    }
  }

  /** Like {@link #loadSave(Path)}, but leaves it to the caller to ask the player about the map. */
  public boolean loadSave(final Path saveFile, final OtherMapVersion otherMapVersion)
      throws SavedMapException {
    try {
      if (!GameRunner.headless()) {
        readyForSaveLoad.await();
      }
    } catch (InterruptedException e) {
      return false;
    }
    ensureExists(saveFile);
    final GameData newData = GameDataManager.loadGame(saveFile, otherMapVersion).orElse(null);
    if (newData == null) {
      return false;
    }
    newData.setSaveGameFileName(saveFile.getFileName().toString());
    this.fileName = saveFile.getFileName().toString();
    setGameData(newData);
    return true;
  }

  public void setReadyForSaveLoad() {
    readyForSaveLoad.countDown();
  }

  private static void ensureExists(Path file) {
    Preconditions.checkArgument(
        Files.exists(file),
        "Programming error, expected file to have already been checked to exist: "
            + file.toAbsolutePath());
  }

  private void setDefaultGame(@Nullable final Path xmlFile, @Nullable final GameData gameData) {
    if (gameData == null || xmlFile == null) {
      ClientSetting.defaultGameName.resetValue();
      ClientSetting.defaultGameUri.resetValue();
    } else {
      ClientSetting.defaultGameName.setValue(gameData.getGameName());
      ClientSetting.defaultGameUri.setValue(xmlFile.toUri().toString());
    }
    ClientSetting.flush();
  }

  private void resetDefaultGame() {
    setGameData(null);
    setDefaultGame(null, null);
  }

  @Nullable
  private static GameData parseAndValidate(final Path file) {
    final GameData gameData = GameParser.parse(file, false).orElse(null);
    if (gameData == null) {
      return null;
    }
    final List<String> validationErrors = new GameParsingValidation(gameData).validate();

    if (validationErrors.isEmpty()) {
      return gameData;
    } else {
      // The thread is interrupted if the user cancelled, who then needs no error message.
      if (!Thread.currentThread().isInterrupted()) {
        log.error(
            "Validation errors parsing game-XML file: {}, errors:\n{}",
            file.toAbsolutePath(),
            String.join("\n", validationErrors));
      }
      return null;
    }
  }

  public void setCanSelect(final boolean canSelect) {
    this.canSelect = canSelect;
    notifyObs();
  }

  public void setIsHostHeadlessBot(final boolean isHostHeadlessBot) {
    this.hostIsHeadlessBot = isHostHeadlessBot;
    notifyObs();
  }

  /**
   * We don't have a game data (i.e. we are a remote player and the data has not been sent yet), but
   * we still want to display game info.
   */
  public void clearDataButKeepGameInfo(final String gameName, final String gameRound) {
    synchronized (this) {
      gameData = null;
      gameXml = null;
      this.gameName = gameName;
      this.gameRound = gameRound;
    }
    notifyObs();
  }

  public String getFileName() {
    return Optional.ofNullable(fileName).orElse("-");
  }

  public void setGameData(final GameData data) {
    setGameData(data, null);
  }

  private void setGameData(@Nullable final GameData data, @Nullable final GameXml xml) {
    synchronized (this) {
      if (data == null) {
        gameName = gameRound = "-";
      } else {
        gameName = data.getGameName();
        gameRound = "" + data.getSequence().getRound();
      }
      gameData = data;
      gameXml = xml;
    }
    notifyObs();
  }

  private void notifyObs() {
    super.setChanged();
    super.notifyObservers(gameData);
    super.clearChanged();
  }

  /** Clears AI game over cache and loads default game in a new thread. */
  @Override
  public void onGameEnded() {
    // clear out AI cached properties (this ended up being the best place to put it,
    // as we have definitely left a game at this point)
    GameShutdownRegistry.runShutdownActions();
    ThreadRunner.runInNewThread(this::loadDefaultGameSameThread);
  }

  /**
   * Runs the load default game logic in same thread. Default game is the one that we loaded on
   * startup. Does nothing while joined to a host, who picks the game: the game from before joining
   * comes back on leaving.
   */
  public void loadDefaultGameSameThread() {
    if (!canSelect) {
      return;
    }
    if (GameRunner.headless()
        && loadHeadlessAutoSave(new HeadlessAutoSaveFileUtils().getHeadlessAutoSaveFile())) {
      return;
    }
    ClientSetting.defaultGameUri
        .getValue()
        .filter(Predicate.not(String::isBlank))
        .filter(GameSelectorModel::gameUriExistsOnFileSystem)
        .map(GameSelectorModel::pathFromGameUri)
        .ifPresentOrElse(
            (file) -> {
              // if the file name is xml, load it as a new game
              if (file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith("xml")) {
                loadMap(file);
              } else {
                // try to load it as a saved game whatever the extension
                readyForSaveLoad.countDown();
                loadLastGame(file);
              }
            },
            this::resetDefaultGame);
  }

  /** Loads the save that a host's game left behind when it lost the connection to a player. */
  private void loadLastGame(final Path save) {
    try {
      loadSave(save, OtherMapVersion.REFUSED);
    } catch (final SavedMapException e) {
      log.warn(I18n.text("startup.SavedMap.LastGameNotOpened", save.getFileName(), e.getMessage()));
    }
  }

  /**
   * Loads a bot's autosave, moving it to the 'unloadable' folder for the duration of the load. An
   * autosave too large for the heap can kill the JVM mid-load; the restarted bot then starts
   * without it instead of dying on it again.
   *
   * @return True if the autosave was loaded, false if there is none or it could not be loaded.
   */
  @VisibleForTesting
  boolean loadHeadlessAutoSave(final Path autoSave) {
    if (!Files.exists(autoSave)) {
      return false;
    }
    final Path setAside = autoSave.resolveSibling("unloadable").resolve(autoSave.getFileName());
    try {
      Files.createDirectories(setAside.getParent());
      Files.move(autoSave, setAside, StandardCopyOption.REPLACE_EXISTING);
      if (!loadSave(setAside)) {
        log.warn("Could not load autosave, moved it to: {}", setAside);
        return false;
      }
      Files.move(setAside, autoSave);
      return true;
    } catch (final IOException e) {
      log.error("Failed to move autosave between {} and {}", autoSave, setAside, e);
      return false;
    }
  }

  private static Path pathFromGameUri(final String gameUri) {
    if (gameUri.startsWith("file:")) {
      try {
        return Path.of(new URI(gameUri));
      } catch (URISyntaxException e) {
        throw new InvalidPathException(gameUri, e.getReason());
      }
    } else {
      return Path.of(gameUri);
    }
  }

  @SuppressWarnings("ReturnValueIgnored")
  private static boolean gameUriExistsOnFileSystem(final String gameUri) {
    try {
      final Path gameFile = pathFromGameUri(gameUri);

      // starts with check is because we don't want to load a game file by default that is not
      // within the map folders. (ie: if a previous version of triplea was using running a game
      // within its root folder, we shouldn't open it)
      return Files.exists(gameFile)
          && gameFile.startsWith(ClientFileSystemHelper.getUserRootFolder());
    } catch (final IllegalArgumentException e) {
      log.info("Default game uri {} could not be loaded", gameUri, e);
      return false;
    }
  }
}
