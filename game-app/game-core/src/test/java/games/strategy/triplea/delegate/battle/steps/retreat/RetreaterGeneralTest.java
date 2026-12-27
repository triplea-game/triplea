package games.strategy.triplea.delegate.battle.steps.retreat;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.japanese;
import static games.strategy.triplea.delegate.GameDataTestUtil.move;
import static games.strategy.triplea.delegate.GameDataTestUtil.moveDelegate;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.delegate.battle.MustFightBattle;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * German transports sail from sea zone 6 into sea zone 5, where a British destroyer waits, unload
 * there and then retreat from the sea battle. Karelia is defended, and a tank has already conquered
 * Western Europe, so nothing is left to fight there.
 */
class RetreaterGeneralTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final GamePlayer germans = germans(gameData);
  private final Territory seaZone5 = territory("5 Sea Zone", gameData);
  private final Territory seaZone6 = territory("6 Sea Zone", gameData);
  private final Territory enemyKarelia = territory("Karelia S.S.R.", gameData);
  private final Territory conqueredWesternEurope = territory("Western Europe", gameData);

  @BeforeEach
  void conquerWesternEuropeOverLand() {
    removeFrom(seaZone5, List.copyOf(seaZone5.getUnits()));
    removeFrom(seaZone6, List.copyOf(seaZone6.getUnits()));
    addTo(seaZone5, destroyer(gameData).create(1, british(gameData)));
    removeFrom(conqueredWesternEurope, List.copyOf(conqueredWesternEurope.getUnits()));
    gameData.performChange(ChangeFactory.changeOwner(conqueredWesternEurope, british(gameData)));
    final IDelegateBridge bridge = newDelegateBridge(germans);
    advanceToStep(bridge, "CombatMove");
    moveDelegate(gameData).setDelegateBridgeAndPlayer(bridge);
    moveDelegate(gameData).start();
    final Territory germany = territory("Germany", gameData);
    final List<Unit> tank = armour(gameData).create(1, germans);
    addTo(germany, tank);
    move(tank, new Route(germany, conqueredWesternEurope));
  }

  private Unit sailWith(final List<Unit> cargo) {
    final Unit transport = transport(gameData).create(1, germans).get(0);
    cargo.forEach(unit -> unit.setTransportedBy(transport));
    addTo(seaZone6, List.of(transport));
    addTo(seaZone6, cargo);
    move(List.copyOf(seaZone6.getUnits()), new Route(seaZone6, seaZone5));
    return transport;
  }

  private MustFightBattle battleIn(final Territory territory) {
    return (MustFightBattle)
        AbstractMoveDelegate.getBattleTracker(gameData).getPendingNonBombingBattle(territory);
  }

  private void retreatToSeaZone6() {
    gameData.performChange(
        new RetreaterGeneral(battleIn(seaZone5)).computeChanges(seaZone6).getChange());
  }

  @Test
  void cargoComesBackFromBattlesAndFromConqueredTerritories() {
    final List<Unit> attackers = infantry(gameData).create(1, germans);
    final List<Unit> garrison = infantry(gameData).create(1, germans);
    final Unit attackTransport = sailWith(attackers);
    final Unit garrisonTransport = sailWith(garrison);
    move(attackers, new Route(seaZone5, enemyKarelia));
    move(garrison, new Route(seaZone5, conqueredWesternEurope));

    retreatToSeaZone6();

    assertThat(seaZone6.getUnits())
        .containsExactlyInAnyOrder(
            attackTransport, garrisonTransport, attackers.get(0), garrison.get(0));
    assertThat(attackers.get(0).getTransportedBy()).isEqualTo(attackTransport);
    assertThat(garrison.get(0).getTransportedBy()).isEqualTo(garrisonTransport);
    assertThat(enemyKarelia.getUnits()).doesNotContainAnyElementsOf(attackers);
    assertThat(conqueredWesternEurope.getUnits()).doesNotContainAnyElementsOf(garrison);
    assertThat(battleIn(enemyKarelia).getAttackingUnits()).isEmpty();
  }

  /** So it goes on maps where a player has no noncombat move. */
  @Test
  void attackingCargoComesBackWhenTheUnitStateIsResetBeforeTheBattle() {
    final List<Unit> attackers = infantry(gameData).create(1, germans);
    final Unit transport = sailWith(attackers);
    move(attackers, new Route(seaZone5, enemyKarelia));
    gameData
        .getSequence()
        .getStep()
        .getProperties()
        .setProperty(GameStep.PropertyKeys.RESET_UNIT_STATE_AT_END, "true");
    moveDelegate(gameData).end();
    assertThat(transport.getUnloaded()).isEmpty();

    retreatToSeaZone6();

    assertThat(seaZone6.getUnits()).containsExactlyInAnyOrder(transport, attackers.get(0));
    assertThat(attackers.get(0).getTransportedBy()).isEqualTo(transport);
    assertThat(battleIn(enemyKarelia).getAttackingUnits()).isEmpty();
  }

  @Test
  void cargoThatNeverLeftTheTransportComesBackOnce() {
    final List<Unit> cargo = infantry(gameData).create(2, germans);
    final Unit transport = sailWith(cargo);
    move(cargo.subList(0, 1), new Route(seaZone5, conqueredWesternEurope));

    retreatToSeaZone6();

    assertThat(seaZone6.getUnits())
        .containsExactlyInAnyOrder(transport, cargo.get(0), cargo.get(1));
  }

  @Test
  void cargoThatWasLostStaysLost() {
    final List<Unit> cargo = infantry(gameData).create(2, germans);
    final Unit transport = sailWith(cargo);
    move(cargo, new Route(seaZone5, conqueredWesternEurope));
    removeFrom(conqueredWesternEurope, cargo.subList(0, 1));

    retreatToSeaZone6();

    assertThat(seaZone6.getUnits()).containsExactlyInAnyOrder(transport, cargo.get(1));
  }

  @Test
  void cargoOfAnAlliedTransportKeepsAttackingBecauseTheTransportStays() {
    final Unit transport = sailWith(List.of());
    final Unit alliedTransport = transport(gameData).create(1, japanese(gameData)).get(0);
    final Unit cargo = infantry(gameData).create(1, germans).get(0);
    cargo.setTransportedBy(alliedTransport);
    addTo(seaZone5, List.of(alliedTransport, cargo));
    move(List.of(cargo), new Route(seaZone5, enemyKarelia));

    retreatToSeaZone6();

    assertThat(seaZone6.getUnits()).containsExactly(transport);
    assertThat(battleIn(enemyKarelia).getAttackingUnits()).containsExactly(cargo);
  }
}
