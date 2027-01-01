package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static games.strategy.triplea.delegate.MockDelegateBridge.withDiceValues;
import static games.strategy.triplea.delegate.battle.BattleSaves.loadSave;
import static games.strategy.triplea.delegate.battle.BattleSaves.newRecordingBridge;
import static games.strategy.triplea.delegate.battle.BattleSaves.readFromText;
import static games.strategy.triplea.delegate.battle.BattleSaves.readStepsFromText;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.delegate.battle.BattleSaves.Steps;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Plays on from saves made in the middle of a normal battle.
 *
 * <p>The save made at the attacker's AA roll holds every kind of step a normal battle has, except
 * for {@code OffensiveAaFire}. That one starts a round and is done before anybody is asked for dice
 * or an answer. How a save finds the steps is explained in AGENTS.md next to the battle classes.
 */
@ParameterizedClass
@EnumSource
class MustFightBattleSaveTest extends AbstractClientSettingTestCase {
  @Parameter private Steps steps;
  private final List<String> events = new ArrayList<>();

  @Test
  void playsOnFromTheAttackersAaRoll() throws Exception {
    final GameData gameData = loadSave("2026-12_minimap_land_battle_before_aa_roll.tsvg");
    final IDelegateBridge bridge = newRecordingBridge(russians(gameData), events);
    whenGetRandom(bridge)
        .thenAnswer(withDiceValues(1))
        .thenAnswer(withDiceValues(1))
        .thenAnswer(withDiceValues(4))
        .thenAnswer(withDiceValues(3, 4))
        .thenAnswer(withDiceValues(2, 6))
        .thenAnswer(withDiceValues(3))
        .thenAnswer(withDiceValues(6));

    fight("blue south 2", gameData, bridge);

    assertThat(events)
        .containsExactly(
            "Russians roll AA dice in blue south 2 : 1",
            "Shows dice: Italians select AA casualties",
            "Shows casualties: Italians notify AA casualties",
            "Italians roll AA dice in blue south 2 : 1",
            "Shows dice: Russians select AA casualties",
            "Shows casualties: Russians notify AA casualties",
            "1 fighter owned by the Russians lost in blue south 2",
            "1 fighter owned by the Italians lost in blue south 2",
            "Russians roll dice for 1 battleship in blue south 2, round 1 : 4",
            "Shows dice: Italians select naval bombardment casualties",
            "Italians: pick 1 of 3?",
            "Shows casualties: Italians notify naval bombardment casualties",
            "1 infantry owned by the Italians lost in blue south 2",
            "Russians roll dice for 2 armour in blue south 2, round 1 : 3,4",
            "Shows dice: Italians select casualties",
            "Italians: pick 1 of 2?",
            "Shows casualties: Italians notify casualties",
            "Italians roll dice for 1 artillery and 1 infantry in blue south 2, round 1 : 2,6",
            "Shows dice: Russians select casualties",
            "Shows casualties: Russians notify casualties",
            "1 armour owned by the Russians lost in blue south 2",
            "1 infantry owned by the Italians lost in blue south 2",
            "Russians retreat?",
            "Russians roll dice for 1 armour in blue south 2, round 2 : 3",
            "Shows dice: Italians select casualties",
            "Shows casualties: Italians notify casualties",
            "Italians roll dice for 1 artillery in blue south 2, round 2 : 6",
            "Shows dice: Russians select casualties",
            "Shows casualties: Russians notify casualties",
            "1 artillery owned by the Italians lost in blue south 2",
            "Russians takes blue south 2 from Italians",
            "Russians win",
            "Battle casualty summary: Battle score (TUV change) for attacker is 5");
    assertRussiansWonAndHaveLeft(List.of("aaGun", "aaGun", "armour"), "blue south 2", gameData);
  }

  @Test
  void playsOnFromTheBombardmentRoll() throws Exception {
    final GameData gameData = loadSave("2026-12_minimap_land_battle_before_bombardment_roll.tsvg");
    final IDelegateBridge bridge = newRecordingBridge(russians(gameData), events);
    whenGetRandom(bridge)
        .thenAnswer(withDiceValues(4))
        .thenAnswer(withDiceValues(3, 4))
        .thenAnswer(withDiceValues(2, 6))
        .thenAnswer(withDiceValues(3))
        .thenAnswer(withDiceValues(6));

    fight("blue south 2", gameData, bridge);

    assertThat(events)
        .containsExactly(
            "Russians roll dice for 1 battleship in blue south 2, round 1 : 4",
            "Shows dice: Italians select naval bombardment casualties",
            "Italians: pick 1 of 3?",
            "Shows casualties: Italians notify naval bombardment casualties",
            "1 infantry owned by the Italians lost in blue south 2",
            "Russians roll dice for 2 armour in blue south 2, round 1 : 3,4",
            "Shows dice: Italians select casualties",
            "Italians: pick 1 of 2?",
            "Shows casualties: Italians notify casualties",
            "Italians roll dice for 1 artillery and 1 infantry in blue south 2, round 1 : 2,6",
            "Shows dice: Russians select casualties",
            "Shows casualties: Russians notify casualties",
            "1 armour owned by the Russians lost in blue south 2",
            "1 infantry owned by the Italians lost in blue south 2",
            "Russians retreat?",
            "Russians roll dice for 1 armour in blue south 2, round 2 : 3",
            "Shows dice: Italians select casualties",
            "Shows casualties: Italians notify casualties",
            "Italians roll dice for 1 artillery in blue south 2, round 2 : 6",
            "Shows dice: Russians select casualties",
            "Shows casualties: Russians notify casualties",
            "1 artillery owned by the Italians lost in blue south 2",
            "Russians takes blue south 2 from Italians",
            "Russians win",
            "Battle casualty summary: Battle score (TUV change) for attacker is 5");
    assertRussiansWonAndHaveLeft(List.of("aaGun", "aaGun", "armour"), "blue south 2", gameData);
  }

  /** The Russian battleship has hit, and the submarine is still to roll in the same phase. */
  @Test
  void playsOnFromSelectingFirstStrikeCasualties() throws Exception {
    final GameData gameData = loadSave("2026-12_minimap_sea_battle_selecting_casualties.tsvg");
    final IDelegateBridge bridge = newRecordingBridge(russians(gameData), events);
    whenGetRandom(bridge)
        .thenAnswer(withDiceValues(2))
        .thenAnswer(withDiceValues(2))
        .thenAnswer(withDiceValues(6))
        .thenAnswer(withDiceValues(6))
        .thenAnswer(withDiceValues(4));

    fight("sea zone 1", gameData, bridge);

    assertThat(events)
        .containsExactly(
            "Shows dice: Italians select first strike units battleship casualties",
            "Italians: pick 1 of 3?",
            "Shows casualties: Italians notify first strike units battleship casualties",
            "Russians roll dice for 1 submarine in sea zone 1, round 1 : 2",
            "Shows dice: Italians select first strike units submarine casualties",
            "Shows casualties: Italians notify first strike units submarine casualties",
            "Italians roll dice for 1 submarine in sea zone 1, round 1 : 2",
            "Shows dice: Russians select first strike units casualties",
            "Russians: pick 1 of 2?",
            "Shows casualties: Russians notify first strike units casualties",
            "1 submarine owned by the Russians lost in sea zone 1",
            "1 submarine owned by the Italians and 1 carrier owned by the Italians lost in"
                + " sea zone 1",
            "Russians roll dice for 1 fighter in sea zone 1, round 1 : 6",
            "Shows dice: Italians select casualties",
            "Shows casualties: Italians notify casualties",
            "Italians roll dice for 1 fighter in sea zone 1, round 1 : 6",
            "Shows dice: Russians select casualties",
            "Shows casualties: Russians notify casualties",
            "Russians retreat?",
            "Russians roll dice for 1 battleship in sea zone 1, round 2 : 4",
            "Shows dice: Italians select first strike units casualties",
            "Shows casualties: Italians notify first strike units casualties",
            "1 fighter owned by the Italians lost in sea zone 1",
            "Russians win",
            "Battle casualty summary: Battle score (TUV change) for attacker is 26");
    assertRussiansWonAndHaveLeft(List.of("battleship", "fighter"), "sea zone 1", gameData);
  }

  private void fight(
      final String battleSite, final GameData gameData, final IDelegateBridge bridge) {
    final BattleDelegate battleDelegate = gameData.getBattleDelegate();
    if (steps == Steps.FROM_TEXT) {
      readFromText(gameData);
    }
    battleDelegate.setDelegateBridgeAndPlayer(bridge);
    final Territory site = territory(battleSite, gameData);
    if (steps == Steps.CREATED_AGAIN) {
      final MustFightBattle battle =
          (MustFightBattle)
              battleDelegate.getBattleTracker().getPendingBattle(site, BattleType.NORMAL);
      readStepsFromText(battle, battle.getStack(), battle::createStep);
    }
    battleDelegate.fightBattle(site, false, BattleType.NORMAL);
  }

  private static void assertRussiansWonAndHaveLeft(
      final List<String> unitTypes, final String battleSite, final GameData gameData) {
    final Territory site = territory(battleSite, gameData);
    assertThat(site.getUnits())
        .allMatch(unit -> unit.isOwnedBy(russians(gameData)))
        .extracting(unit -> unit.getType().getName())
        .containsExactlyInAnyOrderElementsOf(unitTypes);
    final BattleTracker battleTracker = gameData.getBattleDelegate().getBattleTracker();
    assertThat(battleTracker.getPendingBattle(site, BattleType.NORMAL)).isNull();
  }
}
