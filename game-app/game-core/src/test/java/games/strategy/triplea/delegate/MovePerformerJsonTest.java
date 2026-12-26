package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.GameDataTestUtil.moveDelegate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Writes and reads the move of a save that was made while the first of several AA guns fired at it.
 * {@link MoveTextSaveTest} plays such moves on.
 */
class MovePerformerJsonTest extends AbstractClientSettingTestCase {
  private GameData gameData;
  private AbstractMoveExtendedDelegateState state;

  @BeforeEach
  void loadMoveInProgress() throws Exception {
    try (InputStream save =
        getClass().getResourceAsStream("/save-games/2026-12_minimap_move_before_aa_roll.tsvg")) {
      gameData = GameDataManager.loadGame(save).orElseThrow();
    }
    state =
        (AbstractMoveExtendedDelegateState)
            ((MoveExtendedDelegateState) moveDelegate(gameData).saveState()).superState;
  }

  /** Some of the fields have no value yet when the first AA gun fires. */
  @Test
  void everyFieldIsReadAsItWas() {
    final List<Unit> planes = List.copyOf(state.tempMovePerformer.currentMove.getUnits());
    state.tempMovePerformer.arrivingUnits = planes.subList(0, 2);
    state.tempMovePerformer.airTransportDependents =
        Map.of(planes.get(0), Set.of(planes.get(1), planes.get(2)), planes.get(3), Set.of());
    state.tempMovePerformer.aaInMoveUtil.casualties = planes.subList(2, 4);
    getDiceHolder(state).set(new DiceRoll(List.of(new Die(3)), 1, 0.5, "Italians"));

    final AbstractMoveExtendedDelegateState read = read(write());

    assertThat(ObjectGraphDiff.between(state, read, "GameData.gameHistory")).isEmpty();
  }

  @Test
  void missingFieldIsRefused() {
    final JsonObject json = write();
    forEachFieldOfTheMove(
        json,
        (field, object) -> {
          final JsonElement value = object.remove(field);
          assertRefused("without " + field, object, json);
          object.add(field, value);
        });
  }

  @Test
  void unknownNameIsRefused() {
    final JsonObject json = write();
    forEachFieldOfTheMove(
        json,
        (field, object) -> {
          if (object.get(field) instanceof JsonPrimitive value && value.isString()) {
            assertRefusedWith(field, new JsonPrimitive("unknown"), object, json);
          }
        });
  }

  @Test
  void unknownMoveIsRefused() {
    final JsonObject json = write();

    assertRefusedWith("currentMove", new JsonPrimitive(1), getMove(json), json);
  }

  /** The game itself is known, but nothing in a move is a game. */
  @Test
  void referenceToAnotherTypeOfEntityIsRefused() {
    final JsonObject json = write();
    final JsonObject game = new JsonObject();
    game.addProperty("kind", "GAME_DATA");
    game.addProperty("id", "");
    final JsonArray games = new JsonArray();
    games.add(game);
    forEachFieldOfTheMove(
        json,
        (field, object) -> {
          if (isReference(object.get(field))) {
            assertRefusedWith(field, game, object, json);
          } else if (object.get(field) instanceof JsonArray array
              && !array.isEmpty()
              && isReference(array.get(0))) {
            assertRefusedWith(field, games, object, json);
          }
        });
  }

  /** The first step to run rolls dice. It needs a territory, two lists of units and the dice. */
  @Test
  void sharedObjectOfAnotherTypeIsRefused() {
    final JsonObject json = write();
    final JsonObject step =
        getMove(json).getAsJsonObject("aaFire").getAsJsonArray("steps").get(0).getAsJsonObject();
    assertThat(step.get("name").getAsString()).isEqualTo("ROLL_DICE");
    for (int i = 0; i < 4; i++) {
      final JsonArray positions = step.getAsJsonArray("shared").deepCopy();
      positions.set(i, positions.get(i == 0 ? 1 : 0));

      assertRefusedWith("shared", positions, step, json);
    }
  }

  /** No save has the first step of a move, because it asks nobody anything. */
  @ParameterizedTest
  @EnumSource
  void stepOfEachKindIsCreatedAgain(final MovePerformer.StepKind kind) {
    final MovePerformer performer = state.tempMovePerformer;
    // the last step needs all that any of them needs
    final List<Object> shared =
        performer.executionStack.describeRemainingSteps().getLast().shared();

    final IExecutable step = performer.createStep(new StepDescription(kind, shared));

    assertThat(((DescribableStep) step).describe().name()).isEqualTo(kind.name());
  }

  /**
   * A field that is new in one of these classes needs a line in {@link MovePerformerJson}, both to
   * write and to read it. Then add it here.
   */
  @Test
  void fieldsAreUnchanged() {
    assertThat(getSavedFields(MovePerformer.class))
        .containsExactlyInAnyOrder(
            "aaInMoveUtil",
            "airTransportDependents",
            "arrivingUnits",
            "currentMove",
            "executionStack");
    assertThat(getSavedFields(AaInMoveUtil.class))
        .containsExactlyInAnyOrder("casualties", "executionStack");
  }

  private static List<String> getSavedFields(final Class<?> type) {
    return Stream.of(type.getDeclaredFields())
        .filter(field -> !Modifier.isStatic(field.getModifiers()))
        .filter(field -> !Modifier.isTransient(field.getModifiers()))
        .map(Field::getName)
        .toList();
  }

  @SuppressWarnings("unchecked")
  private static AtomicReference<DiceRoll> getDiceHolder(
      final AbstractMoveExtendedDelegateState state) {
    return state
        .tempMovePerformer
        .aaInMoveUtil
        .executionStack
        .describeRemainingSteps()
        .get(0)
        .getShared(AtomicReference.class);
  }

  private JsonObject write() {
    final JsonObject json = SaverSupport.writeNested(state, new GameRefResolver(gameData));
    return JsonParser.parseString(json.toString()).getAsJsonObject();
  }

  private AbstractMoveExtendedDelegateState read(final JsonObject json) {
    return (AbstractMoveExtendedDelegateState)
        SaverSupport.readNested(json, new GameRefResolver(gameData));
  }

  private static JsonObject getMove(final JsonObject json) {
    return json.getAsJsonObject("state").getAsJsonObject("tempMovePerformer");
  }

  private static void forEachFieldOfTheMove(
      final JsonObject json, final BiConsumer<String, JsonObject> action) {
    action.accept("tempMovePerformer", json.getAsJsonObject("state"));
    forEachField(getMove(json), action);
  }

  private static void forEachField(
      final JsonElement json, final BiConsumer<String, JsonObject> action) {
    if (json instanceof JsonArray array) {
      array.forEach(element -> forEachField(element, action));
    } else if (json instanceof JsonObject object) {
      for (final String field : List.copyOf(object.keySet())) {
        action.accept(field, object);
        forEachField(object.get(field), action);
      }
    }
  }

  private static boolean isReference(final JsonElement json) {
    return json instanceof JsonObject object && object.has("kind");
  }

  private void assertRefusedWith(
      final String field, final JsonElement value, final JsonObject object, final JsonObject json) {
    final JsonElement original = object.get(field);
    object.add(field, value);
    assertRefused("with this " + field, object, json);
    object.add(field, original);
  }

  private void assertRefused(final String change, final JsonObject object, final JsonObject json) {
    assertThatThrownBy(() -> read(json), "%s: %s", change, object)
        .isInstanceOf(RuntimeException.class)
        .isNotInstanceOf(NullPointerException.class);
  }
}
