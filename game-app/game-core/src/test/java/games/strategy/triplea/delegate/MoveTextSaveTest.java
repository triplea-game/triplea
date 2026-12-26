package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.moveDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static games.strategy.triplea.delegate.battle.BattleSaves.findDifferences;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.properties.BooleanProperty;
import games.strategy.engine.data.properties.IEditableProperty;
import games.strategy.engine.data.serializer.GameDataOracle;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.history.IDelegateHistoryWriter;
import games.strategy.engine.player.Player;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.battle.casualty.CasualtySelector;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.invocation.InvocationOnMock;
import org.triplea.io.IoUtils;

/**
 * Plays the moves of a turn and saves the game at every roll of dice and every question.
 *
 * <pre>
 * (1) At each save, what the move delegate reads from its text equals what it has in the game,
 *     field by field.
 * (2) From each save, with the delegates as text and as Java, the turn plays on with the same questions, dice and
 *     history, and leaves the same game, moves and battles behind.
 * (3) So it does without a save, but for the cases of {@link #playsOnDifferentlyFromAnySave}.
 * </pre>
 */
class MoveTextSaveTest extends AbstractClientSettingTestCase {
  private enum Format {
    TEXT,
    JAVA
  }

  private static final String[] IGNORED_FIELDS = {
    // a random id
    "AbstractBattle.battleId",
    // hold the ids of battles
    "BattleTracker.battleRecords",
    // text holds them in the order in which the change adds them
    "AddUnits.units",
    "RemoveUnits.units"
  };

  /** The ids of the units repeat, because they decide which of several units is hit. */
  @BeforeEach
  void useRepeatableUnitIds() {
    final Random random = new Random(1);
    Unit.setIdSource(() -> new UUID(random.nextLong(), random.nextLong()));
  }

  @AfterEach
  void useRandomUnitIds() {
    Unit.setIdSource(null);
  }

  @Test
  void twoTypesOfAaInEachOfTwoTerritories() throws Exception {
    final GameData gameData = gameAtStep("britishCombatMove", TestMapGameData.REVISED);
    setProperty(Constants.CHOOSE_AA, true, gameData);
    makeAa("aaGun", "AA", Set.of("bomber", "fighter"), gameData);
    makeAa("armour", "Flak", Set.of("bomber", "fighter"), gameData);
    setOption("fighter", "movement", 6, gameData);
    final Territory uk = territory("United Kingdom", gameData);
    removeFrom(uk, List.copyOf(uk.getUnits()));
    add(3, "bomber", "British", uk);
    add(2, "fighter", "British", uk);
    final TurnInPlay turn =
        new TurnInPlay(
            gameData,
            List.of(1, 6, 6, 6, 6, 6, 1, 6, 6, 6, 6, 6, 1, 6, 6),
            List.of(
                data ->
                    new MoveDescription(
                        find("British", "United Kingdom", data),
                        route(
                            data,
                            "United Kingdom",
                            "6 Sea Zone",
                            "5 Sea Zone",
                            "Germany",
                            "Western Europe",
                            "7 Sea Zone"))));

    turn.playAndSave();

    assertThat(turn.saves)
        .extracting(Save::madeAt)
        .containsExactly(
            "roll",
            "selectCasualties",
            "roll",
            "selectCasualties",
            "roll",
            "roll",
            "selectCasualties");
    assertPlaysOnTheSameFromEverySave(turn);
  }

  /** The engine picks the bomber that is hit. The others may bomb the factory or fight. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void bombersThatFlyOverAaToAFactory(final boolean bombing) throws Exception {
    final GameData gameData = gameAtStep("britishCombatMove", TestMapGameData.REVISED);
    final Territory uk = territory("United Kingdom", gameData);
    removeFrom(uk, List.copyOf(uk.getUnits()));
    add(3, "bomber", "British", uk);
    final TurnInPlay turn =
        new TurnInPlay(
            gameData,
            List.of(6, 1, 6),
            List.of(
                data ->
                    new MoveDescription(
                        find("British", "United Kingdom", data),
                        route(data, "United Kingdom", "7 Sea Zone", "Western Europe", "Germany"))));
    turn.bombing = bombing;

    turn.playAndSave();

    assertThat(turn.saves).extracting(Save::madeAt).containsExactly("roll", "shouldBomberBomb");
    assertPlaysOnTheSameFromEverySave(turn);
  }

  /** Global 1940: a territory has several targets. */
  @Test
  void bombersThatChooseTheirTarget() throws Exception {
    final GameData gameData = gameAtStep("germansCombatMove", TestMapGameData.GLOBAL1940);
    final Territory start = territory("Holland Belgium", gameData);
    removeFrom(start, List.copyOf(start.getUnits()));
    add(2, "bomber", "Germans", start);
    setProperty(Constants.RAIDS_MAY_BE_PRECEEDED_BY_AIR_BATTLES, false, gameData);
    final TurnInPlay turn =
        new TurnInPlay(
            gameData,
            List.of(),
            List.of(
                data ->
                    new MoveDescription(
                        find("Germans", "Holland Belgium", data),
                        route(data, "Holland Belgium", "110 Sea Zone", "United Kingdom"))));

    turn.playAndSave();

    assertThat(turn.saves)
        .extracting(Save::madeAt)
        .containsExactly("shouldBomberBomb", "whatShouldBomberBomb");
    assertPlaysOnTheSameFromEverySave(turn);
  }

  /**
   * Infantry and an artillery are shot at while they board two transports, a submarine shoots at
   * the transports on their way, and those that are left land.
   */
  @Test
  void transportsWithTheirCargo() throws Exception {
    final GameData gameData = gameAtStep("britishCombatMove", TestMapGameData.REVISED);
    setProperty(Constants.CHOOSE_AA, true, gameData);
    setProperty(Constants.IGNORE_SUB_IN_MOVEMENT, true, gameData);
    setProperty(Constants.ALL_UNITS_CAN_ATTACK_FROM_CONTESTED_TERRITORIES, true, gameData);
    makeAa("aaGun", "AA", Set.of("infantry", "artillery"), gameData);
    makeAa("submarine", "Torpedo", Set.of("transport"), gameData);
    final Territory uk = territory("United Kingdom", gameData);
    final Territory sea = territory("6 Sea Zone", gameData);
    removeFrom(uk, List.copyOf(uk.getUnits()));
    removeFrom(sea, List.copyOf(sea.getUnits()));
    add(1, "aaGun", "Germans", uk);
    add(3, "infantry", "British", uk);
    add(1, "artillery", "British", uk);
    add(3, "transport", "British", sea);
    add(1, "submarine", "Germans", territory("3 Sea Zone", gameData));
    final TurnInPlay turn =
        new TurnInPlay(
            gameData,
            List.of(6, 1, 6, 6, 1, 6, 6),
            List.of(
                data -> {
                  final List<Unit> cargo = find("British", "United Kingdom", data);
                  final List<Unit> transports = find("British", "6 Sea Zone", data);
                  return new MoveDescription(
                      cargo,
                      route(data, "United Kingdom", "6 Sea Zone"),
                      Map.of(
                          cargo.get(0), transports.get(2),
                          cargo.get(1), transports.get(0),
                          cargo.get(2), transports.get(2),
                          cargo.get(3), transports.get(1)));
                },
                data ->
                    new MoveDescription(
                        find("British", "6 Sea Zone", data),
                        route(data, "6 Sea Zone", "3 Sea Zone", "4 Sea Zone"))));

    turn.playAndSave();

    assertThat(turn.saves)
        .extracting(Save::madeAt)
        .containsExactly("roll", "selectCasualties", "roll", "selectCasualties");
    assertPlaysOnTheSameFromEverySave(turn);
  }

  /** Each of three bombers carries an infantry over an AA gun. */
  @Test
  void airTransportsWithTheirParatroopers() throws Exception {
    final GameData gameData = gameAtStep("germanCombatMove", TestMapGameData.WW2V3_1941);
    setProperty(Constants.CHOOSE_AA, true, gameData);
    setProperty(Constants.AA_TERRITORY_RESTRICTED, false, gameData);
    setProperty(Constants.PARATROOPERS_CAN_ATTACK_DEEP_INTO_ENEMY_TERRITORY, true, gameData);
    makeAa("aaGun", "AA", Set.of("bomber"), gameData);
    final Territory germany = territory("Germany", gameData);
    germany.getOwner().getTechAttachment().setParatroopers("true");
    removeFrom(germany, List.copyOf(germany.getUnits()));
    add(3, "bomber", "Germans", germany);
    add(3, "infantry", "Germans", germany);
    add(1, "aaGun", "Russians", territory("East Poland", gameData));
    final TurnInPlay turn =
        new TurnInPlay(
            gameData,
            List.of(6, 1, 6),
            List.of(
                data -> {
                  final List<Unit> units = find("Germans", "Germany", data);
                  return new MoveDescription(
                      units,
                      route(data, "Germany", "Poland", "East Poland", "Belorussia"),
                      Map.of(),
                      Map.of(
                          units.get(0), List.of(units.get(3)),
                          units.get(1), List.of(units.get(4)),
                          units.get(2), List.of(units.get(5))));
                }));

    turn.playAndSave();

    assertThat(turn.saves).extracting(Save::madeAt).containsExactly("roll");
    assertPlaysOnTheSameFromEverySave(turn);
  }

  /** In edit mode, the player whose turn it is can move the units of any other. */
  @Test
  void bombersOfAnotherPlayerInEditMode() throws Exception {
    final GameData gameData = gameAtStep("britishCombatMove", TestMapGameData.REVISED);
    setProperty(Constants.EDIT_MODE, true, gameData);
    final Territory uk = territory("United Kingdom", gameData);
    removeFrom(uk, List.copyOf(uk.getUnits()));
    add(3, "bomber", "Americans", uk);
    final TurnInPlay turn =
        new TurnInPlay(
            gameData,
            List.of(6, 1, 6),
            List.of(
                data ->
                    new MoveDescription(
                        find("Americans", "United Kingdom", data),
                        route(
                            data,
                            "United Kingdom",
                            "7 Sea Zone",
                            "Western Europe",
                            "13 Sea Zone"))));

    turn.playAndSave();

    assertThat(turn.saves).extracting(Save::madeAt).containsExactly("roll", "selectCasualties");
    assertPlaysOnTheSameFromEverySave(turn);
  }

  private static void assertPlaysOnTheSameFromEverySave(final TurnInPlay turn) throws IOException {
    for (final Save save : turn.saves) {
      final String origin = String.format("save at %s, event %d", save.madeAt, save.eventCount);
      final TurnInPlay fromJava = turn.playOnFrom(save, Format.JAVA);
      final TurnInPlay fromText = turn.playOnFrom(save, Format.TEXT);

      assertThat(fromText.events).as(origin).isEqualTo(fromJava.events);
      assertThat(findDifferencesInGame(fromJava, fromText)).as(origin).isEmpty();
      final List<String> events = turn.events.subList(save.eventCount, turn.events.size());
      final List<String> differences = findDifferencesInGame(turn, fromText);
      if (playsOnDifferentlyFromAnySave(save)) {
        assertThat(fromText.events.equals(events) && differences.isEmpty())
            .as("%s plays on as without a save", origin)
            .isFalse();
      } else {
        assertThat(fromText.events).as(origin).isEqualTo(events);
        assertThat(differences).as(origin).isEmpty();
      }
    }
  }

  /**
   * Whether a move goes on in another way than without a save, whatever the format of the save: the
   * step that asked what to bomb starts over, so the player is first asked again whether to bomb.
   */
  private static boolean playsOnDifferentlyFromAnySave(final Save save) {
    return save.madeAt.equals("whatShouldBomberBomb");
  }

  private static List<String> findDifferencesInGame(
      final TurnInPlay expected, final TurnInPlay actual) {
    return findDifferences(
        List.of(
            expected.gameData,
            moveDelegate(expected.gameData).saveState(),
            expected.gameData.getBattleDelegate().saveState()),
        List.of(
            actual.gameData,
            moveDelegate(actual.gameData).saveState(),
            actual.gameData.getBattleDelegate().saveState()),
        IGNORED_FIELDS);
  }

  /** From a save, because a game right from its XML has parts that no save has. */
  private static GameData gameAtStep(final String step, final TestMapGameData map)
      throws IOException {
    final GameData gameData = load(save(map.getGameData()), Format.JAVA);
    while (!gameData.getSequence().getStep().getName().equals(step)) {
      gameData.getSequence().next();
    }
    return gameData;
  }

  private static byte[] save(final GameData gameData) throws IOException {
    return IoUtils.writeToMemory(out -> GameDataManager.saveGame(out, gameData));
  }

  private static GameData load(final byte[] save, final Format format) throws IOException {
    final GameData gameData = IoUtils.readFromMemory(save, GameDataManager::loadGame).orElseThrow();
    if (format == Format.TEXT) {
      GameDataOracle.readDelegatesFromText(gameData);
    }
    return gameData;
  }

  /** Lets a type of unit fire at these types when they move past it. */
  private static void makeAa(
      final String unitType,
      final String typeAa,
      final Set<String> targets,
      final GameData gameData)
      throws Exception {
    final Set<UnitType> targetTypes = new HashSet<>();
    for (final String target : targets) {
      targetTypes.add(gameData.getUnitTypeList().getUnitTypeOrThrow(target));
    }
    setOption(unitType, "isAAforFlyOverOnly", true, gameData);
    setOption(unitType, "typeAA", typeAa, gameData);
    setOption(unitType, "attackAA", 1, gameData);
    setOption(unitType, "maxAAattacks", -1, gameData);
    setOption(unitType, "targetsAA", targetTypes, gameData);
  }

  private static void setProperty(final String name, final boolean value, final GameData gameData) {
    final IEditableProperty<?> property =
        gameData.getProperties().getEditablePropertiesByName().get(name);
    if (property == null) {
      gameData.getProperties().set(name, value);
    } else {
      ((BooleanProperty) property).setValue(value);
    }
  }

  private static void setOption(
      final String unitType, final String option, final Object value, final GameData gameData)
      throws Exception {
    gameData
        .getUnitTypeList()
        .getUnitTypeOrThrow(unitType)
        .getUnitAttachment()
        .getPropertyOrThrow(option)
        .setValue(value);
  }

  private static void add(
      final int count, final String unitType, final String owner, final Territory territory) {
    final GameData gameData = territory.getData();
    addTo(
        territory,
        gameData
            .getUnitTypeList()
            .getUnitTypeOrThrow(unitType)
            .create(count, gameData.getPlayerList().getPlayerId(owner)));
  }

  private static List<Unit> find(
      final String owner, final String territory, final GameData gameData) {
    return territory(territory, gameData)
        .getMatches(Matches.unitIsOwnedBy(gameData.getPlayerList().getPlayerId(owner)));
  }

  private static Route route(final GameData gameData, final String... territories) {
    return new Route(Stream.of(territories).map(name -> territory(name, gameData)).toList());
  }

  /** A save made before the event with the index {@code eventCount}. */
  private record Save(String madeAt, int eventCount, int diceRolled, int movesMade, byte[] file) {}

  /**
   * The moves of a turn, with dice that are set beforehand. Any more are 6, and miss. The player
   * gives up the last of the units on offer, and bombs the last target.
   */
  @RequiredArgsConstructor
  private static class TurnInPlay {
    private final GameData gameData;
    private final List<Integer> dice;
    private final List<Function<GameData, MoveDescription>> moves;
    private boolean bombing = true;

    /** Every question, message, roll and line of the history, in order. */
    private final List<String> events = new ArrayList<>();

    private final List<Save> saves = new ArrayList<>();
    private boolean saving = false;
    private int diceRolled = 0;
    private int movesMade = 0;

    void playAndSave() {
      saving = true;
      play();
      assertThat(diceRolled).as("dice rolled").isEqualTo(dice.size());
    }

    TurnInPlay playOnFrom(final Save save, final Format format) throws IOException {
      final TurnInPlay resumed =
          new TurnInPlay(
              load(save.file, format),
              dice.subList(save.diceRolled, dice.size()),
              moves.subList(save.movesMade + 1, moves.size()));
      resumed.bombing = bombing;
      resumed.play();
      return resumed;
    }

    private void play() {
      moveDelegate(gameData).setDelegateBridgeAndPlayer(newBridge());
      // ends the move in progress, if there is one
      moveDelegate(gameData).start();
      for (final Function<GameData, MoveDescription> move : moves) {
        assertThat(moveDelegate(gameData).performMove(move.apply(gameData))).isEmpty();
        movesMade++;
      }
    }

    private IDelegateBridge newBridge() {
      final IDelegateBridge bridge =
          newDelegateBridge(gameData.getSequence().getStep().getPlayerId());
      final Player player = mock(Player.class, this::answer);
      when(bridge.getRemotePlayer()).thenReturn(player);
      when(bridge.getRemotePlayer(any())).thenReturn(player);
      whenGetRandom(bridge).thenAnswer(call -> roll(call.getArgument(1), call.getArgument(4)));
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

    private int[] roll(final int count, final String annotation) throws IOException {
      beforeEvent("roll");
      final int[] rolled = new int[count];
      for (int i = 0; i < count; i++) {
        rolled[i] = diceRolled < dice.size() ? dice.get(diceRolled) - 1 : 5;
        diceRolled++;
      }
      events.add(annotation);
      return rolled;
    }

    private Object answer(final InvocationOnMock call) throws Throwable {
      final String question = call.getMethod().getName();
      return switch (question) {
        case "confirmMoveInFaceOfAa" -> true;
        case "reportMessage" -> {
          events.add(call.getArgument(0));
          yield null;
        }
        case "selectCasualties" -> {
          beforeEvent(question);
          events.add(call.getArgument(3));
          final List<Unit> targets = List.copyOf(call.<Collection<Unit>>getArgument(0));
          final int hits = call.getArgument(2);
          yield new CasualtyDetails(
              targets.subList(targets.size() - hits, targets.size()), List.of(), false);
        }
        case "shouldBomberBomb" -> {
          beforeEvent(question);
          events.add(question);
          yield bombing;
        }
        case "whatShouldBomberBomb" -> {
          beforeEvent(question);
          events.add(question);
          yield List.copyOf(call.<Collection<Unit>>getArgument(1)).getLast();
        }
        default -> RETURNS_DEFAULTS.answer(call);
      };
    }

    private void beforeEvent(final String event) throws IOException {
      // This cache outlives a game, and decides which of several equal units is hit.
      CasualtySelector.clearOolCache();
      if (saving) {
        assertTextHoldsTheMoves(event);
        saves.add(new Save(event, events.size(), diceRolled, movesMade, save(gameData)));
      }
    }

    private void assertTextHoldsTheMoves(final String event) {
      final MoveExtendedDelegateState state =
          (MoveExtendedDelegateState) moveDelegate(gameData).saveState();
      final JsonObject json = SaverSupport.writeNested(state, new GameRefResolver(gameData));

      final MoveExtendedDelegateState read =
          (MoveExtendedDelegateState)
              SaverSupport.readNested(
                  JsonParser.parseString(json.toString()).getAsJsonObject(),
                  new GameRefResolver(gameData));

      assertThat(findDifferences(state, read, IGNORED_FIELDS)).as(event).isEmpty();
      assertThat(findSharing(read)).as(event).isEqualTo(findSharing(state));
    }
  }

  /** Returns for each step of the AA fire the numbers of the objects that it shares with others. */
  private static List<List<Integer>> findSharing(final MoveExtendedDelegateState state) {
    final AaInMoveUtil aaFire =
        ((AbstractMoveExtendedDelegateState) state.superState).tempMovePerformer.aaInMoveUtil;
    if (aaFire == null) {
      return List.of();
    }
    final Map<Object, Integer> numbers = new IdentityHashMap<>();
    return aaFire.executionStack.describeRemainingSteps().stream()
        .map(
            step ->
                step.shared().stream()
                    .map(object -> numbers.computeIfAbsent(object, o -> numbers.size()))
                    .toList())
        .toList();
  }
}
