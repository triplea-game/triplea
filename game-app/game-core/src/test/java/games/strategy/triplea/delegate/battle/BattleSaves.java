package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.data.serializer.SaveFields;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.display.IDisplay;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.history.IDelegateHistoryWriter;
import games.strategy.engine.player.Player;
import games.strategy.triplea.delegate.ExecutionStack;
import games.strategy.triplea.delegate.IExecutable;
import games.strategy.triplea.delegate.StepDescription;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/** What the tests that play on from a save made in the middle of a battle have in common. */
@UtilityClass
public class BattleSaves {
  /** Where the steps come from that a battle still has to run. */
  enum Steps {
    FROM_THE_SAVE,
    /** Created again from the text of the ones from the save. */
    CREATED_AGAIN,
    /** From a text save, in which the whole battle and its tracker are read again. */
    FROM_TEXT
  }

  public static GameData loadSave(final String fileName) throws IOException {
    try (InputStream save = BattleSaves.class.getResourceAsStream("/save-games/" + fileName)) {
      return GameDataManager.loadGame(save).orElseThrow();
    }
  }

  /** The fields that {@link BattleSavers} leaves out, and explains why. */
  static final Set<String> FIELDS_NOT_SAVED =
      Set.of(
          "AbstractBattle.headless",
          "AbstractBattle.dependentUnits",
          "AbstractBattle.amphibiousLandAttackers",
          "DependentBattle.attackingFrom",
          "MustFightBattle.defendingAa",
          "MustFightBattle.offensiveAa",
          "MustFightBattle.defendingAaTypes",
          "MustFightBattle.offensiveAaTypes",
          "StrategicBombingRaidBattle.targets");

  /**
   * Compares two battle trackers, or things in them, field by field. Returns a line for each
   * difference, but for the ignored fields, {@link #FIELDS_NOT_SAVED} and the history of the game,
   * which the tests don't write.
   */
  public static List<String> findDifferences(
      final Object expected, final Object actual, final String... ignoredFields) {
    return ObjectGraphDiff.between(
        expected,
        actual,
        Stream.of(Set.of(ignoredFields), FIELDS_NOT_SAVED, Set.of("GameData.gameHistory"))
            .flatMap(Set::stream)
            .toArray(String[]::new));
  }

  /** Replaces the steps that a battle still has to run with what is read from their text. */
  static void readStepsFromText(
      final AbstractBattle battle,
      final ExecutionStack stack,
      final Function<StepDescription, IExecutable> createStep) {
    final SaveFields out = new SaveFields(new GameRefResolver(battle.gameData));
    StepSavers.write(stack, battle, out);
    final JsonObject json = JsonParser.parseString(out.json().toString()).getAsJsonObject();
    StepSavers.read(new SaveFields(json, out.refs()), battle, stack, createStep);
  }

  /** Replaces all that the battle delegate knows with what is read when it is saved as text. */
  static void readFromText(final GameData gameData) {
    final BattleDelegate battleDelegate = gameData.getBattleDelegate();
    final JsonObject json =
        SaverSupport.writeNested(battleDelegate.saveState(), new GameRefResolver(gameData));
    battleDelegate.loadState(
        SaverSupport.readNested(
            JsonParser.parseString(json.toString()).getAsJsonObject(),
            new GameRefResolver(gameData)));
  }

  /**
   * Returns a bridge that adds to the events, in order, every line of the battle's history, every
   * question to a player, and every time that dice or casualties are shown. The players let the
   * engine pick their casualties, never retreat, send up every interceptor and bomb the first
   * target on offer.
   */
  static IDelegateBridge newRecordingBridge(final GamePlayer attacker, final List<String> events) {
    final IDelegateBridge bridge = newDelegateBridge(attacker);
    recordHistory(bridge, events);
    recordDisplay(bridge.getDisplayChannelBroadcaster(), events);
    recordQuestions(bridge.getRemotePlayer(), events);
    return bridge;
  }

  private static void recordHistory(final IDelegateBridge bridge, final List<String> events) {
    final IDelegateHistoryWriter historyWriter = mock(IDelegateHistoryWriter.class);
    doAnswer(invocation -> events.add(invocation.getArgument(0)))
        .when(historyWriter)
        .addChildToEvent(any());
    doAnswer(invocation -> events.add(invocation.getArgument(0)))
        .when(historyWriter)
        .addChildToEvent(any(), any());
    when(bridge.getHistoryWriter()).thenReturn(historyWriter);
  }

  private static void recordDisplay(final IDisplay display, final List<String> events) {
    doAnswer(invocation -> events.add("Shows dice: " + invocation.<String>getArgument(1).strip()))
        .when(display)
        .notifyDice(any(), any());
    doAnswer(
            invocation ->
                events.add("Shows casualties: " + invocation.<String>getArgument(1).strip()))
        .when(display)
        .casualtyNotification(any(), any(), any(), any(), any(), any(), any());
  }

  private static void recordQuestions(final Player player, final List<String> events) {
    when(player.selectCasualties(
            any(),
            any(),
            anyInt(),
            anyString(),
            any(),
            any(),
            any(),
            any(),
            anyBoolean(),
            any(),
            any(),
            any(),
            any(),
            anyBoolean()))
        .thenAnswer(
            invocation -> {
              final Collection<Unit> selectFrom = invocation.getArgument(0);
              final int count = invocation.getArgument(2);
              final GamePlayer hit = invocation.getArgument(5);
              events.add(
                  String.format("%s: pick %d of %d?", hit.getName(), count, selectFrom.size()));
              return new CasualtyDetails(invocation.getArgument(10), false);
            });
    when(player.retreatQuery(any(), anyBoolean(), any(), any(), anyString()))
        .thenAnswer(
            invocation -> {
              events.add(invocation.getArgument(4));
              return Optional.empty();
            });
    when(player.selectUnitsQuery(any(), any(), anyString()))
        .thenAnswer(
            invocation -> {
              events.add(invocation.getArgument(2) + "?");
              return invocation.getArgument(1);
            });
    when(player.whatShouldBomberBomb(any(), any(), any()))
        .thenAnswer(
            invocation -> {
              events.add("What should the bomber bomb?");
              return invocation.<Collection<Unit>>getArgument(1).iterator().next();
            });
  }
}
