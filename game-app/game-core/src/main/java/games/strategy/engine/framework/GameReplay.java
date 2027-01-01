package games.strategy.engine.framework;

import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.delegate.IDelegate;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

/**
 * Builds a game again from its map, by performing the changes in its history.
 *
 * <p>A game that was taken back by undoing changes, as for a save from the history, has the right
 * values, but lists its units in another order and has empty battle records. After a replay it is
 * the game that was played, so a text save needs only its history.
 */
@Slf4j
@UtilityClass
public class GameReplay {

  /**
   * Returns the replayed game, or empty if that is not possible, eg: because an older release
   * started the game, because its map is not installed in the same version any more, or because
   * something else than a change altered the game.
   */
  public static Optional<GameData> replay(final GameData data) {
    if (data.getGameXmlSha256() == null) {
      return Optional.empty();
    }
    try {
      final TextGameDataReader reader = new TextGameDataReader(OtherMapVersion.REFUSED);
      for (final JsonObject record : TextGameDataWriter.recordsSinceStart(data)) {
        reader.apply(record);
      }
      for (final IDelegate delegate : data.getDelegates()) {
        addDelegate(delegate, new GameRefResolver(data), reader);
      }
      reader.apply(TextGameDataFormat.endMarker());
      final GameData replayed = reader.finish();
      final List<String> differences = SavedGameDiff.betweenTakenBack(data, replayed);
      if (!differences.isEmpty()) {
        log.info("The replayed game is not the same: {}", differences);
        return Optional.empty();
      }
      return Optional.of(replayed);
    } catch (final IOException | RuntimeException e) {
      log.info("The game can't be replayed", e);
      return Optional.empty();
    }
  }

  /**
   * Adds a copy of {@code delegate}. If the game was taken back, the delegate can still refer to
   * units that were made later, eg: in moves to undo. They mean nothing to the replayed game, so
   * that gets a delegate as at the start of a game instead.
   */
  private static void addDelegate(
      final IDelegate delegate, final GameRefResolver refs, final TextGameDataReader reader)
      throws IOException {
    final JsonObject record = TextGameDataWriter.delegateSection(delegate, refs);
    try {
      reader.apply(record);
    } catch (final RuntimeException e) {
      log.info("Resetting the delegate '{}', as its state is of a later time", delegate, e);
      final IDelegate newDelegate =
          TextGameDataDelegates.newDelegate(TextGameDataDelegates.toLabel(delegate));
      newDelegate.initialize(delegate.getName(), delegate.getDisplayName());
      reader.apply(TextGameDataWriter.delegateSection(newDelegate, refs));
    }
  }
}
