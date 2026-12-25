package games.strategy.engine.framework;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkNotNull;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GameData;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.framework.map.file.system.loader.InstalledMapsListing;
import games.strategy.triplea.settings.ClientSetting;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.io.Serializable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipException;
import lombok.Builder;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.IOUtils;
import org.jetbrains.annotations.NonNls;
import org.triplea.config.product.ProductVersionReader;
import org.triplea.io.IoUtils;
import org.triplea.java.function.ThrowingConsumer;
import org.triplea.java.function.ThrowingFunction;
import org.triplea.java.function.ThrowingSupplier;

/** Responsible for loading saved games, new games from xml, and saving games. */
@Slf4j
public final class GameDataManager {
  /** The last number counts the builds, eg: 2026-12.16.16040. */
  private static final Pattern RELEASE_VERSION =
      Pattern.compile("\\d{4}[-.]\\d{2}\\.\\d+\\.(\\d{1,9})");

  @NonNls private static final String DELEGATE_START = "<DelegateStart>";
  @NonNls private static final String DELEGATE_DATA_NEXT = "<DelegateData>";
  @NonNls private static final String DELEGATE_LIST_END = "<EndDelegateList>";

  private GameDataManager() {}

  /**
   * Loads game data from the specified file. If text saves are on, this converts a Java save to
   * text on the way, see {@link OldSaveConverter}, so that its game can go on as text.
   *
   * @param file The file from which the game data will be loaded.
   * @return The loaded game data or empty if there were problems.
   */
  public static Optional<GameData> loadGame(final Path file) {
    checkNotNull(file);
    checkArgument(Files.exists(file));

    try {
      return loadGame(file, OtherMapVersion.REFUSED);
    } catch (final SavedMapException e) {
      log.warn(e.getMessage());
      return Optional.empty();
    }
  }

  /**
   * Like {@link #loadGame(Path)}, but leaves it to the caller to tell the player about a problem
   * with the map, and to let the player try the installed version anyway.
   *
   * @throws SavedMapException if the save needs a map that is not installed, or that is installed
   *     in another version, or if the engine changed so that the game differs from the saved one.
   */
  public static Optional<GameData> loadGame(final Path file, final OtherMapVersion otherMapVersion)
      throws SavedMapException {
    try (InputStream fis = Files.newInputStream(file);
        InputStream is = new BufferedInputStream(fis)) {
      return loadGame(is, otherMapVersion, GameDataManager::loadJavaSaveFile);
    } catch (final SavedMapException e) {
      throw e;
    } catch (final IOException e) {
      log.error("Input stream error", e);
      return Optional.empty();
    }
  }

  /**
   * Loads game data from the specified stream. Never converts it, unlike {@link #loadGame(Path)}:
   * the stream can be a network game, which must stay the same as that of the host.
   *
   * @param is The stream from which the game data will be loaded. The caller is responsible for
   *     closing this stream; it will not be closed when this method returns.
   * @return The loaded game data, or an empty optional if an error occurs.
   */
  public static Optional<GameData> loadGame(final InputStream is) {
    try {
      return loadGame(is, OtherMapVersion.REFUSED, GameDataManager::loadGameUncompressed);
    } catch (final SavedMapException e) {
      log.warn(e.getMessage());
      return Optional.empty();
    }
  }

  /**
   * Loads a game that {@link #copyAsTextOnly} wrote on another computer.
   *
   * @throws SavedMapException if this computer doesn't have the same map, or the same rules
   * @throws IOException if this is no such game
   */
  public static GameData loadTextGame(final byte[] game) throws IOException {
    try (InputStream is = new GZIPInputStream(new ByteArrayInputStream(game))) {
      return TextGameDataReader.load(is, OtherMapVersion.REFUSED);
    } catch (final RuntimeException e) {
      throw new IOException("Not a valid game", e);
    }
  }

  private static Optional<GameData> loadGame(
      final InputStream is,
      final OtherMapVersion otherMapVersion,
      final ThrowingFunction<InputStream, Optional<GameData>, IOException> javaSaveLoader)
      throws SavedMapException {
    try (GZIPInputStream gzip = new GZIPInputStream(is)) {
      // Both formats are GZIP-wrapped; the first decompressed bytes tell them apart: the text
      // format starts with an ASCII sentinel, a legacy save with the Java serialization magic.
      final BufferedInputStream input = new BufferedInputStream(gzip);
      input.mark(16);
      final byte[] prefix = new byte[8];
      final int read = input.readNBytes(prefix, 0, prefix.length);
      input.reset();
      if (read == prefix.length && TextGameDataFormat.startsWithSentinel(prefix)) {
        return Optional.of(TextGameDataReader.load(input, otherMapVersion));
      }
      return javaSaveLoader.apply(input);
    } catch (final EOFException e) {
      log.warn("Bad save game file (corrupted or truncated) try redownloading the save file.", e);
    } catch (final SavedMapException e) {
      throw e;
    } catch (final NewerSaveFormatException e) {
      log.warn(e.getMessage());
    } catch (final ZipException e) {
      log.warn(
          "Not a valid TripleA save game: the file is corrupted or is a different kind of file. "
              + "Check that the correct file was selected.",
          e);
    } catch (final Exception e) {
      log.error("Error loading game data", e);
    }
    return Optional.empty();
  }

  private static Optional<GameData> loadJavaSaveFile(final InputStream input) throws IOException {
    if (!isTextSaveFormatEnabled()) {
      return loadGameUncompressed(input);
    }
    final byte[] javaSave = input.readAllBytes();
    final Optional<GameData> converted = loadConverted(javaSave);
    return converted.isPresent()
        ? converted
        : loadGameUncompressed(new ByteArrayInputStream(javaSave));
  }

  private static Optional<GameData> loadConverted(final byte[] javaSave) {
    try {
      final String[] map = OldSaveConverter.findMap(javaSave);
      final Path gameXml =
          InstalledMapsListing.parseMapFiles().findGameXmlPaths(map[0], map[1]).stream()
              .findFirst()
              .orElseThrow(() -> SavedMapException.notInstalled(map[0], map[1]));
      final List<String> restartedBattles = new ArrayList<>();
      final byte[] textSave = OldSaveConverter.convert(javaSave, gameXml, restartedBattles);
      final GameData data =
          TextGameDataReader.load(new ByteArrayInputStream(textSave), OtherMapVersion.REFUSED);
      if (!restartedBattles.isEmpty()) {
        log.warn(
            I18n.text(
                "startup.OldSave.BattleRoundStartsAgain", String.join(", ", restartedBattles)));
      }
      return Optional.of(data);
    } catch (final Exception | StackOverflowError | OutOfMemoryError e) {
      // whatever goes wrong here, the save itself can still be opened
      log.info("Opening the save as it is, because it can't be converted to text", e);
      return Optional.empty();
    }
  }

  public static Optional<GameData> loadGameUncompressed(final InputStream is) throws EOFException {
    return loadGameUncompressed(is, ProductVersionReader.getCurrentVersion());
  }

  @VisibleForTesting
  static Optional<GameData> loadGameUncompressed(final InputStream is, final String ourVersion)
      throws EOFException {
    final AtomicReference<String> savedBy = new AtomicReference<>("");
    try {
      return Optional.of(readJavaSave(is, savedBy::set));
    } catch (final EOFException e) {
      // The data is cut off, so its version is not what's wrong.
      throw e;
    } catch (final Exception e) {
      if (isNewerBuild(savedBy.get(), ourVersion)) {
        log.info("Could not load a save game made with {}", savedBy, e);
        UpdateNeededHandler.handle(
            I18n.text("setup.GameDataManager.savedByNewerVersion", savedBy.get()));
        return Optional.empty();
      }
      log.warn(
          "Error loading save game, saved version might not be compatible with current engine.", e);
      return Optional.empty();
    }
  }

  static GameData readJavaSave(final InputStream is) throws IOException {
    return readJavaSave(is, savedBy -> {});
  }

  private static GameData readJavaSave(final InputStream is, final Consumer<String> savedBy)
      throws IOException {
    try (ObjectInputStream input = new ObjectInputStream(is)) {
      // saves from before June 2026 have a Version object here
      savedBy.accept(String.valueOf(input.readObject()));
      final GameData data = (GameData) input.readObject();
      data.postDeSerialize();
      loadDelegates(input, data);
      data.fixUpNullPlayersInDelegates();
      return data;
    } catch (final ClassNotFoundException e) {
      throw new IOException(e);
    }
  }

  /** False if either is not a release since June 2026, eg: the 0.0+00000 of a development build. */
  private static boolean isNewerBuild(final String version, final String ourVersion) {
    final Matcher theirs = RELEASE_VERSION.matcher(version);
    final Matcher ours = RELEASE_VERSION.matcher(ourVersion);
    return theirs.matches()
        && ours.matches()
        && Integer.parseInt(theirs.group(1)) > Integer.parseInt(ours.group(1));
  }

  private static void loadDelegates(final ObjectInputStream input, final GameData data)
      throws ClassNotFoundException, IOException {
    for (Object endMarker = input.readObject();
        !endMarker.equals(DELEGATE_LIST_END);
        endMarker = input.readObject()) {
      final String name = (String) input.readObject();
      final String displayName = (String) input.readObject();
      final String className = (String) input.readObject();
      final IDelegate instance;
      try {
        instance =
            Class.forName(className)
                .asSubclass(IDelegate.class)
                .getDeclaredConstructor()
                .newInstance();
        instance.initialize(name, displayName);
        data.addDelegate(instance);
      } catch (final Exception e) {
        throw new IOException(e);
      }
      final String next = (String) input.readObject();
      if (next.equals(DELEGATE_DATA_NEXT)) {
        instance.loadState((Serializable) input.readObject());
      }
    }
  }

  /**
   * Saves the game in the binary format, which players on older versions can load too: use this for
   * a game that is sent to other players, and {@link #saveGameForFile} for a save file.
   *
   * @param out The stream to which the game data will be saved. Note that this stream will be
   *     closed if this method returns successfully.
   * @param gameData The game data to save.
   * @throws IOException If an error occurs while saving the game.
   */
  public static void saveGame(final OutputStream out, final GameData gameData) throws IOException {
    checkNotNull(out);
    checkNotNull(gameData);
    // Zip only after the game data is unlocked again: the UI can't draw while it is locked.
    final byte[] uncompressed =
        IoUtils.writeToMemory(os -> saveGameUncompressed(os, gameData, Options.forSaveGame()));
    writeViaTempFile(out, file -> writeZippedFile(file, zipped -> zipped.write(uncompressed)));
  }

  /**
   * Like {@link #saveGame}, but in the experimental text (JSONL) format when the {@code
   * writeTextSaveFormat} setting is on. {@link #loadGame} detects the format.
   */
  public static void saveGameForFile(final OutputStream out, final GameData gameData)
      throws IOException {
    if (isTextSaveFormatEnabled()) {
      saveGameText(out, gameData);
    } else {
      saveGame(out, gameData);
    }
  }

  /** Like {@link #saveGame}, but always in the experimental text (JSONL) format. */
  public static void saveGameText(final OutputStream out, final GameData gameData)
      throws IOException {
    copyForTextSave(gameData).accept(out);
  }

  /**
   * Copies the game for a save in the experimental text (JSONL) format.
   *
   * @return Writes the save to a stream and closes that. Takes longer than copying, but the game
   *     can go on meanwhile.
   */
  public static ThrowingConsumer<OutputStream, IOException> copyForTextSave(final GameData gameData)
      throws IOException {
    checkNotNull(gameData);
    final TextGameDataWriter copy = TextGameDataWriter.copy(gameData);
    return out -> writeViaTempFile(checkNotNull(out), copy::write);
  }

  /**
   * Like {@link #copyForTextSave}, for a game that is sent to players who take only text, see
   * {@link #loadTextGame}.
   *
   * @return Writes the game. Throws if the game can't be text, eg: because an older release started
   *     it. The message is for the player.
   */
  public static ThrowingSupplier<byte[], IOException> copyAsTextOnly(final GameData gameData)
      throws IOException {
    final TextGameDataWriter copy = TextGameDataWriter.copy(gameData);
    return () -> IoUtils.writeToMemory(out -> writeViaTempFile(out, copy::writeTextOnly));
  }

  private static void writeViaTempFile(
      final OutputStream out, final ThrowingConsumer<Path, IOException> writer) throws IOException {
    final Path tempFile =
        Files.createTempFile(
            GameDataManager.class.getSimpleName(), GameDataFileUtils.getExtension());
    try {
      // write to temporary file first in case of error
      writer.accept(tempFile);

      // now write to sink (ensure sink is closed per method contract)
      try (InputStream is = Files.newInputStream(tempFile);
          OutputStream os = new BufferedOutputStream(out)) {
        IOUtils.copy(is, os);
      }
    } finally {
      Files.delete(tempFile);
    }
  }

  static void writeZippedFile(
      final Path file, final ThrowingConsumer<OutputStream, IOException> writer)
      throws IOException {
    try (OutputStream os = Files.newOutputStream(file);
        OutputStream bufferedOutStream = new BufferedOutputStream(os);
        OutputStream zippedOutStream = new GZIPOutputStream(bufferedOutStream)) {
      writer.accept(zippedOutStream);
    }
  }

  /**
   * Always false on a bot. A restarted bot goes on with its autosave, and may have a newer map or
   * engine by then. A text save would need a player to decide about that.
   */
  public static boolean isTextSaveFormatEnabled() {
    if (GameRunner.headless()) {
      return false;
    }
    try {
      return ClientSetting.writeTextSaveFormat.getSetting();
    } catch (final IllegalStateException e) {
      // The client settings framework is not initialized (headless tools, tests); the text format
      // is an opt-in desktop feature, so fall back to the legacy format rather than fail the save.
      return false;
    }
  }

  public static void saveGameUncompressed(
      final OutputStream sink, final GameData data, final Options options) throws IOException {
    // write to temporary file first in case of error
    try (ObjectOutputStream outStream = new ObjectOutputStream(sink)) {
      outStream.writeObject(ProductVersionReader.getCurrentVersion());
      try (GameData.Unlocker ignored = data.acquireWriteLock()) {
        final var history = data.getHistory();
        boolean clearHistoryForUncompressing =
            options.withHistoryCopyMode == Options.HistoryCopyMode.NONE;
        if (clearHistoryForUncompressing) {
          data.resetHistory();
        }
        final var attachments = data.getAttachmentOrderAndValues();
        if (!options.withAttachmentXmlData) {
          data.setAttachmentOrderAndValues(null);
        }
        try {
          outStream.writeObject(data);
        } finally {
          // The game goes on with this data, even if writing it failed
          if (!options.withAttachmentXmlData) {
            data.setAttachmentOrderAndValues(attachments);
          }
          if (clearHistoryForUncompressing) {
            data.setHistory(history);
          }
        }
        if (options.withDelegates) {
          writeDelegates(data, outStream);
        } else {
          outStream.writeObject(DELEGATE_LIST_END);
        }
      }
    }
  }

  @Builder
  public static class Options {

    @Builder.Default boolean withDelegates = false;
    @Builder.Default HistoryCopyMode withHistoryCopyMode = HistoryCopyMode.NONE;
    @Builder.Default boolean withAttachmentXmlData = false;

    public static Options forSaveGame() {
      // Omit attachment data as it uses a lot of memory and is only needed for XML exports, which
      // now reads it from the original XML instead.
      return builder()
          .withDelegates(true)
          .withHistoryCopyMode(HistoryCopyMode.REFERENCE)
          .withAttachmentXmlData(false)
          .build();
    }

    public static Options forBattleCalculator() {
      return builder().build();
    }

    public enum HistoryCopyMode {
      DEEP,
      REFERENCE,
      NONE
    }
  }

  private static void writeDelegates(final GameData data, final ObjectOutputStream out)
      throws IOException {
    for (final IDelegate delegate : data.getDelegates()) {
      out.writeObject(DELEGATE_START);
      // write out the delegate info
      out.writeObject(delegate.getName());
      out.writeObject(delegate.getDisplayName());
      out.writeObject(delegate.getClass().getName());
      out.writeObject(DELEGATE_DATA_NEXT);
      out.writeObject(delegate.saveState());
    }
    // mark end of delegate section
    out.writeObject(DELEGATE_LIST_END);
  }
}
