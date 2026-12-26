package games.strategy.triplea.delegate.battle;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.submarine;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.player.Player;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.data.BattleRecord.BattleResultDescription;
import games.strategy.triplea.delegate.data.BattleRecords;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.function.Predicate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Battles in a sea zone with enemies that the attacker may, or has to, leave alone. */
class OptionalBattleTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
  private final Territory seaZone = territory("5 Sea Zone", gameData);
  private final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
  private final Player attacker = bridge.getRemotePlayer();
  private final BattleTracker battleTracker = battleDelegate(gameData).getBattleTracker();

  @BeforeEach
  void clearSeaZone() {
    seaZone.getUnitCollection().clear();
  }

  @Test
  void attackerIsAskedAboutSubs() {
    addAttacker(destroyer(gameData));
    addDefender(submarine(gameData));

    assertAttackDependsOn(player -> player.selectAttackSubs(seaZone));
  }

  @Test
  void attackerIsAskedAboutTransports() {
    addAttacker(destroyer(gameData));
    addDefender(transport(gameData));

    assertAttackDependsOn(player -> player.selectAttackTransports(seaZone));
  }

  @Test
  void attackerIsAskedAboutMixOfSubsAndTransports() {
    addAttacker(destroyer(gameData));
    addDefender(submarine(gameData));
    addDefender(transport(gameData));

    assertAttackDependsOn(player -> player.selectAttackUnits(seaZone));
  }

  @Test
  void attackerIsAskedAboutAnyEnemyWhereSeaBattlesMayBeIgnored() {
    gameData.getProperties().set(Constants.SEA_BATTLES_MAY_BE_IGNORED, true);
    addAttacker(destroyer(gameData));
    addDefender(destroyer(gameData));

    assertAttackDependsOn(player -> player.selectAttackUnits(seaZone));
  }

  @Test
  void attackerIsNotAskedAboutWarships() {
    addAttacker(destroyer(gameData));
    addDefender(destroyer(gameData));

    setUpBattles();

    assertThat(battleTracker.getPendingBattle(seaZone, IBattle.BattleType.NORMAL)).isNotNull();
    verifyNoInteractions(attacker);
  }

  @Test
  void transportsOnBothSidesAreStalemate() {
    addAttacker(transport(gameData));
    addDefender(transport(gameData));

    setUpBattles();

    assertBattleEndedAs(BattleResultDescription.STALEMATE);
    verifyNoInteractions(attacker);
  }

  private void addAttacker(final UnitType unitType) {
    addTo(seaZone, unitType.create(1, germans(gameData)));
  }

  private void addDefender(final UnitType unitType) {
    addTo(seaZone, unitType.create(1, british(gameData)));
  }

  private void setUpBattles() {
    BattleDelegate.setUpBattlesForChangedRelationships(battleTracker, bridge);
  }

  /** The mocked player answers no to every question but the given one. */
  private void assertAttackDependsOn(final Predicate<Player> question) {
    setUpBattles();
    assertBattleEndedAs(BattleResultDescription.NO_BATTLE);

    when(question.test(attacker)).thenReturn(true);
    setUpBattles();
    assertThat(battleTracker.getPendingBattle(seaZone, IBattle.BattleType.NORMAL)).isNotNull();
  }

  private void assertBattleEndedAs(final BattleResultDescription result) {
    assertThat(battleTracker.getPendingBattle(seaZone, IBattle.BattleType.NORMAL)).isNull();
    assertThat(BattleRecords.getAllRecords(battleTracker.getBattleRecords()))
        .extracting("battleResultDescription")
        .containsExactly(result);
  }
}
