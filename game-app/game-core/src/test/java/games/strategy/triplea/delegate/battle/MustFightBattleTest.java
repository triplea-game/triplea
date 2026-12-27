package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.artillery;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.britain;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.britishArtillery;
import static games.strategy.triplea.delegate.GameDataTestUtil.britishInfantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.carrier;
import static games.strategy.triplea.delegate.GameDataTestUtil.chinese;
import static games.strategy.triplea.delegate.GameDataTestUtil.factory;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.french;
import static games.strategy.triplea.delegate.GameDataTestUtil.germanBattleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.japan;
import static games.strategy.triplea.delegate.GameDataTestUtil.japaneseInfantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.move;
import static games.strategy.triplea.delegate.GameDataTestUtil.moveDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static games.strategy.triplea.delegate.GameDataTestUtil.unitType;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.MockDelegateBridge.thenGetRandomShouldHaveBeenCalled;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static games.strategy.triplea.delegate.MockDelegateBridge.withDiceValues;
import static games.strategy.triplea.delegate.MockDelegateBridge.withValues;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GameObjectInputStream;
import games.strategy.engine.data.GameObjectOutputStream;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.properties.IEditableProperty;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.display.IDisplay;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameObjectStreamFactory;
import games.strategy.engine.history.IDelegateHistoryWriter;
import games.strategy.triplea.Constants;
import games.strategy.triplea.attachments.RulesAttachment;
import games.strategy.triplea.attachments.TriggerAttachment;
import games.strategy.triplea.attachments.UnitSupportAttachment;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.delegate.GameDataTestUtil;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.MoveDelegate;
import games.strategy.triplea.delegate.data.BattleRecords;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.stubbing.Answer;
import org.triplea.io.IoUtils;
import org.triplea.java.collections.CollectionUtils;
import org.triplea.sound.ISound;
import org.triplea.sound.SoundPath;

class MustFightBattleTest extends AbstractClientSettingTestCase {
  @Test
  void testFightWithIsSuicideOnHit() {
    final GameData twwGameData = TestMapGameData.TWW.getGameData();

    // Create battle with 1 cruiser attacking 1 mine
    final GamePlayer usa = GameDataTestUtil.usa(twwGameData);
    final GamePlayer germany = GameDataTestUtil.germany(twwGameData);
    final Territory sz33 = territory("33 Sea Zone", twwGameData);
    addTo(sz33, GameDataTestUtil.americanCruiser(twwGameData).create(1, usa));
    final Territory sz40 = territory("40 Sea Zone", twwGameData);
    addTo(sz40, GameDataTestUtil.germanMine(twwGameData).create(1, germany));

    final IDelegateBridge bridge = performCombatMove(usa, sz33.getUnits(), new Route(sz33, sz40));
    final IBattle battle =
        AbstractMoveDelegate.getBattleTracker(twwGameData).getPendingNonBombingBattle(sz40);
    assertNotNull(battle);

    // Set first roll to hit (mine AA) and check that both units are killed
    whenGetRandom(bridge).thenAnswer(withValues(0));
    battle.fight(bridge);
    assertEquals(0, sz40.getUnitCollection().size());
    thenGetRandomShouldHaveBeenCalled(bridge, times(1));
  }

  @ParameterizedTest
  @DisplayName("Battle triggers fire for the battles that 'eachBattle' describes")
  @CsvSource({
    // once before the battle, before round 1 and round 2, once after the battle
    "Germany, before:eachBattle;before:eachBattleRound;after:eachBattle, Germany:ExiledAllies:any:Celebes, true, 4",
    "ExiledAllies, before:eachBattle;before:eachBattleRound;after:eachBattle, any:any:any:any, true, 4",
    "Usa, before:eachBattle;before:eachBattleRound;after:eachBattle, any:any:any:any, true, 0",
    "Germany, before:eachBattle;before:eachBattleRound;after:eachBattle, any:any:any:any, false, 0",
    "Germany, before:eachBattle;before:eachBattleRound;after:eachBattle, ExiledAllies:any:any:any, true, 0",
    "Germany, before:eachBattle;before:eachBattleRound;after:eachBattle, any:Usa:any:any, true, 0",
    "Germany, before:eachBattle;before:eachBattleRound;after:eachBattle, any:any:any:Java, true, 0",
    "Germany, before:eachBattleRound, any:any:2:any, true, 1",
    "Germany, before:eachBattleRound, any:any:1-2:any, true, 2",
    "Germany, before:eachBattleRound, any:any:3-9:any, true, 0",
    "Germany, before:eachBattle, any:any:2:any, true, 0",
    "Germany, after:eachBattle, any:any:2:any, true, 1",
  })
  void battleTriggersFireForTheBattlesTheyDescribe(
      final String triggerOwner,
      final String whens,
      final String eachBattle,
      final boolean useTriggers,
      final int timesFired)
      throws Exception {
    final GameData gameData = TestMapGameData.TWW.getGameData();
    gameData.getProperties().set(Constants.USE_TRIGGERS, useTriggers);
    final GamePlayer germany = GameDataTestUtil.germany(gameData);
    final Territory celebes = givenGermanInfantryAttacksCelebes(gameData);
    final GamePlayer owner = gameData.getPlayerList().getPlayerId(triggerOwner);
    givenBattleTriggerPayingOnePu(owner, List.of(whens.split(";")), eachBattle);
    final int pusBeforeBattle = owner.getResources().getQuantity(Constants.PUS);
    final IDelegateBridge bridge = newDelegateBridge(germany);
    battleDelegate(gameData).setDelegateBridgeAndPlayer(bridge);
    BattleDelegate.doInitialize(battleDelegate(gameData).getBattleTracker(), bridge);
    // only the defender rolls (German infantry attacks at 0): it misses in round 1 and hits in
    // round 2
    whenGetRandom(bridge).thenAnswer(withValues(11)).thenAnswer(withValues(0));

    AbstractMoveDelegate.getBattleTracker(gameData)
        .getPendingNonBombingBattle(celebes)
        .fight(bridge);

    assertThat(owner.getResources().getQuantity(Constants.PUS) - pusBeforeBattle)
        .as("PUs paid by the trigger, 1 each time it fires in the battle of 2 rounds")
        .isEqualTo(timesFired);
  }

  /**
   * 1 German infantry attacks 1 American infantry in Celebes, without low luck. The defender is
   * ExiledAllies, the owner of Celebes.
   */
  private static Territory givenGermanInfantryAttacksCelebes(final GameData gameData) {
    setPropertyValue(gameData, Constants.LOW_LUCK, false);
    final Territory celebes = territory("Celebes", gameData);
    celebes.getUnitCollection().clear();
    addTo(
        celebes, unitType("americanInfantry", gameData).create(1, GameDataTestUtil.usa(gameData)));
    addTo(
        celebes,
        GameDataTestUtil.germanInfantry(gameData).create(1, GameDataTestUtil.germany(gameData)));
    return celebes;
  }

  @ParameterizedTest
  @DisplayName("A battle goes on where it stopped when the dice roll of a trigger failed")
  // the trigger rolls before the battle, before round 1, before round 2 and after the battle
  @ValueSource(ints = {1, 2, 3, 4})
  void battleResumesAfterFailedTriggerRoll(final int failingRoll) throws Exception {
    final GameData gameData = TestMapGameData.TWW.getGameData();
    gameData.getProperties().set(Constants.USE_TRIGGERS, true);
    final GamePlayer germany = GameDataTestUtil.germany(gameData);
    final Territory celebes = givenGermanInfantryAttacksCelebes(gameData);
    givenBattleTriggerPayingOnePu(
        germany,
        List.of("before:eachBattle", "before:eachBattleRound", "after:eachBattle"),
        "any:any:any:any");
    germany
        .getAttachment("triggerAttachmentBattleTest")
        .getPropertyOrEmpty("chance")
        .orElseThrow()
        .setValue("1:2");
    final int pusBeforeBattle = germany.getResources().getQuantity(Constants.PUS);
    final IDelegateBridge bridge = newDelegateBridge(germany);
    battleDelegate(gameData).setDelegateBridgeAndPlayer(bridge);
    final BattleTracker battleTracker = battleDelegate(gameData).getBattleTracker();
    BattleDelegate.doInitialize(battleTracker, bridge);
    // the defender misses in round 1 and hits in round 2
    whenGetRandom(bridge).thenAnswer(withValues(11)).thenAnswer(withValues(0));
    // every roll of the trigger succeeds, but one loses its connection first
    final AtomicInteger triggerRolls = new AtomicInteger();
    when(bridge.getRandom(anyInt(), any(), any(), anyString()))
        .thenAnswer(
            invocation -> {
              if (triggerRolls.incrementAndGet() == failingRoll) {
                throw new IllegalStateException("connection lost");
              }
              return 0;
            });
    final IBattle battle = battleTracker.getPendingNonBombingBattle(celebes);

    assertThatThrownBy(() -> battle.fight(bridge)).hasMessage("connection lost");
    assertThat(battleTracker.getPendingNonBombingBattle(celebes))
        .as("the interrupted battle is still pending")
        .isSameAs(battle);
    battle.fight(bridge);

    assertThat(germany.getResources().getQuantity(Constants.PUS) - pusBeforeBattle)
        .as("PUs paid by the trigger: 1 for each of its 4 calls, the interrupted one included")
        .isEqualTo(4);
    assertThat(((MustFightBattle) battle).getStatus().getRound())
        .as("the step that ran again did not count a round twice")
        .isEqualTo(2);
    assertThat(battle.getWhoWon())
        .as("the defender hit in round 2")
        .isEqualTo(IBattle.WhoWon.DEFENDER);
    assertThat(battleTracker.getPendingNonBombingBattle(celebes))
        .as("the finished battle is no longer pending")
        .isNull();
  }

  @Test
  @DisplayName("A battle that was interrupted after its triggers fired does not fire them again")
  void battleResumedAfterTriggersFiredDoesNotFireThemAgain() throws Exception {
    final GameData gameData = TestMapGameData.TWW.getGameData();
    gameData.getProperties().set(Constants.USE_TRIGGERS, true);
    final GamePlayer germany = GameDataTestUtil.germany(gameData);
    final Territory celebes = givenGermanInfantryAttacksCelebes(gameData);
    givenBattleTriggerPayingOnePu(germany, List.of("before:eachBattle"), "any:any:any:any");
    final int pusBeforeBattle = germany.getResources().getQuantity(Constants.PUS);
    final IDelegateBridge bridge = newDelegateBridge(germany);
    battleDelegate(gameData).setDelegateBridgeAndPlayer(bridge);
    final BattleTracker battleTracker = battleDelegate(gameData).getBattleTracker();
    BattleDelegate.doInitialize(battleTracker, bridge);
    // the defender hits in round 1
    whenGetRandom(bridge).thenAnswer(withValues(0));
    // the battle starts a history event when it begins and again after its triggers fired; the
    // second one loses its connection
    final IDelegateHistoryWriter historyWriter = mock(IDelegateHistoryWriter.class);
    when(bridge.getHistoryWriter()).thenReturn(historyWriter);
    final AtomicInteger battleEvents = new AtomicInteger();
    doAnswer(
            invocation -> {
              if (battleEvents.incrementAndGet() == 2) {
                throw new IllegalStateException("connection lost");
              }
              return null;
            })
        .when(historyWriter)
        .startEvent(startsWith("Battle in"), any());
    final IBattle battle = battleTracker.getPendingNonBombingBattle(celebes);

    assertThatThrownBy(() -> battle.fight(bridge)).hasMessage("connection lost");
    battle.fight(bridge);

    assertThat(germany.getResources().getQuantity(Constants.PUS) - pusBeforeBattle)
        .as("PUs paid by the trigger: once, not again by the repeated step")
        .isEqualTo(1);
    assertThat(battle.getWhoWon())
        .as("the resumed battle was fought to its end")
        .isEqualTo(IBattle.WhoWon.DEFENDER);
  }

  @Test
  @DisplayName("A resumed battle keeps the trigger rolls that were made before the failed one")
  void battleResumedAfterFailedTriggerRollKeepsTheEarlierRolls() throws Exception {
    final GameData gameData = TestMapGameData.TWW.getGameData();
    gameData.getProperties().set(Constants.USE_TRIGGERS, true);
    final GamePlayer germany = GameDataTestUtil.germany(gameData);
    final Territory celebes = givenGermanInfantryAttacksCelebes(gameData);
    for (final String name : List.of("triggerAttachmentFirst", "triggerAttachmentSecond")) {
      givenBattleTriggerPayingOnePu(germany, name, List.of("before:eachBattle"), "any:any:any:any");
      germany.getAttachment(name).getPropertyOrEmpty("chance").orElseThrow().setValue("1:2");
    }
    final int pusBeforeBattle = germany.getResources().getQuantity(Constants.PUS);
    final IDelegateBridge bridge = newDelegateBridge(germany);
    battleDelegate(gameData).setDelegateBridgeAndPlayer(bridge);
    final BattleTracker battleTracker = battleDelegate(gameData).getBattleTracker();
    BattleDelegate.doInitialize(battleTracker, bridge);
    // the defender hits in round 1
    whenGetRandom(bridge).thenAnswer(withValues(0));
    // every roll of a trigger succeeds, but the second one loses its connection first
    final AtomicInteger triggerRolls = new AtomicInteger();
    when(bridge.getRandom(anyInt(), any(), any(), anyString()))
        .thenAnswer(
            invocation -> {
              if (triggerRolls.incrementAndGet() == 2) {
                throw new IllegalStateException("connection lost");
              }
              return 0;
            });
    final IBattle battle = battleTracker.getPendingNonBombingBattle(celebes);

    assertThatThrownBy(() -> battle.fight(bridge)).hasMessage("connection lost");
    battle.fight(bridge);

    assertThat(triggerRolls.get())
        .as("1 roll that counted, 1 that failed, and 1 for the trigger that had no result yet")
        .isEqualTo(3);
    assertThat(germany.getResources().getQuantity(Constants.PUS) - pusBeforeBattle)
        .as("PUs paid by the 2 triggers, 1 each")
        .isEqualTo(2);
  }

  @ParameterizedTest
  @DisplayName("Players have battle triggers if triggers are on and one has a battle 'when'")
  @CsvSource({
    "before:eachBattleRound, true, true",
    "after:eachBattle, true, true",
    "before:germanyCombatMove, true, false",
    "before:eachBattle, false, false",
  })
  void hasBattleTriggersOnlyWithABattleWhen(
      final String when, final boolean useTriggers, final boolean expected) throws Exception {
    final GameData gameData = TestMapGameData.TWW.getGameData();
    gameData.getProperties().set(Constants.USE_TRIGGERS, useTriggers);
    final GamePlayer germany = GameDataTestUtil.germany(gameData);
    final GamePlayer usa = GameDataTestUtil.usa(gameData);
    givenBattleTriggerPayingOnePu(germany, List.of(when), "any:any:any:any");

    final boolean hasBattleTriggers =
        MustFightBattle.hasBattleTriggers(gameData.getProperties(), usa, germany);

    assertThat(hasBattleTriggers)
        .as("the trigger of the defender has 'when' %s, triggers are on: %s", when, useTriggers)
        .isEqualTo(expected);
  }

  private static void givenBattleTriggerPayingOnePu(
      final GamePlayer player, final List<String> whens, final String eachBattle) throws Exception {
    givenBattleTriggerPayingOnePu(player, "triggerAttachmentBattleTest", whens, eachBattle);
  }

  /** A trigger needs a condition; a rules attachment without options is always met. */
  private static void givenBattleTriggerPayingOnePu(
      final GamePlayer player, final String name, final List<String> whens, final String eachBattle)
      throws Exception {
    final GameData gameData = player.getData();
    player.addAttachment(
        "conditionAttachmentBattleTest",
        new RulesAttachment("conditionAttachmentBattleTest", player, gameData));
    final TriggerAttachment trigger = new TriggerAttachment(name, player, gameData);
    trigger
        .getPropertyOrEmpty("conditions")
        .orElseThrow()
        .setValue("conditionAttachmentBattleTest");
    for (final String when : whens) {
      trigger.getPropertyOrEmpty("when").orElseThrow().setValue(when);
    }
    trigger.getPropertyOrEmpty("eachBattle").orElseThrow().setValue(eachBattle);
    trigger.getPropertyOrEmpty("resource").orElseThrow().setValue(Constants.PUS);
    trigger.getPropertyOrEmpty("resourceCount").orElseThrow().setValue("1");
    player.addAttachment(trigger.getName(), trigger);
  }

  @Test
  void battleSavedWhileUnitsThatDieOnHitFireGoesOnWhenLoaded() throws Exception {
    final GameData twwGameData = TestMapGameData.TWW.getGameData();
    final GamePlayer usa = GameDataTestUtil.usa(twwGameData);
    final Territory sz33 = territory("33 Sea Zone", twwGameData);
    addTo(sz33, GameDataTestUtil.americanCruiser(twwGameData).create(1, usa));
    final Territory sz40 = territory("40 Sea Zone", twwGameData);
    addTo(
        sz40,
        GameDataTestUtil.germanMine(twwGameData).create(1, GameDataTestUtil.germany(twwGameData)));
    final IDelegateBridge bridge = performCombatMove(usa, sz33.getUnits(), new Route(sz33, sz40));
    final AtomicReference<byte[]> save = new AtomicReference<>();
    whenGetRandom(bridge)
        .thenAnswer(
            invocation -> {
              save.set(IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, twwGameData)));
              return new int[] {0};
            });
    AbstractMoveDelegate.getBattleTracker(twwGameData)
        .getPendingNonBombingBattle(sz40)
        .fight(bridge);

    final GameData loaded =
        IoUtils.readFromMemory(save.get(), GameDataManager::loadGame).orElseThrow();
    final Territory loadedSz40 = territory("40 Sea Zone", loaded);
    assertThat(loadedSz40.getUnits()).hasSize(2);
    final IDelegateBridge loadedBridge = newDelegateBridge(GameDataTestUtil.usa(loaded));
    whenGetRandom(loadedBridge).thenAnswer(withValues(0));
    AbstractMoveDelegate.getBattleTracker(loaded)
        .getPendingNonBombingBattle(loadedSz40)
        .fight(loadedBridge);

    assertThat(loadedSz40.getUnits()).as("the mine and the cruiser are gone").isEmpty();
  }

  @Test
  void testFightWithBothZeroStrength() {
    final GameData twwGameData = TestMapGameData.TWW.getGameData();

    // Create TWW battle in Celebes with 1 inf attacking 1 strat where both have 0 strength
    final GamePlayer usa = GameDataTestUtil.usa(twwGameData);
    final GamePlayer germany = GameDataTestUtil.germany(twwGameData);
    final Territory celebes = territory("Celebes", twwGameData);
    celebes.getUnitCollection().clear();
    addTo(celebes, GameDataTestUtil.americanStrategicBomber(twwGameData).create(1, usa));
    addTo(celebes, GameDataTestUtil.germanInfantry(twwGameData).create(1, germany));
    final IDelegateBridge bridge = newDelegateBridge(germany);
    battleDelegate(twwGameData).setDelegateBridgeAndPlayer(bridge);
    BattleDelegate.doInitialize(battleDelegate(twwGameData).getBattleTracker(), bridge);
    final IBattle battle =
        AbstractMoveDelegate.getBattleTracker(twwGameData).getPendingNonBombingBattle(celebes);
    assertNotNull(battle);

    // Ensure battle ends, both units remain, and has 0 rolls
    battle.fight(bridge);
    assertEquals(2, celebes.getUnitCollection().size());
    thenGetRandomShouldHaveBeenCalled(bridge, times(0));
  }

  @Test
  void testCasualtyDefendersProvideSupport() throws Exception {
    final GameData gameData = TestMapGameData.TWW.getGameData();
    setPropertyValue(gameData, Constants.LOW_LUCK, false);

    // Add a support rule to make british artillery provide an extra die to british infantry.
    var supportAttachment =
        new UnitSupportAttachment(
                Constants.SUPPORT_ATTACHMENT_PREFIX + "Test", britishArtillery(gameData), gameData)
            .setSide("defence")
            .setFaction("allied")
            .setPlayers(List.of(britain(gameData)))
            .setUnitType(Set.of(britishInfantry(gameData)))
            .setBonusType("bonus")
            .setBonus(1)
            .setDice("roll")
            .setNumber(1);
    britishArtillery(gameData).addAttachment(supportAttachment.getName(), supportAttachment);

    // Set up an attack by 2 japanese infantry into 1 british artillery and 1 british infantry.
    final Territory indoChina = territory("French Indochina", gameData);
    removeFrom(indoChina, indoChina.getUnits());
    addTo(indoChina, japaneseInfantry(gameData).create(2, japan(gameData)));
    final Territory burma = territory("Burma", gameData);
    removeFrom(burma, burma.getUnits());
    addTo(burma, britishArtillery(gameData).create(1, britain(gameData)));
    addTo(burma, britishInfantry(gameData).create(1, britain(gameData)));

    final Collection<Unit> attackers = List.copyOf(indoChina.getUnits());
    final IDelegateBridge bridge =
        performCombatMove(japan(gameData), attackers, new Route(indoChina, burma));

    final IBattle battle =
        AbstractMoveDelegate.getBattleTracker(gameData).getPendingNonBombingBattle(burma);
    assertNotNull(battle);

    // Attacking infantry roll two dice (both hit, killing the defenders).
    // Defenders should roll 3 dice, via support attachment, even if they got killed by attackers.
    // Note: This verifies that this exact number of dice are requested.
    whenGetRandom(bridge).thenAnswer(withDiceValues(1, 1)).thenAnswer(withDiceValues(6, 6, 6));
    battle.fight(bridge);
    // Attackers killed the two defenders, while defenders failed to hit anything.
    assertThat(burma.getUnits()).containsExactlyInAnyOrderElementsOf(attackers);
  }

  @Test
  void testStepNamesChangeDuringCombat() {
    final GameData gameData = TestMapGameData.VICTORY_TEST.getGameData();
    setPropertyValue(gameData, Constants.LOW_LUCK, false);
    setPropertyValue(gameData, Constants.LL_AA_ONLY, false);

    // Set up a chinese attack with infantry + fighter against a japanese infantry + artillery.
    // The units on the test map have been modified as follows:
    //   fighter has an offensive "AA" attack that can hit an artillery only.
    //   artillery has canNotTarget="fighter"
    //
    // We're testing the scenario where casualty steps will change after initial step names are
    // generated. Initially, since defenders can target different units, there will be multiple
    // casualty steps for attackers corresponding to the defending units dice roll steps.
    // But then, when an artillery will die due to offensive AA and not get a counterattack, the
    // casualty steps will become a single one. We're testing that this won't hit an error.
    // The error itself ("Could not find step name:") would typically happen in the UI code via
    // TripleADisplay, but this test can only validate that all invocations of notifyDice() pass
    // a valid step name (that exists in the MustFightBattle's stepNames list).

    final Territory china = territory("China", gameData);
    removeFrom(china, china.getUnits());
    addTo(china, infantry(gameData).create(1, chinese(gameData)));
    addTo(china, fighter(gameData).create(1, chinese(gameData)));
    // We'll need 3 fuel to move the fighter...
    final Resource fuel = gameData.getResourceList().getResourceOrThrow("Fuel");
    chinese(gameData).getResources().addResource(fuel, 3);

    final Territory indoChina = territory("French Indochina", gameData);
    removeFrom(indoChina, indoChina.getUnits());
    addTo(indoChina, infantry(gameData).create(1, japan(gameData)));
    addTo(indoChina, artillery(gameData).create(1, japan(gameData)));

    final Collection<Unit> attackers = List.copyOf(china.getUnits());
    final IDelegateBridge bridge =
        performCombatMove(chinese(gameData), attackers, new Route(china, indoChina));

    final IBattle battle =
        AbstractMoveDelegate.getBattleTracker(gameData).getPendingNonBombingBattle(indoChina);
    assertNotNull(battle);

    whenGetRandom(bridge)
        // First, there's an offensive AA roll by the fighter (hit).
        .thenAnswer(withDiceValues(1))
        // Then regular combat rolls, one by fighter and another by infantry.
        .thenAnswer(withDiceValues(1, 1))
        // Then the casualty infantry rolls.
        .thenAnswer(withDiceValues(6));

    // Ensure that all step names passed to notifyDice() exist in the battle's stepStrings.
    // This verifies what the real TripleADisplay's notifyDice() does (since it tries to select a
    // step in the UI created from stepStrings).
    // When step names change mid-battle (e.g. firing groups collapse after offensive AA
    // casualties),
    // MustFightBattle.refreshStepStringsAndNotifyDisplay() rebroadcasts the updated list so the UI
    // stays in sync and BattleStepsPanel.setStep() never logs "Could not find step name".
    IDisplay display = bridge.getDisplayChannelBroadcaster();
    doAnswer(
            invocation -> {
              String stepName = invocation.getArgument(1);
              List<String> stepNames = ((MustFightBattle) battle).getStepStrings();
              assertThat(stepName).isIn(stepNames);
              return null;
            })
        .when(display)
        .notifyDice(any(), anyString());

    battle.fight(bridge);
    assertThat(indoChina.getUnits()).containsExactlyInAnyOrderElementsOf(attackers);
  }

  @Test
  void testAlliedCarriedPlanesTransportedByIsResetWhenCancelingBattle() {
    // Note: Test uses germans, british and france since other countries aren't at war on t1.
    final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();

    // SZ 45 has a german transport.
    final Territory sz45 = territory("45 Sea Zone", gameData);
    removeFrom(sz45, sz45.getUnits());
    addTo(sz45, transport(gameData).create(1, germans(gameData)));

    // SZ 46 has a british carrier with 2 french planes.
    final Territory sz46 = territory("46 Sea Zone", gameData);
    removeFrom(sz46, sz46.getUnits());
    Unit carrier = carrier(gameData).create(1, british(gameData)).get(0);
    addTo(sz46, List.of(carrier));
    List<Unit> fighters = fighter(gameData).create(2, french(gameData));
    addTo(sz46, fighters);

    final Territory sz42 = territory("42 Sea Zone", gameData);

    final IDelegateBridge bridge = newDelegateBridge(british(gameData));
    advanceToStep(bridge, "CombatMove");
    MoveDelegate moveDelegate = GameDataTestUtil.moveDelegate(gameData);
    moveDelegate.setDelegateBridgeAndPlayer(bridge);
    moveDelegate.start();

    Collection<Unit> units = List.of(carrier, fighters.get(0), fighters.get(1));
    // For the battle, transportedBy will be set to the carrier so that it's shown in the UI and
    // the units destroyed if the carrier is sunk.
    GameDataTestUtil.move(units, new Route(sz46, sz45));
    assertThat(fighters.get(0).getTransportedBy()).isEqualTo(carrier);
    assertThat(fighters.get(1).getTransportedBy()).isEqualTo(carrier);
    // But if the units move out, then transportedBy should be cleared.
    GameDataTestUtil.move(units, new Route(sz45, sz42));
    assertThat(fighters.get(0).getTransportedBy()).isNull();
    assertThat(fighters.get(1).getTransportedBy()).isNull();
  }

  @Test
  void testCantMoveAfterHitTransform() {
    final GameData gameData = TestMapGameData.TWW.getGameData();
    final Territory sz23 = territory("23 Sea Zone", gameData);
    removeFrom(sz23, sz23.getUnits());
    final Territory sz25 = territory("25 Sea Zone", gameData);
    removeFrom(sz25, sz25.getUnits());

    addTo(sz25, germanBattleship(gameData).create(1, GameDataTestUtil.germany(gameData)));
    addTo(sz23, unitType("americanDestroyer", gameData).create(1, GameDataTestUtil.usa(gameData)));

    final Collection<Unit> attackers = List.copyOf(sz25.getUnits());
    final IDelegateBridge bridge =
        performCombatMove(GameDataTestUtil.germany(gameData), attackers, new Route(sz25, sz23));

    final IBattle battle =
        AbstractMoveDelegate.getBattleTracker(gameData).getPendingNonBombingBattle(sz23);
    assertNotNull(battle);
    // Attacking battleship rolls a die with a hit, killing the destroyer.
    // Defenders should roll a die with a hit, damaging the battleship.
    whenGetRandom(bridge).thenAnswer(withDiceValues(1)).thenAnswer(withDiceValues(1));
    battle.fight(bridge);
    // The unit left should be the damaged german battleship.
    assertEquals(1, sz23.getUnits().size());
    final Unit unit = CollectionUtils.getAny(sz23.getUnits());
    assertEquals("germanBattleship-damaged", unit.getType().getName());
    // And it should have no movement left.
    assertFalse(Matches.unitHasMovementLeft().test(unit));

    // And just to double-check, we can't move it.
    advanceToNonCombatMove(bridge);
    GameDataTestUtil.assertMoveError(sz23.getUnits(), new Route(sz23, sz25));
  }

  @Test
  void sameLuckSharesOneRemainderDiePerRoundBetweenAttackerAndDefender() {
    final GameData gameData = TestMapGameData.TWW.getGameData();
    final Territory burma = territory("Burma", gameData);
    final IDelegateBridge bridge = attackWithOneInfantryUnderSameLuck(gameData, burma);
    final IBattle battle =
        AbstractMoveDelegate.getBattleTracker(gameData).getPendingNonBombingBattle(burma);

    // Round 1's shared die misses for both sides; round 2's hits for both.
    whenGetRandom(bridge)
        .thenAnswer(withValues(gameData.getDiceSides() - 1))
        .thenAnswer(withValues(0));
    battle.fight(bridge);

    thenGetRandomShouldHaveBeenCalled(bridge, times(2));
    assertThat(burma.getUnits()).isEmpty();
  }

  @Test
  void sameLuckRollsFirstStrikeOnItsOwnDie() {
    final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
    final Territory target = territory("7 Sea Zone", gameData);
    final Unit cruiser = unitType("cruiser", gameData).create(british(gameData));
    final IDelegateBridge bridge = attackWithSubmarineUnderSameLuck(gameData, target, cruiser);

    // The submarine's sneak attack misses, then the cruiser hits.
    whenGetRandom(bridge)
        .thenAnswer(withValues(gameData.getDiceSides() - 1))
        .thenAnswer(withValues(0));
    AbstractMoveDelegate.getBattleTracker(gameData)
        .getPendingNonBombingBattle(target)
        .fight(bridge);

    assertThat(target.getUnits()).containsExactly(cruiser);
    thenGetRandomShouldHaveBeenCalled(bridge, times(2));
  }

  @Test
  void sameLuckSharesTheDieWithASubmarineThatCannotSneakAttack() {
    final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
    final Territory target = territory("7 Sea Zone", gameData);
    final Unit destroyer = GameDataTestUtil.destroyer(gameData).create(british(gameData));
    final IDelegateBridge bridge = attackWithSubmarineUnderSameLuck(gameData, target, destroyer);

    whenGetRandom(bridge).thenAnswer(withValues(0));
    AbstractMoveDelegate.getBattleTracker(gameData)
        .getPendingNonBombingBattle(target)
        .fight(bridge);

    assertThat(target.getUnits()).isEmpty();
    thenGetRandomShouldHaveBeenCalled(bridge, times(1));
  }

  private IDelegateBridge attackWithSubmarineUnderSameLuck(
      final GameData gameData, final Territory target, final Unit defender) {
    gameData.getProperties().set(Constants.SAME_LUCK, true);
    final Territory start = territory("6 Sea Zone", gameData);
    removeFrom(start, start.getUnits());
    removeFrom(target, target.getUnits());
    final Unit submarine = GameDataTestUtil.submarine(gameData).create(germans(gameData));
    addTo(start, List.of(submarine));
    addTo(target, List.of(defender));
    return performCombatMove(germans(gameData), List.of(submarine), new Route(start, target));
  }

  @Test
  void battleFromSaveWithoutSameLuckDiePoolCanStartANewRound() throws Exception {
    final GameData gameData = TestMapGameData.TWW.getGameData();
    final Territory burma = territory("Burma", gameData);
    final IDelegateBridge bridge = attackWithOneInfantryUnderSameLuck(gameData, burma);
    final IBattle pending =
        AbstractMoveDelegate.getBattleTracker(gameData).getPendingNonBombingBattle(burma);
    // A save made before the field existed deserializes it as null.
    final Field poolField = MustFightBattle.class.getDeclaredField("sameLuckDiePool");
    poolField.setAccessible(true);
    poolField.set(pending, null);
    final IBattle loaded = serializeAndDeserialize(pending, gameData);

    whenGetRandom(bridge)
        .thenAnswer(withValues(gameData.getDiceSides() - 1))
        .thenAnswer(withValues(0));
    loaded.fight(bridge);

    assertThat(burma.getUnits()).isEmpty();
  }

  /**
   * The Germans attack the Russians in Karelia, and each side hits once per round. The game is
   * saved while the players are told how the battle ended.
   */
  @Nested
  class SavedAtTheEnd {
    private final GameData gameData = TestMapGameData.REVISED.getGameData();
    private final Territory karelia = territory("Karelia S.S.R.", gameData);
    private final Unit factory = factory(gameData).create(1, russians(gameData)).get(0);
    private final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    private final AtomicReference<byte[]> save = new AtomicReference<>();
    private final Answer<Void> saveGame =
        invocation -> {
          save.set(IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData)));
          return null;
        };

    private GameData fightAndLoadSave(final int attackers, final int defenders) throws Exception {
      advanceToStep(bridge, "germanBattle");
      whenGetRandom(bridge)
          .thenAnswer(
              invocation -> {
                final int[] rolls = new int[invocation.<Integer>getArgument(1)];
                Arrays.fill(rolls, 5);
                rolls[0] = 0;
                return rolls;
              });
      removeFrom(karelia, List.copyOf(karelia.getUnits()));
      addTo(karelia, List.of(factory));
      addTo(karelia, infantry(gameData).create(defenders, russians(gameData)));
      final List<Unit> attackingInfantry = infantry(gameData).create(attackers, germans(gameData));
      addTo(karelia, attackingInfantry);
      final BattleTracker battleTracker = AbstractMoveDelegate.getBattleTracker(gameData);
      battleTracker.addBattle(
          new Route(territory("Eastern Europe", gameData), karelia),
          attackingInfantry,
          germans(gameData),
          bridge,
          null,
          List.of());

      battleTracker.getPendingBattle(karelia, IBattle.BattleType.NORMAL).fight(bridge);

      return IoUtils.readFromMemory(save.get(), GameDataManager::loadGame).orElseThrow();
    }

    private static int recordedAttackerLosses(final GameData gameData) {
      return BattleRecords.getLostTuvForBattleRecords(
          BattleRecords.getAllRecords(
              AbstractMoveDelegate.getBattleTracker(gameData).getBattleRecords()),
          true,
          true);
    }

    @Test
    void attackerHasTheTerritoryWhenItsVictoryWasShown() throws Exception {
      final IDisplay display = bridge.getDisplayChannelBroadcaster();
      doAnswer(saveGame).when(display).battleEnd(any(), eq("Germans win"));

      final GameData loaded = fightAndLoadSave(2, 1);

      assertThat(karelia.getOwner()).isEqualTo(germans(gameData));
      assertThat(territory("Karelia S.S.R.", loaded).getOwner()).isEqualTo(germans(loaded));
    }

    @Test
    void attackerHasTheFactoryWhenTheSoundOfTheCaptureWasPlayed() throws Exception {
      final ISound sound = bridge.getSoundChannelBroadcaster();
      doAnswer(saveGame)
          .when(sound)
          .playSoundForAll(SoundPath.CLIP_TERRITORY_CAPTURE_LAND, germans(gameData));

      final GameData loaded = fightAndLoadSave(2, 1);

      assertThat(factory.getOwner()).isEqualTo(germans(gameData));
      assertThat(loaded.getUnits().get(factory.getId()).getOwner()).isEqualTo(germans(loaded));
      assertThat(recordedAttackerLosses(loaded)).isEqualTo(3);
    }

    @Test
    void lossesAreRecordedWhenTheVictoryOfTheDefenderWasShown() throws Exception {
      final IDisplay display = bridge.getDisplayChannelBroadcaster();
      doAnswer(saveGame).when(display).battleEnd(any(), eq("Russians win"));

      final GameData loaded = fightAndLoadSave(1, 2);

      assertThat(recordedAttackerLosses(gameData)).isEqualTo(3);
      assertThat(recordedAttackerLosses(loaded)).isEqualTo(3);
    }

    @Test
    void lossesAreRecordedWhenTheStalemateWasShown() throws Exception {
      gameData.getProperties().set(Constants.LAND_BATTLE_ROUNDS, 1);
      final IDisplay display = bridge.getDisplayChannelBroadcaster();
      doAnswer(saveGame).when(display).battleEnd(any(), eq("Stalemate"));

      final GameData loaded = fightAndLoadSave(2, 2);

      assertThat(recordedAttackerLosses(gameData)).isEqualTo(3);
      assertThat(recordedAttackerLosses(loaded)).isEqualTo(3);
    }
  }

  private IDelegateBridge attackWithOneInfantryUnderSameLuck(
      final GameData gameData, final Territory target) {
    gameData.getProperties().set(Constants.SAME_LUCK, true);
    final Territory indoChina = territory("French Indochina", gameData);
    removeFrom(indoChina, indoChina.getUnits());
    addTo(indoChina, japaneseInfantry(gameData).create(1, japan(gameData)));
    removeFrom(target, target.getUnits());
    addTo(target, britishInfantry(gameData).create(1, britain(gameData)));
    return performCombatMove(
        japan(gameData), List.copyOf(indoChina.getUnits()), new Route(indoChina, target));
  }

  private static IBattle serializeAndDeserialize(final IBattle battle, final GameData gameData)
      throws IOException {
    final byte[] bytes =
        IoUtils.writeToMemory(
            os -> {
              try (ObjectOutputStream output = new GameObjectOutputStream(os)) {
                output.writeObject(battle);
              }
            });
    return IoUtils.readFromMemory(
        bytes,
        is -> {
          try (ObjectInputStream input =
              new GameObjectInputStream(new GameObjectStreamFactory(gameData), is)) {
            return (IBattle) input.readObject();
          } catch (final ClassNotFoundException e) {
            throw new IOException(e);
          }
        });
  }

  private static <T> void setPropertyValue(GameData gameData, String propertyName, T value) {
    IEditableProperty<T> property =
        (IEditableProperty<T>)
            gameData.getProperties().getEditablePropertiesByName().get(propertyName);
    property.setValue(value);
  }

  private void advanceToNonCombatMove(IDelegateBridge bridge) {
    advanceToStep(bridge, "NonCombatMove");
    moveDelegate(bridge.getData()).setDelegateBridgeAndPlayer(bridge);
    moveDelegate(bridge.getData()).start();
  }

  private IDelegateBridge performCombatMove(
      GamePlayer player, Collection<Unit> units, Route route) {
    final IDelegateBridge bridge = newDelegateBridge(player);
    advanceToStep(bridge, "CombatMove");
    moveDelegate(player.getData()).setDelegateBridgeAndPlayer(bridge);
    moveDelegate(player.getData()).start();
    move(units, route);
    moveDelegate(player.getData()).end();
    return bridge;
  }
}
