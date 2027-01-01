package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.GameDataTestUtil.moveDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.serializer.GameDataOracle;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.history.IDelegateHistoryWriter;
import games.strategy.engine.player.Player;
import games.strategy.triplea.delegate.battle.BattleSaves;
import games.strategy.triplea.delegate.battle.casualty.CasualtySelector;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.invocation.InvocationOnMock;

/**
 * Plays on from saves made in the middle of a move, just before the first AA gun fired at it: from
 * the save as it is, and from a text save of the same game.
 *
 * <p>The save holds the steps still to run as Java objects. It finds a step's class by name (eg:
 * {@code AaInMoveUtil$1}, numbered by position in the source) and the values the step uses by the
 * names of the captured variables. Changing the first stops the save from opening. Changing the
 * second goes unnoticed until the step runs without its value, which is why these tests play the
 * move to its end.
 */
class MoveSaveTest extends AbstractClientSettingTestCase {
  private enum SavedAs {
    JAVA,
    TEXT
  }

  /**
   * Three bombers and two fighters fly over two territories, each with an AA gun and a tank that
   * fires as another type of AA.
   */
  @ParameterizedTest
  @EnumSource
  void planesFlyOnOverTheAaOfTwoTerritories(final SavedAs savedAs) throws Exception {
    final GameData gameData = loadSave("2026-12_minimap_move_before_aa_roll.tsvg", savedAs);
    final MoveInPlay move =
        new MoveInPlay(gameData, List.of(1, 6, 6, 6, 6, 6, 1, 6, 6, 6, 6, 6, 1, 6, 6));

    move.resume();

    assertThat(move.events)
        .containsExactly(
            "Italians roll AA dice in blue middle 2 : 1,6,6,6,6",
            "Select 1 casualties from AA fire in blue middle 2",
            "1 AA hits in blue middle 2",
            "1 bomber lost in blue middle 2",
            "Italians roll Flak dice in blue middle 2 : 6,1,6,6",
            "Select 1 casualties from Flak fire in blue middle 2",
            "1 Flak hits in blue middle 2",
            "1 bomber lost in blue middle 2",
            "Italians roll AA dice in blue middle 1 : 6,6,6",
            "No AA hits in blue middle 1",
            "Italians roll Flak dice in blue middle 1 : 1,6,6",
            "Select 1 casualties from Flak fire in blue middle 1",
            "1 Flak hits in blue middle 1",
            "1 bomber lost in blue middle 1");
    assertThat(moveDelegate(gameData).getMovesMade())
        .singleElement()
        .hasToString(
            "UndoableMove index;0 description: 2 fighters moved from red middle 2 to sea zone 1");
    assertThat(territory("sea zone 1", gameData).getUnits()).hasSize(2);
    assertThat(territory("red middle 2", gameData).getMatches(Matches.unitIsAir())).isEmpty();
  }

  /**
   * The player put the first and the third infantry on the second transport, the others on the
   * first. The third is hit.
   */
  @ParameterizedTest
  @EnumSource
  void infantryHitWhileLoadingLeavesTheOthersOnTheirTransports(final SavedAs savedAs)
      throws Exception {
    final GameData gameData = loadSave("2026-12_minimap_loading_before_aa_roll.tsvg", savedAs);
    final List<Unit> infantry = territory("red north 1", gameData).getMatches(Matches.unitIsLand());
    final MoveInPlay move = new MoveInPlay(gameData, List.of(6, 1, 6, 6));

    move.resume();

    final List<Unit> transports =
        territory("sea zone 1", gameData).getMatches(Matches.unitIsSeaTransport());
    assertThat(transports).hasSize(2);
    final List<Unit> loaded = territory("sea zone 1", gameData).getMatches(Matches.unitIsLand());
    assertThat(infantry.stream().filter(loaded::contains))
        .extracting(unit -> transports.indexOf(unit.getTransportedBy()))
        .containsExactly(1, 0, 0);
    assertThat(moveDelegate(gameData).getMovesMade())
        .singleElement()
        .hasToString(
            "UndoableMove index;0 description: 3 infantry moved from red north 1 to sea zone 1");
  }

  private static GameData loadSave(final String fileName, final SavedAs savedAs)
      throws IOException {
    final GameData gameData = BattleSaves.loadSave(fileName);
    if (savedAs == SavedAs.TEXT) {
      GameDataOracle.readDelegatesFromText(gameData);
    }
    return gameData;
  }

  /**
   * A move with dice that are set beforehand. The player gives up the last of the units on offer.
   */
  @RequiredArgsConstructor
  private static class MoveInPlay {
    private final GameData gameData;
    private final List<Integer> dice;

    /** Every question to the player, message and line of the history, in order. */
    private final List<String> events = new ArrayList<>();

    private int diceRolled = 0;

    void resume() {
      moveDelegate(gameData).setDelegateBridgeAndPlayer(newBridge());
      moveDelegate(gameData).start();
      assertThat(diceRolled).as("dice rolled").isEqualTo(dice.size());
    }

    private IDelegateBridge newBridge() {
      final IDelegateBridge bridge = newDelegateBridge(russians(gameData));
      final Player player = mock(Player.class, this::answer);
      when(bridge.getRemotePlayer()).thenReturn(player);
      when(bridge.getRemotePlayer(any())).thenReturn(player);
      whenGetRandom(bridge).thenAnswer(call -> roll(call.getArgument(1)));
      final IDelegateHistoryWriter historyWriter =
          mock(
              IDelegateHistoryWriter.class,
              call -> {
                events.add(call.getArgument(0));
                return null;
              });
      when(bridge.getHistoryWriter()).thenReturn(historyWriter);
      return bridge;
    }

    private int[] roll(final int count) {
      // This cache outlives a game, and decides which of several equal units is hit.
      CasualtySelector.clearOolCache();
      final List<Integer> rolled = dice.subList(diceRolled, diceRolled + count);
      diceRolled += count;
      return rolled.stream().mapToInt(die -> die - 1).toArray();
    }

    private Object answer(final InvocationOnMock call) throws Throwable {
      return switch (call.getMethod().getName()) {
        case "reportMessage" -> {
          events.add(call.getArgument(0));
          yield null;
        }
        case "selectCasualties" -> {
          events.add(call.getArgument(3));
          final List<Unit> targets = List.copyOf(call.<Collection<Unit>>getArgument(0));
          final int hits = call.getArgument(2);
          yield new CasualtyDetails(
              targets.subList(targets.size() - hits, targets.size()), List.of(), false);
        }
        default -> RETURNS_DEFAULTS.answer(call);
      };
    }
  }
}
