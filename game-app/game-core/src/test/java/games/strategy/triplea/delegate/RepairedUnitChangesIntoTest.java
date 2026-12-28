package games.strategy.triplea.delegate;

import static games.strategy.triplea.Constants.TWO_HITPOINT_UNITS_REQUIRE_REPAIR_FACILITIES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A repaired unit can change into another type and keep the hits and damage it still has. In a
 * network game the host makes each change to its own game, and sends it to the clients, which make
 * it to theirs.
 */
class RepairedUnitChangesIntoTest extends AbstractClientSettingTestCase {
  private final GameData hostData = TestMapGameData.TWW.getGameData();
  private final GamePlayer germany = hostData.getPlayerList().getPlayerId("Germany");
  private final Territory seaZone =
      hostData.getMap().getTerritories().stream()
          .filter(t -> t.isWater() && t.getUnits().isEmpty())
          .findFirst()
          .orElseThrow();
  private final UnitType damagedBattleship =
      hostData.getUnitTypeList().getUnitTypeOrThrow("germanBattleship-damaged");
  private final UnitType battleship =
      hostData.getUnitTypeList().getUnitTypeOrThrow("germanBattleship");

  @BeforeEach
  void letBattleshipsChangeBackWithOneHitLeft() throws Exception {
    hostData.getProperties().set(TWO_HITPOINT_UNITS_REQUIRE_REPAIR_FACILITIES, false);
    battleship.getUnitAttachment().setHitPoints(3);
    final UnitAttachment damaged = damagedBattleship.getUnitAttachment();
    damaged.setHitPoints(3);
    damaged
        .getPropertyOrThrow("whenHitPointsRepairedChangesInto")
        .setValue("1:true:germanBattleship");
  }

  @Test
  void newUnitKeepsTheRemainingHitOnTheClient() {
    ClientSetting.showSerializeFeatures.setValue(true);
    final Unit unit = damagedBattleship.create(germany);
    unit.setHits(2);
    seaZone.getUnitCollection().add(unit);
    final GameData clientData = copyGame();

    MoveDelegate.repairMultipleHitPointUnits(newBridgeToClient(clientData), germany);

    assertThat(getBattleshipOn(clientData).getHits()).isEqualTo(1);
    assertThat(getBattleshipOn(hostData).getHits()).isEqualTo(1);
  }

  @Test
  void newUnitKeepsBombingDamageOnTheClient() throws Exception {
    for (final UnitType type : List.of(damagedBattleship, battleship)) {
      type.getUnitAttachment().getPropertyOrThrow("canBeDamaged").setValue(true);
      type.getUnitAttachment().getPropertyOrThrow("maxDamage").setValue(6);
    }
    final Unit unit = damagedBattleship.create(germany);
    unit.setHits(2);
    unit.setUnitDamage(4);
    seaZone.getUnitCollection().add(unit);
    final GameData clientData = copyGame();

    MoveDelegate.repairMultipleHitPointUnits(newBridgeToClient(clientData), germany);

    assertThat(getBattleshipOn(clientData).getUnitDamage()).isEqualTo(4);
    assertThat(getBattleshipOn(hostData).getUnitDamage()).isEqualTo(4);
  }

  private GameData copyGame() {
    return GameDataUtils.cloneGameData(hostData, GameDataManager.Options.forBattleCalculator())
        .orElseThrow();
  }

  private IDelegateBridge newBridgeToClient(final GameData clientData) {
    final IDelegateBridge bridge = MockDelegateBridge.newDelegateBridge(germany);
    doAnswer(
            invocation -> {
              final Change change = invocation.getArgument(0);
              // As over the network: the change is sent before the host makes it
              clientData.performChange(
                  GameDataUtils.translateIntoOtherGameData(change, clientData));
              hostData.performChange(change);
              return null;
            })
        .when(bridge)
        .addChange(any());
    return bridge;
  }

  private Unit getBattleshipOn(final GameData data) {
    final Territory territory = data.getMap().getTerritoryOrThrow(seaZone.getName());
    assertThat(territory.getUnits()).hasSize(1);
    final Unit unit = territory.getUnits().iterator().next();
    assertThat(unit.getType().getName()).isEqualTo("germanBattleship");
    return unit;
  }
}
