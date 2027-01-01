package games.strategy.engine.framework;

import com.google.common.collect.Iterables;
import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.history.HistoryRecords;
import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import javax.annotation.Nullable;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.triplea.config.product.ProductVersionReader;
import org.triplea.io.IoUtils;

/**
 * Writes a game as the experimental text (JSONL) save format. See {@link TextGameDataFormat} for
 * the on-disk layout.
 *
 * <p>The save points to its map, and says what changed since the start. It is loaded again right
 * away, and compared with a Java save of the same game. If they differ, that Java save is written
 * instead, and so it is for a game that an older release started.
 *
 * <p>{@link #copy} needs the game to stand still. {@link #write} takes longer, and doesn't.
 */
@Slf4j
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class TextGameDataWriter {

  private final JsonObject header;

  /** Null if the game can't be text. */
  private final @Nullable List<JsonObject> delegates;

  private final byte[] javaSave;

  /** Copies {@code data}, holding its lock meanwhile. */
  static TextGameDataWriter copy(final GameData data) throws IOException {
    try (GameData.Unlocker ignored = data.acquireWriteLock()) {
      return new TextGameDataWriter(header(data), delegatesToText(data), toJava(data));
    }
  }

  private static @Nullable List<JsonObject> delegatesToText(final GameData data) {
    if (data.getGameXmlSha256() == null) {
      log.info("Saving the game in the binary format, because an older release started it");
      return null;
    }
    final GameRefResolver refs = new GameRefResolver(data);
    final List<JsonObject> records = new ArrayList<>();
    try {
      for (final IDelegate delegate : data.getDelegates()) {
        records.add(delegateSection(delegate, refs));
      }
      return records;
    } catch (final IOException | RuntimeException e) {
      log.info("Saving the game in the binary format, because a delegate can't be text", e);
      return null;
    }
  }

  private static byte[] toJava(final GameData data) throws IOException {
    final var options =
        GameDataManager.Options.builder()
            .withDelegates(true)
            .withHistoryCopyMode(GameDataManager.Options.HistoryCopyMode.REFERENCE)
            .build();
    return IoUtils.writeToMemory(os -> GameDataManager.saveGameUncompressed(os, data, options));
  }

  /** Writes the copied game to {@code file}, zipped. */
  void write(final Path file) throws IOException {
    if (!writeText(file)) {
      GameDataManager.writeZippedFile(file, out -> out.write(javaSave));
    }
  }

  /** Like {@link #write}, but throws where that writes a Java save. */
  void writeTextOnly(final Path file) throws IOException {
    if (!writeText(file)) {
      throw new IOException(I18n.text("startup.TextGame.OnlyOverSockets"));
    }
  }

  /** Returns false, with anything in {@code file}, if text does not give the same game. */
  private boolean writeText(final Path file) {
    if (delegates == null) {
      return false;
    }
    try {
      final GameData game =
          GameDataManager.loadGameUncompressed(new ByteArrayInputStream(javaSave)).orElseThrow();
      GameDataManager.writeZippedFile(
          file,
          out ->
              writeLines(
                  Iterables.concat(
                      List.of(header),
                      recordsSinceStart(game),
                      List.of(GameHashRecord.write(game)),
                      delegates,
                      List.of(TextGameDataFormat.endMarker())),
                  out));
      final List<String> differences = SavedGameDiff.between(game, load(file));
      if (differences.isEmpty()) {
        return true;
      }
      log.info(
          "Saving the game in the binary format, because text loses: {}",
          differences.stream().map(TextGameDataWriter::shorten).toList());
    } catch (final Exception | StackOverflowError | OutOfMemoryError e) {
      // Whatever goes wrong here, the game itself can still be saved.
      log.info("Saving the game in the binary format, because the check failed", e);
    }
    return false;
  }

  private static GameData load(final Path file) throws IOException {
    try (InputStream in = new GZIPInputStream(Files.newInputStream(file))) {
      return TextGameDataReader.load(in, OtherMapVersion.REFUSED);
    }
  }

  /** Keeps the end, which has the field and its values. The names before that can be very long. */
  static String shorten(final String difference) {
    final int maxLength = 300;
    return difference.length() <= maxLength
        ? difference
        : "..." + difference.substring(difference.length() - maxLength);
  }

  /** Writes a whole save, not zipped. */
  static void writeLines(final Iterable<JsonObject> records, final OutputStream sink)
      throws IOException {
    final Writer writer = new BufferedWriter(new OutputStreamWriter(sink, StandardCharsets.UTF_8));
    writer.write(TextGameDataFormat.SENTINEL);
    writer.write('\n');
    for (final JsonObject record : records) {
      TextGameDataFormat.GSON.toJson(record, writer);
      writer.write('\n');
    }
    writer.flush();
  }

  /** Returns the records from which a reader builds {@code data}, except for its delegates. */
  static Iterable<JsonObject> recordsSinceStart(final GameData data) {
    final GameRefResolver refs = new GameRefResolver(data);
    return Iterables.concat(
        List.of(GameStartRecord.write(data)),
        new HistoryRecords(refs).writeAll(),
        List.of(GameProgressRecord.write(refs)));
  }

  static JsonObject header(final GameData data) {
    final JsonObject json = new JsonObject();
    json.addProperty(TextGameDataFormat.SECTION, TextGameDataFormat.SECTION_HEADER);
    json.addProperty("gameName", data.getGameName());
    json.addProperty("engineVersion", ProductVersionReader.getCurrentVersion().toString());
    return json;
  }

  static JsonObject delegateSection(final IDelegate delegate, final GameRefResolver refs)
      throws IOException {
    final JsonObject json = new JsonObject();
    json.addProperty(TextGameDataFormat.SECTION, TextGameDataFormat.SECTION_DELEGATE);
    json.addProperty("name", delegate.getName());
    json.addProperty("displayName", delegate.getDisplayName());
    json.addProperty("type", TextGameDataDelegates.toLabel(delegate));
    json.add("state", SaverSupport.writeNested(delegate.saveState(), refs));
    return json;
  }
}
