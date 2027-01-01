package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.bomber;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.moveDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.data.serializer.GameDataOracle;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.triplea.io.IoUtils;

class AbstractMoveStateSaverTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final Territory germany = territory("Germany", gameData);
  private final Territory poland = territory("Eastern Europe", gameData);
  private final List<Unit> units = List.copyOf(germany.getUnits());

  @Test
  void everyFieldOfTheMovesSurvives() {
    final UndoableMove first = new UndoableMove(units.subList(0, 2), new Route(germany, poland));
    first.addChange(ChangeFactory.removeUnits(germany, units.subList(0, 1)));
    first.addChange(ChangeFactory.addUnits(poland, units.subList(0, 1)));
    first.setDescription("2 units moved");
    first.addToConquered(poland);
    first.load(units.get(2));
    first.unload(units.get(3));
    final UndoableMove second = new UndoableMove(units.subList(0, 1), new Route(poland, germany));
    second.setIndex(1);
    second.setCantUndo("AA has fired");
    second.addDependency(first);
    final AbstractMoveExtendedDelegateState state = stateWith(first, second);

    final AbstractMoveExtendedDelegateState reloaded = reload(state);

    assertThat(ObjectGraphDiff.between(state, reloaded, "GameData.gameHistory")).isEmpty();
  }

  @Test
  void linkedMovesAreTheOnesInTheList() {
    final UndoableMove first = newMove();
    final UndoableMove second = newMove();
    second.addDependency(first);

    final List<UndoableMove> reloaded = reload(stateWith(first, second)).movesToUndo;

    assertThat(reloaded.get(0).getDependents()).containsExactly(reloaded.get(1));
    assertThat(reloaded.get(1).getDependencies()).containsExactly(reloaded.get(0));
    assertThat(reloaded.get(0).getReasonCantUndo()).isEqualTo("Move 2 must be undone first");
  }

  /** JSON readers limit the depth, and Java serialization runs out of stack. */
  @Test
  void longChainOfDependentMovesDoesNotNest() {
    final List<UndoableMove> moves = new ArrayList<>();
    for (int i = 0; i < 5000; i++) {
      final UndoableMove move = newMove();
      if (i > 0) {
        move.addDependency(moves.get(i - 1));
      }
      moves.add(move);
    }

    final List<UndoableMove> reloaded =
        reload(stateWith(moves.toArray(UndoableMove[]::new))).movesToUndo;

    assertThat(reloaded).hasSize(5000);
    assertThat(reloaded.get(4999).getDependencies()).containsExactly(reloaded.get(4998));
  }

  /**
   * An airborne move depends on earlier moves before its own steps run. If those fail, it never
   * gets into the list.
   */
  @Test
  void moveOutsideTheListStillBlocksTheOneItDependsOn() {
    final UndoableMove listed = newMove();
    final UndoableMove failed = newMove();
    failed.addDependency(listed);

    final List<UndoableMove> reloaded = reload(stateWith(listed)).movesToUndo;

    assertThat(reloaded).singleElement().matches(move -> !move.getCanUndo());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "id",
        "units",
        "change",
        "dependencies",
        "route",
        "description",
        "reasonCantUndo",
        "conquered",
        "loaded",
        "unloaded"
      })
  void moveWithoutOneOfItsFieldsIsRefused(final String field) {
    final JsonObject json = write(stateWith(newMove()));
    json.getAsJsonObject("state").getAsJsonArray("moves").get(0).getAsJsonObject().remove(field);

    assertThatThrownBy(() -> SaverSupport.readNested(json, new GameRefResolver(gameData)))
        .isInstanceOf(JsonParseException.class)
        .hasMessageStartingWith("No '" + field + "' in");
  }

  /**
   * Two bombers fly over the AA guns of two territories, and the game is saved while the first gun
   * fires. The first shot hits one bomber, the second misses.
   *
   * <p>The move depends on an earlier one before its steps run, as an airborne move does. So the
   * steps still to run and the list of moves must refer to the same move after loading.
   */
  @Test
  void moveInProgressEndsAsItDoesWithoutSaving() throws Exception {
    final Territory uk = territory("United Kingdom", gameData);
    addTo(uk, bomber(gameData).create(1, british(gameData)));
    final Collection<Unit> bombers = uk.getMatches(Matches.unitIsStrategicBomber());
    final Route route =
        new Route(
            uk,
            territory("6 Sea Zone", gameData),
            territory("5 Sea Zone", gameData),
            territory("Germany", gameData),
            territory("Western Europe", gameData),
            territory("7 Sea Zone", gameData));
    final IDelegateBridge bridge = newDelegateBridge(british(gameData));
    advanceToStep(bridge, "CombatMove");
    when(bridge.getRemotePlayer().confirmMoveInFaceOfAa(any())).thenReturn(true);
    moveDelegate(gameData).setDelegateBridgeAndPlayer(bridge);
    moveDelegate(gameData).start();
    final Route earlierRoute = new Route(uk, territory("Western Canada", gameData));
    moveDelegate(gameData).updateUndoableMoves(new UndoableMove(List.of(), earlierRoute));
    final AtomicReference<byte[]> save = new AtomicReference<>();
    whenGetRandom(bridge)
        .thenAnswer(
            invocation -> {
              moveDelegate(gameData)
                  .tempMovePerformer
                  .getCurrentMove()
                  .addDependency(moveDelegate(gameData).getMovesMade().get(0));
              save.set(IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData)));
              return new int[] {0, 4};
            })
        .thenReturn(new int[] {4});
    assertThat(moveDelegate(gameData).performMove(new MoveDescription(bombers, route))).isEmpty();

    final GameData reloaded =
        IoUtils.readFromMemory(save.get(), GameDataManager::loadGame).orElseThrow();
    GameDataOracle.readDelegatesFromText(reloaded);
    final IDelegateBridge reloadedBridge = newDelegateBridge(british(reloaded));
    whenGetRandom(reloadedBridge).thenReturn(new int[] {0, 4}).thenReturn(new int[] {4});
    moveDelegate(reloaded).setDelegateBridgeAndPlayer(reloadedBridge);
    moveDelegate(reloaded).start();

    assertThat(territory("7 Sea Zone", reloaded).getMatches(Matches.unitIsStrategicBomber()))
        .hasSize(1);
    assertThat(moveDelegate(reloaded).undoMove(0)).isEqualTo("Move 2 must be undone first");
    assertThat(moveDelegate(reloaded).undoMove(1))
        .isEqualTo("Move cannot be undone after AA has fired.");
    assertThat(
            ObjectGraphDiff.between(
                List.of(
                    gameData,
                    moveDelegate(gameData).saveState(),
                    gameData.getBattleDelegate().saveState()),
                List.of(
                    reloaded,
                    moveDelegate(reloaded).saveState(),
                    reloaded.getBattleDelegate().saveState()),
                // the mocked bridge writes no history
                "GameData.gameHistory",
                // saves leave out the values from the map
                "GameData.attachmentOrderAndValues",
                // another type of map after loading, with the same content
                "AllianceTracker.alliances"))
        .isEmpty();
  }

  private UndoableMove newMove() {
    return new UndoableMove(units.subList(0, 1), new Route(germany, poland));
  }

  private static AbstractMoveExtendedDelegateState stateWith(final UndoableMove... moves) {
    final AbstractMoveExtendedDelegateState state = new AbstractMoveExtendedDelegateState();
    state.movesToUndo = new ArrayList<>(List.of(moves));
    return state;
  }

  private JsonObject write(final AbstractMoveExtendedDelegateState state) {
    return SaverSupport.writeNested(state, new GameRefResolver(gameData));
  }

  /** Goes through text, as a save does. */
  private AbstractMoveExtendedDelegateState reload(final AbstractMoveExtendedDelegateState state) {
    return (AbstractMoveExtendedDelegateState)
        SaverSupport.readNested(
            JsonParser.parseString(write(state).toString()).getAsJsonObject(),
            new GameRefResolver(gameData));
  }
}
