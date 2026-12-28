package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.carrier;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.french;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.move;
import static games.strategy.triplea.delegate.GameDataTestUtil.moveDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

/**
 * In Global 1940 a damaged carrier keeps the allied fighters on board until a harbour repairs it.
 */
class AlliedFighterOnDamagedCarrierTest {
  private final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
  private final Territory unitedKingdom = territory("United Kingdom", gameData);
  private final Territory seaZoneWithHarbour = territory("109 Sea Zone", gameData);
  private final Territory openSea = territory("104 Sea Zone", gameData);
  private final Unit carrier = carrier(gameData).create(british(gameData));
  private final Unit fighter = fighter(gameData).create(french(gameData));

  @BeforeEach
  void clearSeaZones() {
    removeFrom(seaZoneWithHarbour, seaZoneWithHarbour.getUnits());
    removeFrom(openSea, openSea.getUnits());
  }

  @Test
  void repairedCarrierReleasesAlliedFighter() {
    attackWithCarrierThatIsDamaged(openSea, seaZoneWithHarbour);
    assertThat(fighter.getTransportedBy()).isEqualTo(carrier);

    startMovePhase("britishCombatMove", newDelegateBridge(british(gameData)));

    assertThat(carrier.getHits()).isZero();
    assertThat(fighter.getTransportedBy()).isNull();
  }

  @Test
  void unrepairedCarrierKeepsAlliedFighter() {
    attackWithCarrierThatIsDamaged(seaZoneWithHarbour, openSea);

    startMovePhase("britishCombatMove", newDelegateBridge(british(gameData)));

    assertThat(carrier.getHits()).isEqualTo(1);
    assertThat(fighter.getTransportedBy()).isEqualTo(carrier);
  }

  @Test
  void alliedFighterNeedsMovementToLeaveRepairedCarrier() {
    attackWithCarrierThatIsDamaged(openSea, seaZoneWithHarbour);
    startMovePhase("britishCombatMove", newDelegateBridge(british(gameData)));
    final IDelegateBridge frenchBridge = newDelegateBridge(french(gameData));
    startMovePhase("frenchNonCombatMove", frenchBridge);
    frenchBridge.addChange(ChangeFactory.markNoMovementChange(fighter));

    assertThat(
            moveDelegate(gameData)
                .performMove(
                    new MoveDescription(
                        List.of(fighter), new Route(seaZoneWithHarbour, unitedKingdom))))
        .contains("Not all units have enough movement");
  }

  @Test
  void carrierRepairedInEditModeReleasesAlliedFighter() {
    attackWithCarrierThatIsDamaged(seaZoneWithHarbour, openSea);
    assertThat(fighter.getTransportedBy()).isEqualTo(carrier);

    repairCarrierInEditMode(openSea, newDelegateBridge(british(gameData)));

    assertThat(carrier.getHits()).isZero();
    assertThat(fighter.getTransportedBy()).isNull();
  }

  @Test
  void attackingCarrierRepairedInEditModeKeepsAlliedFighterUntilTheBattleEnds() {
    addTo(seaZoneWithHarbour, List.of(carrier, fighter));
    addTo(openSea, destroyer(gameData).create(1, germans(gameData)));
    final IDelegateBridge bridge = newDelegateBridge(british(gameData));
    startMovePhase("britishCombatMove", bridge);
    move(List.of(carrier, fighter), new Route(seaZoneWithHarbour, openSea));
    carrier.setHits(1);
    moveDelegate(gameData).end();

    repairCarrierInEditMode(openSea, bridge);

    assertThat(carrier.getHits()).isZero();
    assertThat(fighter.getTransportedBy()).isEqualTo(carrier);
  }

  @Test
  void defendingCarrierRepairedInEditModeReleasesAlliedFighter() {
    attackWithCarrierThatIsDamaged(seaZoneWithHarbour, openSea);
    final List<Unit> attackers = destroyer(gameData).create(1, germans(gameData));
    addTo(seaZoneWithHarbour, attackers);
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    startMovePhase("germansCombatMove", bridge);
    move(attackers, new Route(seaZoneWithHarbour, openSea));
    moveDelegate(gameData).end();

    repairCarrierInEditMode(openSea, bridge);

    assertThat(fighter.getTransportedBy()).isNull();
  }

  /** Save games from before the link was cleared on repair still contain such fighters. */
  @Test
  void fighterStillLinkedToCarrierCanFlyFromLandToSea() {
    addTo(seaZoneWithHarbour, List.of(carrier));
    addTo(unitedKingdom, List.of(fighter));
    fighter.setTransportedBy(carrier);
    startMovePhase("frenchNonCombatMove", newDelegateBridge(french(gameData)));

    move(List.of(fighter), new Route(unitedKingdom, seaZoneWithHarbour));

    assertThat(seaZoneWithHarbour.getUnits()).contains(fighter);
  }

  private void attackWithCarrierThatIsDamaged(final Territory from, final Territory battleSite) {
    addTo(from, List.of(carrier, fighter));
    final List<Unit> enemies = destroyer(gameData).create(1, germans(gameData));
    addTo(battleSite, enemies);
    final IDelegateBridge bridge = newDelegateBridge(british(gameData));
    startMovePhase("britishCombatMove", bridge);
    move(List.of(carrier, fighter), new Route(from, battleSite));

    carrier.setHits(1);
    AbstractMoveDelegate.getBattleTracker(gameData)
        .getPendingNonBombingBattle(battleSite)
        .cancelBattle(bridge);
    removeFrom(battleSite, enemies);
    moveDelegate(gameData).end();
  }

  private void repairCarrierInEditMode(final Territory territory, final IDelegateBridge bridge) {
    final GamePlayer player = bridge.getGamePlayer();
    when(bridge.getRemotePlayer().getGamePlayer()).thenReturn(player);
    gameData.getHistory().getHistoryWriter().startNextStep("edit", "edit", player, "edit");
    final EditDelegate editDelegate = new EditDelegate();
    editDelegate.initialize("edit", "edit");
    editDelegate.setDelegateBridgeAndPlayer(bridge);
    editDelegate.setEditMode(true);

    assertThat(editDelegate.changeUnitHitDamage(new IntegerMap<>(Map.of(carrier, 0)), territory))
        .isNull();
  }

  private void startMovePhase(final String stepName, final IDelegateBridge bridge) {
    advanceToStep(bridge, stepName);
    final MoveDelegate moveDelegate = moveDelegate(gameData);
    moveDelegate.setDelegateBridgeAndPlayer(bridge);
    moveDelegate.start();
  }
}
