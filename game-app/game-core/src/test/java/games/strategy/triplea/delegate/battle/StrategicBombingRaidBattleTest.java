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
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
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
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Arrays;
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
}
