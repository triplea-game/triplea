package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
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
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.serializer.GameDataOracle;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.history.IDelegateHistoryWriter;
import games.strategy.engine.player.Player;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.ExecutionStack;
import games.strategy.triplea.delegate.StepDescription;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.battle.StrategicBombingRaidBattle.FireAa;
import games.strategy.triplea.delegate.battle.casualty.CasualtySelector;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.triplea.io.IoUtils;

/**
 * Plays whole battles and saves the game at every roll of dice and every question to a player.
 *
 * <pre>
 * (1) At each save, the battle tracker read from its text equals the one in the game, field by
 *     field.
 * (2) From each save, with the delegates as text and as Java, the battle plays on with the same questions, dice and
 *     history as without a save, and leaves the same game and battle tracker behind.
 * </pre>
 */
class BattleTextSaveTest extends AbstractClientSettingTestCase {
  private enum Format {
    TEXT,
    JAVA
  }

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
  void raidWithTheSameAaForAllBombers() throws Exception {
    final GameData gameData = gameAtStep("britishBattle", TestMapGameData.REVISED);
    final Territory germany = territory("Germany", gameData);
    final List<Unit> bombers = add(3, "bomber", "British", germany);
    addRaid(territory("United Kingdom", gameData), germany, bombers, null, true);
    final BattleInPlay raid =
        new BattleInPlay(gameData, germany, BattleType.BOMBING_RAID, List.of(6, 1, 6, 4, 5));

    raid.fightAndSave();

    assertThat(raid.saves).extracting(Save::madeAt).containsOnly("roll", "confirmOwnCasualties");
    assertPlaysOnTheSameFromEverySave(raid);
  }

  /** Global 1940: the factory and the airfield each fire their own AA at their attackers. */
  @Test
  void raidWithAaOfEachTarget() throws Exception {
    final GameData gameData = gameAtStep("germansBattle", TestMapGameData.GLOBAL1940);
    final Territory uk = territory("United Kingdom", gameData);
    final List<Unit> bombers = add(5, "bomber", "Germans", uk);
    final Map<Unit, Set<Unit>> attackersByTarget =
        Map.of(
            findUnit("factory_major", uk), Set.copyOf(bombers.subList(0, 3)),
            findUnit("airfield", uk), Set.copyOf(bombers.subList(3, 5)));
    addRaid(territory("Germany", gameData), uk, bombers, attackersByTarget, true);
    final BattleInPlay raid =
        new BattleInPlay(gameData, uk, BattleType.BOMBING_RAID, List.of(6, 1, 6, 1, 6, 4, 5, 3));

    raid.fightAndSave();

    assertThat(raid.saves).extracting(Save::madeAt).containsOnly("roll", "confirmOwnCasualties");
    assertPlaysOnTheSameFromEverySave(raid);
  }

  @Test
  void airBattleOfTwoRounds() throws Exception {
    final GameData gameData = gameAtStep("russianBattle", TestMapGameData.AIR_BATTLE);
    gameData.getProperties().set(Constants.RAIDS_MAY_BE_PRECEEDED_BY_AIR_BATTLES, true);
    gameData
        .getProperties()
        .set(Constants.DAMAGE_FROM_BOMBING_DONE_TO_UNITS_INSTEAD_OF_TERRITORIES, true);
    gameData.getProperties().set(Constants.AIR_BATTLE_ROUNDS, 2);
    gameData.getProperties().set(Constants.AIR_BATTLE_ATTACKERS_CAN_RETREAT, true);
    gameData.getProperties().set(Constants.AIR_BATTLE_DEFENDERS_CAN_RETREAT, true);
    setOption("fighter", "canIntercept", true, gameData);
    setOption("fighter", "canEscort", true, gameData);
    final Territory site = territory("blue capitol", gameData);
    removeFrom(site, List.copyOf(site.getUnits()));
    add(2, "factory", "Italians", site);
    add(2, "fighter", "Italians", site);
    final List<Unit> planes = new ArrayList<>(add(1, "bomber", "Russians", site));
    planes.addAll(add(2, "fighter", "Russians", site));
    addRaid(territory("red capitol", gameData), site, planes, null, false);
    final BattleInPlay battle =
        new BattleInPlay(gameData, site, BattleType.AIR_RAID, List.of(1, 6, 2, 6, 6, 6));

    battle.fightAndSave();

    assertThat(battle.saves)
        .extracting(Save::madeAt)
        .containsOnly(
            "selectUnitsQuery",
            "roll",
            "confirmOwnCasualties",
            "selectCasualties",
            "retreatQuery",
            "whatShouldBomberBomb");
    assertPlaysOnTheSameFromEverySave(battle);
  }

  /** Both sides have AA, a battleship bombards, and the tanks fire apart from the artillery. */
  @Test
  void landBattleWithAaBombardmentAndSuicideUnits() throws Exception {
    final GameData gameData = gameAtStep("russianBattle", TestMapGameData.MINIMAP);
    setOption("aaGun", "offensiveAttackAA", 1, gameData);
    setOption("artillery", "isSuicideOnHit", true, gameData);
    final Territory site = territory("blue south 2", gameData);
    removeFrom(site, List.copyOf(site.getUnits()));
    add(1, "aaGun", "Italians", site);
    add(1, "fighter", "Italians", site);
    add(4, "infantry", "Italians", site);
    final List<Unit> attackers = new ArrayList<>(add(1, "aaGun", "Russians", site));
    attackers.addAll(add(1, "fighter", "Russians", site));
    attackers.addAll(add(2, "armour", "Russians", site));
    attackers.addAll(add(1, "artillery", "Russians", site));
    addBattle(territory("red south 2", gameData), site, attackers);
    final Unit battleship = add(1, "battleship", "Russians", findSeaNextTo(site)).get(0);
    getTracker(gameData).getPendingBattle(site, BattleType.NORMAL).addBombardingUnit(battleship);
    final BattleInPlay battle =
        new BattleInPlay(
            gameData, site, BattleType.NORMAL, List.of(1, 1, 4, 3, 4, 2, 6, 3, 6, 3, 4, 6));

    battle.fightAndSave();

    assertThat(battle.saves)
        .extracting(Save::madeAt)
        .containsOnly("roll", "confirmOwnCasualties", "retreatQuery");
    assertPlaysOnTheSameFromEverySave(battle);
  }

  /** In a round, both sides hit with the same die. The Italian submarine submerges. */
  @Test
  void seaBattleWithFirstStrikeSubmergingAndSameLuck() throws Exception {
    final GameData gameData = gameAtStep("russianBattle", TestMapGameData.MINIMAP);
    gameData.getProperties().set(Constants.SUBMERSIBLE_SUBS, true);
    gameData.getProperties().set(Constants.LOW_LUCK, true);
    gameData.getProperties().set(Constants.SAME_LUCK, true);
    setOption("battleship", "isFirstStrike", true, gameData);
    setOption("battleship", "hitPoints", 2, gameData);
    final Territory site = territory("sea zone 1", gameData);
    add(3, "submarine", "Italians", site);
    add(1, "carrier", "Italians", site);
    add(2, "fighter", "Italians", site);
    final List<Unit> attackers = new ArrayList<>(add(1, "submarine", "Russians", site));
    attackers.addAll(add(1, "battleship", "Russians", site));
    attackers.addAll(add(2, "fighter", "Russians", site));
    addBattle(findSeaNextTo(site), site, attackers);
    final BattleInPlay battle =
        new BattleInPlay(gameData, site, BattleType.NORMAL, List.of(4, 6, 6, 6, 6, 4, 4, 4));

    battle.fightAndSave();

    assertThat(battle.saves)
        .extracting(Save::madeAt)
        .containsOnly("roll", "selectCasualties", "confirmOwnCasualties", "retreatQuery");
    assertPlaysOnTheSameFromEverySave(battle);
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

  private static List<Unit> add(
      final int count, final String unitType, final String owner, final Territory territory) {
    final GameData gameData = territory.getData();
    final List<Unit> units =
        gameData
            .getUnitTypeList()
            .getUnitTypeOrThrow(unitType)
            .create(count, gameData.getPlayerList().getPlayerId(owner));
    addTo(territory, units);
    return units;
  }

  private static Unit findUnit(final String unitType, final Territory territory) {
    return territory.getMatches(unit -> unit.getType().getName().equals(unitType)).get(0);
  }

  private static Territory findSeaNextTo(final Territory territory) {
    return territory.getData().getMap().getNeighbors(territory).stream()
        .filter(Territory::isWater)
        .findFirst()
        .orElseThrow();
  }

  private static void addRaid(
      final Territory from,
      final Territory site,
      final List<Unit> planes,
      final Map<Unit, Set<Unit>> attackersByTarget,
      final boolean airBattleCompleted) {
    final GamePlayer attacker = planes.get(0).getOwner();
    getTracker(site.getData())
        .addBattle(
            new Route(from, site),
            planes,
            true,
            attacker,
            newDelegateBridge(attacker),
            null,
            List.of(),
            attackersByTarget,
            airBattleCompleted);
  }

  private static void addBattle(
      final Territory from, final Territory site, final List<Unit> attackers) {
    final GamePlayer attacker = attackers.get(0).getOwner();
    getTracker(site.getData())
        .addBattle(
            new Route(from, site),
            attackers,
            attacker,
            newDelegateBridge(attacker),
            null,
            List.of());
  }

  private static BattleTracker getTracker(final GameData gameData) {
    return gameData.getBattleDelegate().getBattleTracker();
  }

  private static void assertPlaysOnTheSameFromEverySave(final BattleInPlay battle)
      throws IOException {
    // the raid that follows an air battle gets a random id
    final String[] randomFields =
        battle.battleType == BattleType.AIR_RAID
            ? new String[] {"AbstractBattle.battleId", "BattleTracker.battleRecords"}
            : new String[0];
    for (final Save save : battle.saves) {
      for (final Format format : Format.values()) {
        final GameData loaded = load(save.file, format);
        final BattleInPlay resumed =
            new BattleInPlay(
                loaded,
                territory(battle.site.getName(), loaded),
                battle.battleType,
                battle.dice.subList(save.diceRolled, battle.dice.size()));

        resumed.fight();

        final String origin =
            String.format("from %s save at %s, event %d", format, save.madeAt, save.eventCount);
        assertThat(resumed.events)
            .as(origin)
            .isEqualTo(battle.events.subList(save.eventCount, battle.events.size()));
        assertThat(findDifferences(battle.gameData, loaded)).as(origin).isEmpty();
        assertThat(findDifferences(getTracker(battle.gameData), getTracker(loaded), randomFields))
            .as(origin)
            .isEmpty();
      }
    }
  }

  /** A save made before the event with the index {@code eventCount}. */
  private record Save(String madeAt, int eventCount, int diceRolled, byte[] file) {}

  /**
   * A battle with dice that are set beforehand. The players take the casualties that the engine
   * proposes, submerge, but never retreat, send up every interceptor and bomb the first target.
   */
  @RequiredArgsConstructor
  private static class BattleInPlay {
    private final GameData gameData;
    private final Territory site;
    private final BattleType battleType;
    private final List<Integer> dice;

    /** Every question, roll and line of the history, in order. */
    private final List<String> events = new ArrayList<>();

    private final List<Save> saves = new ArrayList<>();
    private boolean saving = false;
    private int diceRolled = 0;

    void fightAndSave() {
      saving = true;
      fight();
    }

    void fight() {
      final BattleDelegate battleDelegate = gameData.getBattleDelegate();
      battleDelegate.setDelegateBridgeAndPlayer(newBridge());
      final String error = battleDelegate.fightBattle(site, battleType.isBombingRun(), battleType);
      assertThat(error).isNull();
      assertThat(diceRolled).as("dice rolled").isEqualTo(dice.size());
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
                if (call.getMethod().getReturnType() == void.class) {
                  events.add(call.getArgument(0));
                }
                return RETURNS_DEFAULTS.answer(call);
              });
      when(bridge.getHistoryWriter()).thenReturn(historyWriter);
      return bridge;
    }

    private int[] roll(final int count, final String annotation) throws IOException {
      // A step that rolls several times starts over when it is resumed from the second roll.
      if (events.isEmpty() || !events.getLast().startsWith(annotation)) {
        beforeEvent("roll");
      }
      final List<Integer> rolled = dice.subList(diceRolled, diceRolled + count);
      diceRolled += count;
      events.add(annotation + ": " + rolled);
      return rolled.stream().mapToInt(die -> die - 1).toArray();
    }

    private Object answer(final InvocationOnMock call) throws Throwable {
      final String question = call.getMethod().getName();
      return switch (question) {
        case "confirmOwnCasualties" -> {
          beforeEvent(question);
          events.add(question);
          yield null;
        }
        case "selectCasualties" -> {
          beforeEvent(question);
          events.add(call.getArgument(3));
          yield new CasualtyDetails(call.getArgument(10), false);
        }
        case "retreatQuery" -> {
          beforeEvent(question);
          final boolean submerge = call.getArgument(1);
          events.add(call.getArgument(4) + " " + call.getArgument(3));
          yield submerge ? Optional.of(site) : Optional.empty();
        }
        case "selectUnitsQuery" -> {
          beforeEvent(question);
          events.add(call.getArgument(2));
          yield List.copyOf(call.<Collection<Unit>>getArgument(1));
        }
        case "whatShouldBomberBomb" -> {
          beforeEvent(question);
          events.add(question);
          yield call.<Collection<Unit>>getArgument(1).iterator().next();
        }
        default -> RETURNS_DEFAULTS.answer(call);
      };
    }

    private void beforeEvent(final String event) throws IOException {
      // This cache outlives a game, and decides which of several equal units is hit.
      CasualtySelector.clearOolCache();
      if (saving) {
        assertTextHoldsTheBattle(event);
        saves.add(new Save(event, events.size(), diceRolled, save(gameData)));
      }
    }

    private void assertTextHoldsTheBattle(final String event) {
      final BattleExtendedDelegateState state =
          (BattleExtendedDelegateState) gameData.getBattleDelegate().saveState();
      final JsonObject json = SaverSupport.writeNested(state, new GameRefResolver(gameData));

      final BattleExtendedDelegateState read =
          (BattleExtendedDelegateState)
              SaverSupport.readNested(
                  JsonParser.parseString(json.toString()).getAsJsonObject(),
                  new GameRefResolver(gameData));

      assertThat(findDifferences(state, read)).as(event).isEmpty();
      assertThat(read.currentBattle)
          .isNotNull()
          .isSameAs(read.battleTracker.getPendingBattle(state.currentBattle.getBattleId()));
      assertThat(findSharing(read.currentBattle)).isEqualTo(findSharing(state.currentBattle));
    }
  }

  /** Returns for each step the numbers of the objects that it shares with others. */
  private static List<List<Integer>> findSharing(final IBattle battle) {
    final ExecutionStack stack =
        switch (battle) {
          case MustFightBattle normal -> normal.getStack();
          case AirBattle air -> air.getStack();
          case StrategicBombingRaidBattle raid -> raid.getStack();
          default -> throw new IllegalArgumentException("No steps: " + battle);
        };
    final Map<Object, Integer> numbers = new IdentityHashMap<>();
    if (battle instanceof StrategicBombingRaidBattle raid) {
      raid.targetsForAaFire.values().forEach(units -> numbers.put(units, numbers.size()));
    }
    final List<List<Integer>> sharing = new ArrayList<>();
    for (final StepDescription step : stack.describeRemainingSteps()) {
      final List<Object> shared = new ArrayList<>(step.shared());
      step.shared().stream()
          .filter(FireAa.class::isInstance)
          .forEach(aa -> shared.add(((FireAa) aa).validAttackingUnitsForThisRoll));
      sharing.add(
          shared.stream()
              .map(object -> numbers.computeIfAbsent(object, o -> numbers.size()))
              .toList());
    }
    return sharing;
  }
}
