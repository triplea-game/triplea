package games.strategy.engine.framework;

import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.JsonValues;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.history.HistoryRecords;
import java.io.BufferedReader;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import javax.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;

/**
 * Reads the experimental text (JSONL) save format written by {@link TextGameDataWriter}, one record
 * at a time. The game is up to date after each record, so that whoever gets the records of a
 * running game can keep a copy of it.
 */
@Slf4j
final class TextGameDataReader {

  private final OtherMapVersion otherMapVersion;
  private @Nullable GameRefResolver refs;
  private boolean ended;

  /** Set if the installed map is in another version than the one that the game was started on. */
  private @Nullable MapPointer otherVersionOfMap;

  TextGameDataReader(final OtherMapVersion otherMapVersion) {
    this.otherMapVersion = otherMapVersion;
  }

  /** Reads the records after the start record into {@code start}, a game at its start. */
  TextGameDataReader(final GameData start) {
    this(OtherMapVersion.REFUSED);
    refs = new GameRefResolver(start);
  }

  /**
   * Reads a text-format game from {@code source} (the decompressed stream, positioned at the
   * sentinel).
   */
  static GameData load(final InputStream source, final OtherMapVersion otherMapVersion)
      throws IOException {
    final BufferedReader lines =
        new BufferedReader(new InputStreamReader(source, StandardCharsets.UTF_8));

    TextGameDataFormat.checkSentinel(lines.readLine());

    final TextGameDataReader reader = new TextGameDataReader(otherMapVersion);
    try {
      for (String line = lines.readLine(); line != null; line = lines.readLine()) {
        if (!line.isEmpty()) {
          reader.apply(TextGameDataFormat.GSON.fromJson(line, JsonObject.class));
        }
      }
      return reader.finish();
    } catch (final IOException | RuntimeException e) {
      if (reader.otherVersionOfMap != null) {
        // the player only learns that the save doesn't fit, which could also be an error in here
        log.info("The save doesn't fit the installed version of its map", e);
        throw SavedMapException.doesNotFit(reader.otherVersionOfMap.mapName(), e);
      }
      throw e;
    }
  }

  /** Brings the game up to date with {@code record}, which is one line of the save. */
  void apply(final JsonObject record) throws IOException {
    if (!record.has(TextGameDataFormat.SECTION)) {
      new HistoryRecords(requireGame(record)).add(record);
      return;
    }
    final String section = JsonValues.toText(record.get(TextGameDataFormat.SECTION));
    switch (section) {
      case TextGameDataFormat.SECTION_HEADER -> {
        // Only for people who look into the file.
      }
      case TextGameDataFormat.SECTION_START -> refs = new GameRefResolver(readStart(record));
      case TextGameDataFormat.SECTION_PROGRESS ->
          GameProgressRecord.read(record, requireGame(record));
      case TextGameDataFormat.SECTION_HASHES -> checkHashes(record, requireGame(record).getData());
      case TextGameDataFormat.SECTION_DELEGATE -> readDelegate(record, requireGame(record));
      case TextGameDataFormat.SECTION_END -> ended = true;
      default -> throw new IOException("Unknown save section: " + section);
    }
  }

  /** Returns the game, which must have been read to its end. */
  GameData finish() throws IOException {
    if (refs == null) {
      throw new IOException("Text save contained no game");
    }
    if (!ended) {
      throw new EOFException("Text save has no end section, so delegates may be missing");
    }
    return refs.getData();
  }

  private GameRefResolver requireGame(final JsonObject record) throws IOException {
    if (refs == null) {
      throw new IOException("Text save has this record before the start of the game: " + record);
    }
    return refs;
  }

  private GameData readStart(final JsonObject record) throws IOException {
    final MapPointer map = MapPointer.fromJson(record.getAsJsonObject("map"));
    final Path gameXml = map.findGameXml(otherMapVersion);
    if (!map.isVersionOf(gameXml)) {
      otherVersionOfMap = map;
    }
    return GameStartRecord.read(record, gameXml);
  }

  private void checkHashes(final JsonObject record, final GameData data) throws SavedMapException {
    final List<String> differences = GameHashRecord.findDifferences(record, data);
    if (differences.isEmpty()) {
      return;
    }
    // only for developers, as the names of the fields mean little to a player
    log.info("The game differs from the saved one: {}", differences);
    if (otherMapVersion == OtherMapVersion.REFUSED) {
      throw SavedMapException.otherEngine(data.getMapName());
    }
  }

  private static void readDelegate(final JsonObject record, final GameRefResolver refs)
      throws IOException {
    final String name = record.get("name").getAsString();
    final String displayName = record.get("displayName").getAsString();
    final IDelegate instance = TextGameDataDelegates.newDelegate(record.get("type").getAsString());
    instance.initialize(name, displayName);
    refs.getData().addDelegate(instance);
    instance.loadState(SaverSupport.readNested(record.getAsJsonObject("state"), refs));
  }
}
