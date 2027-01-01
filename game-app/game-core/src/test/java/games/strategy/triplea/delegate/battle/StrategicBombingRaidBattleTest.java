package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.Constants.DAMAGE_FROM_BOMBING_DONE_TO_UNITS_INSTEAD_OF_TERRITORIES;
import static games.strategy.triplea.Constants.PUS;
import static games.strategy.triplea.Constants.PU_CAP;
import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.bomber;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static games.strategy.triplea.delegate.MockDelegateBridge.withDiceValues;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.display.IDisplay;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.player.Player;
import games.strategy.engine.random.IRandomStats.DiceType;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.StepDescription;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.triplea.io.IoUtils;

/** Two German bombers raid the United Kingdom, one the factory and one the airfield. */
class StrategicBombingRaidBattleTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
  private final Territory unitedKingdom = territory("United Kingdom", gameData);
  private final Unit factory = unitIn(unitedKingdom, "factory_major");
  private final Unit airfield = unitIn(unitedKingdom, "airfield");
  private final List<Unit> bombers = bomber(gameData).create(2, germans(gameData));
  private final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
  private final AtomicReference<byte[]> save = new AtomicReference<>();

  /** Saves the game the first time it is called, like a player who saves at that moment. */
  private final Answer<Void> saveGame =
      invocation -> {
        if (save.get() == null) {
          save.set(IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData)));
        }
        return null;
      };

  private static Unit unitIn(final Territory territory, final String type) {
    return territory.getMatches(unit -> unit.getType().getName().equals(type)).get(0);
  }

  @BeforeEach
  void planRaid() {
    advanceToStep(bridge, "germansBattle");
    addTo(unitedKingdom, bombers);
    gameData
        .getBattleDelegate()
        .getBattleTracker()
        .addBattle(
            new Route(territory("Germany", gameData), unitedKingdom),
            bombers,
            true,
            germans(gameData),
            bridge,
            null,
            List.of(),
            Map.of(factory, Set.of(bombers.get(0)), airfield, Set.of(bombers.get(1))),
            true);
  }

  /** Every AA gun misses, and every bomber rolls a 1, which the map's bonus of 2 makes a 3. */
  private static void fightRaid(final GameData gameData, final IDelegateBridge bridge) {
    whenGetRandom(bridge)
        .thenAnswer(
            invocation -> {
              final int[] rolls = new int[invocation.<Integer>getArgument(1)];
              Arrays.fill(rolls, invocation.getArgument(3) == DiceType.BOMBING ? 0 : 5);
              return rolls;
            });
    gameData
        .getBattleDelegate()
        .getBattleTracker()
        .getPendingBattle(territory("United Kingdom", gameData), BattleType.BOMBING_RAID)
        .fight(bridge);
  }

  private GameData loadSaveAndFinishRaid() throws Exception {
    final GameData loaded =
        IoUtils.readFromMemory(save.get(), GameDataManager::loadGame).orElseThrow();
    fightRaid(loaded, newDelegateBridge(germans(loaded)));
    return loaded;
  }

  @Test
  void damageCountsOnceWhenGameSavedAtTheDamageMessageIsLoaded() throws Exception {
    final Player attacker = bridge.getRemotePlayer();
    doAnswer(saveGame).when(attacker).reportMessage(anyString(), anyString());

    fightRaid(gameData, bridge);
    final GameData loaded = loadSaveAndFinishRaid();

    assertThat(factory.getUnitDamage()).isEqualTo(3);
    assertThat(airfield.getUnitDamage()).isEqualTo(3);
    assertThat(loaded.getUnits().get(factory.getId()).getUnitDamage()).isEqualTo(3);
    assertThat(loaded.getUnits().get(airfield.getId()).getUnitDamage()).isEqualTo(3);
  }

  @Test
  void damageCountsOnceWhenGameSavedAsTheDiceAreShownIsLoaded() throws Exception {
    final IDisplay display = bridge.getDisplayChannelBroadcaster();
    doAnswer(saveGame).when(display).bombingResults(any(), any(), anyInt());

    fightRaid(gameData, bridge);
    final GameData loaded = loadSaveAndFinishRaid();

    assertThat(loaded.getUnits().get(factory.getId()).getUnitDamage()).isEqualTo(3);
    assertThat(loaded.getUnits().get(airfield.getId()).getUnitDamage()).isEqualTo(3);
  }

  /** They remove the casualties so far from this collection, and fire at the rest. */
  @Test
  void olderVersionsThatLoadASaveFireAtTheAttackersOfTheTarget() {
    final var raid =
        (StrategicBombingRaidBattle)
            gameData
                .getBattleDelegate()
                .getBattleTracker()
                .getPendingBattle(unitedKingdom, BattleType.BOMBING_RAID);

    final var attackers = raid.new FireAa(factory).validAttackingUnitsForThisRoll;

    assertThat(attackers).containsExactly(bombers.get(0));
    assertThatCode(() -> attackers.removeAll(List.of())).doesNotThrowAnyException();
  }

  @Test
  void raidCostsAllItsPusWhenGameSavedAsTheDiceAreShownIsLoaded() throws Exception {
    gameData.getProperties().set(DAMAGE_FROM_BOMBING_DONE_TO_UNITS_INSTEAD_OF_TERRITORIES, false);
    // raids can cost the United Kingdom at most its production of 6 PUs per turn
    gameData.getProperties().set(PU_CAP, true);
    final int pusBefore = british(gameData).getResources().getQuantity(PUS);
    final IDisplay display = bridge.getDisplayChannelBroadcaster();
    doAnswer(saveGame).when(display).bombingResults(any(), any(), anyInt());

    fightRaid(gameData, bridge);
    final GameData loaded = loadSaveAndFinishRaid();

    assertThat(british(loaded).getResources().getQuantity(PUS)).isEqualTo(pusBefore - 6);
    assertThat(loaded.getMoveDelegate().pusAlreadyLost(territory("United Kingdom", loaded)))
        .isEqualTo(6);
  }

  @Test
  void attackerIsToldTheDamageToEachTarget() {
    final Player attacker = bridge.getRemotePlayer();

    fightRaid(gameData, bridge);

    verify(attacker)
        .reportMessage(
            "Bombing raid in United Kingdom rolls: 3 and causes: 3 damage to unit: factory_major",
            "Bombing raid causes 3 damage to factory_major");
    verify(attacker)
        .reportMessage(
            "Bombing raid in United Kingdom rolls: 3 and causes: 3 damage to unit: airfield",
            "Bombing raid causes 3 damage to airfield");
  }

  /**
   * Two bombers attack the factory and two the airfield, each target fires its own AA, and the raid
   * is interrupted twice. By then every kind of step has been on the stack.
   */
  @Test
  void interruptedRaidGoesOnWithStepsCreatedFromTheirDescriptions() {
    final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
    final Territory uk = territory("United Kingdom", gameData);
    final Unit factory = onlyUnitOfType("factory_major", uk);
    final Unit airfield = onlyUnitOfType("airfield", uk);
    final List<Unit> bombers = bomber(gameData).create(4, germans(gameData));
    addTo(uk, bombers);
    final BattleTracker battleTracker = new BattleTracker();
    final StrategicBombingRaidBattle raid =
        new StrategicBombingRaidBattle(uk, gameData, germans(gameData), battleTracker);
    raid.addAttackChange(
        new Route(territory("Germany", gameData), uk),
        bombers,
        Map.of(
            factory, new HashSet<>(bombers.subList(0, 2)),
            airfield, new HashSet<>(bombers.subList(2, 4))));
    battleTracker
        .getBattleRecords()
        .addBattle(germans(gameData), raid.getBattleId(), uk, raid.getBattleType());
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    whenGetRandom(bridge)
        .thenThrow(new IllegalStateException("interrupted at the first AA roll"))
        .thenAnswer(withDiceValues(1, 6))
        .thenAnswer(withDiceValues(1, 6))
        .thenThrow(new IllegalStateException("interrupted at the bombing roll"))
        .thenAnswer(withDiceValues(3))
        .thenAnswer(withDiceValues(3));

    assertThatThrownBy(() -> raid.fight(bridge)).hasMessage("interrupted at the first AA roll");
    final List<StepDescription> stepsAtAaRoll = raid.getStack().describeRemainingSteps();
    raid.getStack().resumeFrom(stepsAtAaRoll, raid::createStep);
    assertThatThrownBy(() -> raid.fight(bridge)).hasMessage("interrupted at the bombing roll");
    final List<StepDescription> stepsAtBombingRoll = raid.getStack().describeRemainingSteps();
    raid.getStack().resumeFrom(stepsAtBombingRoll, raid::createStep);
    raid.fight(bridge);

    assertThat(stepsAtAaRoll)
        .extracting(StepDescription::name)
        .containsExactly(
            "AA_ROLL",
            "AA_SELECT_CASUALTIES",
            "AA_NOTIFY_CASUALTIES",
            "AA_REMOVE_HITS",
            "AA_FIRE",
            "BOMBING",
            "POST_BOMBING",
            "END");
    assertThat(stepsAtBombingRoll)
        .extracting(StepDescription::name)
        .containsExactly("BOMBING_ROLL", "BOMBING_FIND_COST", "POST_BOMBING", "END");
    assertThat(uk.getMatches(Matches.unitIsOwnedBy(germans(gameData)))).hasSize(2);
    // the die plus the bombers' bonus of 2
    assertThat(factory.getUnitDamage()).isEqualTo(5);
    assertThat(airfield.getUnitDamage()).isEqualTo(5);
  }

  private static Unit onlyUnitOfType(final String unitType, final Territory territory) {
    final List<Unit> units =
        territory.getMatches(unit -> unit.getType().getName().equals(unitType));
    assertThat(units).hasSize(1);
    return units.get(0);
  }
}
