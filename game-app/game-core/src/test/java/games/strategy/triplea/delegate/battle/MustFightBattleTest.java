package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.artillery;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.britain;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.britishArtillery;
import static games.strategy.triplea.delegate.GameDataTestUtil.britishInfantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.carrier;
import static games.strategy.triplea.delegate.GameDataTestUtil.chinese;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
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
import static games.strategy.triplea.delegate.battle.BattleStepStrings.ATTACKER_WITHDRAW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;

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
import games.strategy.triplea.Constants;
import games.strategy.triplea.attachments.UnitSupportAttachment;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.delegate.DescribableStep;
import games.strategy.triplea.delegate.GameDataTestUtil;
import games.strategy.triplea.delegate.IExecutable;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.MoveDelegate;
import games.strategy.triplea.delegate.StepDescription;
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
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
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
  @ParameterizedTest
  @ValueSource(strings = {MustFightBattle.NEXT_ROUND, MustFightBattle.FINISH_ROUND})
  void stepBetweenRoundsIsCreatedAgainFromItsDescription(final String name) {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    final MustFightBattle battle =
        new MustFightBattle(
            territory("Germany", gameData), british(gameData), gameData, new BattleTracker());

    final IExecutable step = battle.createStep(new StepDescription(name, List.of(), List.of()));

    assertThat(((DescribableStep) step).describe().name()).isEqualTo(name);
  }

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

  /** A tank attacks Karelia over land while infantry lands there from the sea. */
  @Nested
  class LandingBesideALandAttack {
    private final GameData gameData = TestMapGameData.REVISED.getGameData();
    private final GamePlayer germans = germans(gameData);
    private final Territory seaZone5 = territory("5 Sea Zone", gameData);
    private final Territory seaZone6 = territory("6 Sea Zone", gameData);
    private final Territory karelia = territory("Karelia S.S.R.", gameData);
    private final Unit transport = transport(gameData).create(1, germans).get(0);
    private final List<Unit> cargo = infantry(gameData).create(2, germans);
    private final IDelegateBridge bridge = newDelegateBridge(germans);

    @BeforeEach
    void attackWithTank() {
      removeFrom(seaZone5, List.copyOf(seaZone5.getUnits()));
      removeFrom(seaZone6, List.copyOf(seaZone6.getUnits()));
      cargo.forEach(unit -> unit.setTransportedBy(transport));
      advanceToStep(bridge, "CombatMove");
      moveDelegate(gameData).setDelegateBridgeAndPlayer(bridge);
      moveDelegate(gameData).start();
      final Territory easternEurope = territory("Eastern Europe", gameData);
      final List<Unit> tank = armour(gameData).create(1, germans);
      addTo(easternEurope, tank);
      move(tank, new Route(easternEurope, karelia));
    }

    private MustFightBattle battleInKarelia() {
      return (MustFightBattle)
          AbstractMoveDelegate.getBattleTracker(gameData).getPendingNonBombingBattle(karelia);
    }

    @Test
    void tankCanRetreatWhenTheLandedUnitsAreLostWithTheirTransport() {
      addTo(seaZone5, destroyer(gameData).create(1, british(gameData)));
      addTo(seaZone6, List.of(transport));
      addTo(seaZone6, cargo);
      move(List.copyOf(seaZone6.getUnits()), new Route(seaZone6, seaZone5));
      move(cargo, new Route(seaZone5, karelia));
      final MustFightBattle battle = battleInKarelia();
      assertThat(battle.determineStepStrings()).doesNotContain("Germans" + ATTACKER_WITHDRAW);

      battle.unitsLostInPrecedingBattle(List.of(transport), bridge, false);

      assertThat(battle.determineStepStrings()).contains("Germans" + ATTACKER_WITHDRAW);
    }

    @ParameterizedTest
    @CsvSource({"3 Sea Zone, 4 Sea Zone", "6 Sea Zone, 5 Sea Zone"})
    void tankCanRetreatWhenOneLandingIsLostAtSeaAndTheOtherRetreats(
        final String startOfLostTransport, final String landingZoneOfLostTransport) {
      final Territory lostFrom = territory(startOfLostTransport, gameData);
      final Territory lostIn = territory(landingZoneOfLostTransport, gameData);
      final List<Unit> lostCargo = cargo.subList(0, 1);
      final List<Unit> retreatingCargo = cargo.subList(1, 2);
      final Unit lostTransport = transport(gameData).create(1, germans).get(0);
      lostCargo.get(0).setTransportedBy(lostTransport);
      final List<Unit> lostFleet = List.of(lostTransport, lostCargo.get(0));
      final List<Unit> retreatingFleet = List.of(transport, retreatingCargo.get(0));
      removeFrom(lostFrom, List.copyOf(lostFrom.getUnits()));
      removeFrom(lostIn, List.copyOf(lostIn.getUnits()));
      addTo(lostIn, destroyer(gameData).create(1, british(gameData)));
      addTo(seaZone5, destroyer(gameData).create(1, british(gameData)));
      addTo(lostFrom, lostFleet);
      addTo(seaZone6, retreatingFleet);
      move(lostFleet, new Route(lostFrom, lostIn));
      move(retreatingFleet, new Route(seaZone6, seaZone5));
      move(lostCargo, new Route(lostIn, karelia));
      move(retreatingCargo, new Route(seaZone5, karelia));
      final MustFightBattle battle = battleInKarelia();

      battle.unitsLostInPrecedingBattle(List.of(lostTransport), bridge, false);
      assertThat(battle.determineStepStrings()).doesNotContain("Germans" + ATTACKER_WITHDRAW);
      battle.removeAttack(new Route(seaZone5, karelia), retreatingCargo);

      assertThat(battle.determineStepStrings()).contains("Germans" + ATTACKER_WITHDRAW);
    }

    @Test
    void tankCanRetreatWhenTwoLandingsFromOneSeaZoneAreUndone() {
      addTo(seaZone5, List.of(transport));
      addTo(seaZone5, cargo);
      move(cargo.subList(0, 1), new Route(seaZone5, karelia));
      move(cargo.subList(1, 2), new Route(seaZone5, karelia));
      final MustFightBattle battle = battleInKarelia();
      assertThat(battle.determineStepStrings()).doesNotContain("Germans" + ATTACKER_WITHDRAW);

      moveDelegate(gameData).undoMove(2);
      moveDelegate(gameData).undoMove(1);

      assertThat(battle.determineStepStrings()).contains("Germans" + ATTACKER_WITHDRAW);
      assertThat(battle.getAmphibiousAttackTerritories()).isEmpty();
    }

    @Test
    void landedUnitsCantRetreatWhenTheOtherFleetRetreatsAfterTheSearchForScramblers() {
      gameData.getProperties().set(Constants.SCRAMBLE_RULES_IN_EFFECT, true);
      final Territory seaZone4 = territory("4 Sea Zone", gameData);
      final List<Unit> landedFrom4 = cargo.subList(0, 1);
      final List<Unit> landedFrom5 = cargo.subList(1, 2);
      final Unit otherTransport = transport(gameData).create(1, germans).get(0);
      landedFrom4.get(0).setTransportedBy(otherTransport);
      addTo(seaZone4, List.of(otherTransport, landedFrom4.get(0)));
      addTo(seaZone5, List.of(transport, landedFrom5.get(0)));
      move(landedFrom4, new Route(seaZone4, karelia));
      move(landedFrom5, new Route(seaZone5, karelia));
      final MustFightBattle battle = battleInKarelia();

      new ScrambleLogic(
              gameData,
              germans,
              Set.of(seaZone4, seaZone5, karelia),
              AbstractMoveDelegate.getBattleTracker(gameData))
          .getUnitsThatCanScrambleByDestination();
      battle.removeAttack(new Route(seaZone5, karelia), landedFrom5);

      assertThat(battle.determineStepStrings()).doesNotContain("Germans" + ATTACKER_WITHDRAW);
      assertThat(battle.getAmphibiousAttackTerritories()).containsExactly(seaZone4);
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
