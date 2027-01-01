package games.strategy.engine.framework;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import com.google.gson.JsonObject;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.changefactory.GameDifference;
import games.strategy.engine.data.gameparser.GameParser;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.history.HistoryNode;
import games.strategy.engine.history.HistoryRecords;
import games.strategy.engine.history.Round;
import games.strategy.triplea.delegate.AbstractUndoableMove;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.battle.MustFightBattle;
import games.strategy.triplea.delegate.remote.IAbstractMoveDelegate;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import lombok.experimental.UtilityClass;
import org.triplea.io.IoUtils;

/**
 * Turns a Java save, also one of an older release, into a text save. Neither of them is zipped.
 *
 * <p>The signatures have only types of the Java library, so that a later release can call this in a
 * class loader of its own, with all classes as they were when they could read Java saves.
 */
@UtilityClass
public class OldSaveConverter {
  private static final String EVENT_TITLE = "Continued from a save game in the old format";

  /** Returns the names of the map and of the game on it. */
  public static String[] findMap(final byte[] javaSave) throws IOException {
    final GameData data = read(javaSave);
    return new String[] {data.getMapName(), data.getGameName()};
  }

  /**
   * Returns the text save.
   *
   * @param gameXml the XML file of the game in the installed map.
   * @param restartedBattles gets the territories of the battles whose round starts again, see
   *     {@link MustFightBattle#restartRoundIfStepsAreOld}.
   * @throws IOException if the text save would be another game, eg: because the map has other
   *     connections now.
   */
  public static byte[] convert(
      final byte[] javaSave, final Path gameXml, final List<String> restartedBattles)
      throws IOException {
    final GameData original = read(javaSave);
    final TextSave textSave = new TextSave(startGame(gameXml, original));

    final GameData replayed = read(javaSave);
    replayed.setHistory(replayed.getHistory().modernize());
    final HistoryRecords history = new HistoryRecords(new GameRefResolver(replayed));
    final List<JsonObject> oldRecords = ImmutableList.copyOf(history.writeAll());
    replayed.getHistory().enableSeeking(null);
    replayed.getHistory().gotoNode((HistoryNode) replayed.getHistory().getRoot());
    final JsonObject startOfHistory = toJson(findDifference(textSave.game, replayed), replayed);
    // The start is within the first round, and not in one of its own, as statistics count them.
    textSave.add(
        oldRecords.isEmpty()
            ? history.writeRound(original.getSequence().getRound())
            : oldRecords.getFirst());
    textSave.add(history.writeEvent(EVENT_TITLE, null));
    textSave.add(startOfHistory);
    for (final JsonObject record : Iterables.skip(oldRecords, 1)) {
      textSave.add(record);
    }
    textSave.requireSameHistory();

    final CompositeChange missingInHistory = findDifference(textSave.game, original);
    if (!missingInHistory.isEmpty()) {
      if (textSave.game.getHistory().getLastNode() instanceof Round) {
        // a round itself holds no changes
        textSave.add(history.writeEvent(EVENT_TITLE, null));
      }
      textSave.add(toJson(missingInHistory, original));
    }

    final GameRefResolver refs = new GameRefResolver(original);
    textSave.add(GameProgressRecord.write(refs));
    // not for the reader, which would only work out the same hashes again
    textSave.records.add(GameHashRecord.write(textSave.game));
    modernizeMovesToUndo(original);
    restartedBattles.addAll(restartRoundsWithOldSteps(original));
    for (final IDelegate delegate : original.getDelegates()) {
      textSave.add(TextGameDataWriter.delegateSection(delegate, refs));
    }
    textSave.add(TextGameDataFormat.endMarker());

    final List<String> differences = SavedGameDiff.betweenConverted(original, textSave.game);
    if (!differences.isEmpty()) {
      throw new IOException(
          "The text save would be another game: "
              + differences.stream().map(TextGameDataWriter::shorten).toList());
    }
    return IoUtils.writeToMemory(out -> TextGameDataWriter.writeLines(textSave.records, out));
  }

  /** The records so far, and the game that a reader has after them. */
  private static final class TextSave {
    private static final int RECORDS_BEFORE_HISTORY = 2;

    private final GameData game;
    private final TextGameDataReader reader;
    private final List<JsonObject> records = new ArrayList<>();

    private TextSave(final GameData start) {
      game = start;
      reader = new TextGameDataReader(start);
      records.add(TextGameDataWriter.header(start));
      records.add(GameStartRecord.write(start));
    }

    private void add(final JsonObject record) throws IOException {
      reader.apply(record);
      records.add(record);
    }

    /** Only until the first record that is not of the history. */
    private void requireSameHistory() throws IOException {
      if (!Iterables.elementsEqual(
          new HistoryRecords(new GameRefResolver(game)).writeAll(),
          Iterables.skip(records, RECORDS_BEFORE_HISTORY))) {
        throw new IOException("The text save would have another history");
      }
    }
  }

  private static GameData read(final byte[] javaSave) throws IOException {
    final GameData data = GameDataManager.readJavaSave(new ByteArrayInputStream(javaSave));
    // this option had another name, and the start screen renames it too
    data.getPlayerList()
        .getPlayers()
        .forEach(player -> data.getProperties().ensurePropertyPuIncomeBonusFor(player));
    return data;
  }

  /** Returns the game as it began on the installed map, with the options of {@code original}. */
  private static GameData startGame(final Path gameXml, final GameData original)
      throws IOException {
    final GameData start =
        GameParser.parseForOldSave(gameXml)
            .orElseThrow(() -> new IOException("Could not read the game " + gameXml));
    final JsonObject choices = new JsonObject();
    GameStartRecord.writeChoices(original, choices);
    GameStartRecord.readChoices(choices, start);
    return start;
  }

  /**
   * Looks at a copy of {@code from}. The original keeps its empty caches, eg: which units another
   * one can't target, as the game has them that someone else reads from the text.
   */
  private static CompositeChange findDifference(final GameData from, final GameData to) {
    final GameData copy =
        GameDataUtils.cloneGameData(from, GameDataManager.Options.builder().build()).orElseThrow();
    return GameDifference.between(copy, to);
  }

  private static JsonObject toJson(final CompositeChange change, final GameData data) {
    return new HistoryRecords(new GameRefResolver(data)).writeChange(change);
  }

  private static void modernizeMovesToUndo(final GameData data) {
    for (final IDelegate delegate : data.getDelegates()) {
      if (delegate instanceof IAbstractMoveDelegate<?> moveDelegate) {
        moveDelegate
            .getMovesMade()
            .forEach(move -> ((AbstractUndoableMove) move).modernizeChange(data));
      }
    }
  }

  private static List<String> restartRoundsWithOldSteps(final GameData data) {
    return data.getBattleDelegate().getBattleTracker().getPendingBattles(BattleType.NORMAL).stream()
        .filter(
            battle -> battle instanceof MustFightBattle fight && fight.restartRoundIfStepsAreOld())
        .map(battle -> battle.getTerritory().getName())
        .toList();
  }
}
