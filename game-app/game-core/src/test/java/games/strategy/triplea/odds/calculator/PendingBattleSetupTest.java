package games.strategy.triplea.odds.calculator;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.bomber;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.factory;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.japanese;
import static games.strategy.triplea.delegate.GameDataTestUtil.move;
import static games.strategy.triplea.delegate.GameDataTestUtil.removeFrom;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.xml.TestMapGameData;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PendingBattleSetupTest {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final GamePlayer germans = germans(gameData);
  private final GamePlayer russians = russians(gameData);
  private final Territory karelia = gameData.getMap().getTerritoryOrNull("Karelia S.S.R.");
  private final Territory easternEurope = gameData.getMap().getTerritoryOrNull("Eastern Europe");
  private final Territory seaZone = gameData.getMap().getTerritoryOrNull("4 Sea Zone");

  @Test
  void noBattlesBeforeAnyMove() {
    assertThat(PendingBattleSetup.findAll(gameData, germans)).isEmpty();
  }

  @Test
  void unitsThatMovedIntoEnemyUnitsMakeABattle() {
    final List<Unit> attackers = infantry(gameData).create(3, germans);
    attackers.forEach(unit -> unit.setAlreadyMoved(BigDecimal.ONE));
    addTo(karelia, attackers);

    final List<PendingBattleSetup> battles = PendingBattleSetup.findAll(gameData, germans);

    assertThat(battles).hasSize(1);
    final PendingBattleSetup battle = battles.getFirst();
    assertThat(battle.territory()).isEqualTo(karelia);
    assertThat(battle.defender()).isEqualTo(russians);
    assertThat(battle.attackingUnits()).containsExactlyInAnyOrderElementsOf(attackers);
    assertThat(battle.defendingUnits()).isNotEmpty().allMatch(Matches.unitIsOwnedBy(russians));
  }

  @Test
  void unitsAlreadySharingATerritoryWithEnemiesMakeABattle() {
    final List<Unit> stayed = infantry(gameData).create(3, germans);
    addTo(karelia, stayed);

    assertThat(battleIn(karelia).attackingUnits()).containsExactlyInAnyOrderElementsOf(stayed);
  }

  @Test
  void transportsAloneWithEnemyTransportsMakeNoBattleWhenTheMapIgnoresThem() {
    gameData.getProperties().set(Constants.IGNORE_TRANSPORT_IN_MOVEMENT, true);
    removeFrom(seaZone, List.copyOf(seaZone.getUnits()));
    addTo(seaZone, transport(gameData).create(1, germans));
    addTo(seaZone, transport(gameData).create(1, russians));

    assertThat(PendingBattleSetup.findAll(gameData, germans)).isEmpty();
  }

  @Test
  void sameBattleIgnoresUnitOrder() {
    final List<Unit> attackers = infantry(gameData).create(2, germans);
    attackers.forEach(unit -> unit.setAlreadyMoved(BigDecimal.ONE));
    addTo(karelia, attackers);
    final PendingBattleSetup battle = PendingBattleSetup.findAll(gameData, germans).getFirst();

    final PendingBattleSetup reordered =
        new PendingBattleSetup(
            battle.territory(),
            battle.attacker(),
            battle.defender(),
            battle.attackingUnits().reversed(),
            battle.defendingUnits(),
            battle.bombardingUnits(),
            battle.territoryEffects(),
            battle.amphibious());

    assertThat(battle.isSameBattleAs(reordered)).isTrue();
  }

  @Test
  void bombersOnARaidMakeNoBattle() {
    final List<Unit> raiders = bomber(gameData).create(1, germans);
    raiders.forEach(unit -> unit.setAlreadyMoved(BigDecimal.ONE));
    addTo(karelia, raiders);
    declareRaid(raiders);

    assertThat(PendingBattleSetup.findAll(gameData, germans)).isEmpty();
  }

  @Test
  void bombersOnARaidAreLeftOutOfABattleBesideIt() {
    final List<Unit> raiders = bomber(gameData).create(1, germans);
    final List<Unit> attackers = infantry(gameData).create(2, germans);
    raiders.forEach(unit -> unit.setAlreadyMoved(BigDecimal.ONE));
    attackers.forEach(unit -> unit.setAlreadyMoved(BigDecimal.ONE));
    addTo(karelia, raiders);
    addTo(karelia, attackers);
    declareRaid(raiders);

    assertThat(battleIn(karelia).attackingUnits()).containsExactlyInAnyOrderElementsOf(attackers);
  }

  @Test
  void markedBombersAndEscortsAreLeftOutForAJoinedPlayer() {
    // a player who joined a hosted game has the marks but not the host's raids
    final List<Unit> raiders = bomber(gameData).create(1, germans);
    raiders.addAll(fighter(gameData).create(1, germans));
    final List<Unit> attackers = infantry(gameData).create(2, germans);
    raiders.forEach(unit -> unit.setAlreadyMoved(BigDecimal.ONE));
    attackers.forEach(unit -> unit.setAlreadyMoved(BigDecimal.ONE));
    addTo(karelia, raiders);
    addTo(karelia, attackers);
    raiders.forEach(
        unit ->
            gameData.performChange(
                ChangeFactory.unitPropertyChange(unit, true, Unit.PropertyName.WAS_IN_COMBAT)));

    assertThat(PendingBattleSetup.findAllForJoinedPlayer(gameData, germans))
        .singleElement()
        .satisfies(
            battle ->
                assertThat(battle.attackingUnits()).containsExactlyInAnyOrderElementsOf(attackers));
  }

  @Test
  void unitsOfAPlayerNotAtWarWithTheAttackerDoNotDefend() {
    // on Global 1940 Japan starts neutral to Russia and Britain; this puts Japan at war with
    // Britain
    final GameData global = TestMapGameData.GLOBAL1940.getGameData();
    final GamePlayer japan = japanese(global);
    final GamePlayer britain = british(global);
    global.performChange(
        ChangeFactory.relationshipChange(
            japan,
            britain,
            global.getRelationshipTracker().getRelationshipType(japan, britain),
            global.getRelationshipTypeList().getRelationshipType("War")));
    final Territory sea = global.getMap().getTerritoryOrNull("6 Sea Zone");
    removeFrom(sea, List.copyOf(sea.getUnits()));
    final List<Unit> british = destroyer(global).create(1, britain);
    addTo(sea, british);
    addTo(sea, destroyer(global).create(3, russians(global)));
    final List<Unit> attackers = destroyer(global).create(2, japan);
    attackers.forEach(unit -> unit.setAlreadyMoved(BigDecimal.ONE));
    addTo(sea, attackers);

    assertThat(PendingBattleSetup.findAll(global, japan))
        .singleElement()
        .satisfies(
            battle -> assertThat(battle.defendingUnits()).containsExactlyElementsOf(british));
  }

  @Test
  void unitsThatBlitzThroughAnEmptyTerritoryIntoABattleGetACard() {
    final Territory archangel = gameData.getMap().getTerritoryOrNull("Archangel");
    removeFrom(karelia, List.copyOf(karelia.getUnits()));
    addTo(archangel, infantry(gameData).create(1, russians));
    final List<Unit> tanks = armour(gameData).create(2, germans);
    // a bomber moved with them is marked as in combat on the way, like a raider
    tanks.addAll(bomber(gameData).create(1, germans));
    addTo(easternEurope, tanks);
    final IDelegateBridge bridge = newDelegateBridge(germans);
    advanceToStep(bridge, "CombatMove");
    final AbstractMoveDelegate moveDelegate = gameData.getMoveDelegate();
    moveDelegate.setDelegateBridgeAndPlayer(bridge);
    moveDelegate.start();

    move(tanks, new Route(easternEurope, karelia, archangel));

    assertThat(battleIn(archangel).attackingUnits()).containsExactlyInAnyOrderElementsOf(tanks);
  }

  @Test
  void enemyInfrastructureAloneMakesNoBattle() {
    removeFrom(
        karelia, karelia.getUnitCollection().getMatches(Matches.unitIsInfrastructure().negate()));
    addTo(karelia, factory(gameData).create(1, russians));
    final List<Unit> attackers = infantry(gameData).create(2, germans);
    attackers.forEach(unit -> unit.setAlreadyMoved(BigDecimal.ONE));
    addTo(karelia, attackers);

    assertThat(PendingBattleSetup.findAll(gameData, germans)).isEmpty();
  }

  @Test
  void shipsBesideAnAmphibiousLandingBombard() {
    final Unit battleship = landFromSeaZoneWithBattleship();

    final PendingBattleSetup battle = battleIn(karelia);

    assertThat(battle.amphibious()).isTrue();
    assertThat(battle.bombardingUnits()).contains(battleship);
  }

  @Test
  void shipsBesideALandingFromAnAlliedTransportBombard() {
    final Unit battleship = landFromSeaZoneWithBattleship();
    seaZone.getUnitCollection().stream()
        .filter(Matches.unitIsSeaTransport())
        .findFirst()
        .orElseThrow()
        .setOwner(japanese(gameData));

    assertThat(battleIn(karelia).bombardingUnits()).contains(battleship);
  }

  @Test
  void shipsInASeaZoneWithItsOwnBattleDoNotBombard() {
    final Unit battleship = landFromSeaZoneWithBattleship();
    battleship.setAlreadyMoved(BigDecimal.ONE);
    addTo(seaZone, destroyer(gameData).create(1, russians));

    final PendingBattleSetup battle = battleIn(karelia);

    assertThat(battle.amphibious()).isTrue();
    assertThat(battle.bombardingUnits()).isEmpty();
  }

  @Test
  void onlyTheShipsThatWereChosenBombardInTheBattlePhase() {
    final Unit battleship = landFromSeaZoneWithBattleship();

    assertThat(PendingBattleSetup.findWaiting(gameData, germans, Map.of(karelia, List.of())))
        .singleElement()
        .satisfies(battle -> assertThat(battle.bombardingUnits()).isEmpty());
    assertThat(
            PendingBattleSetup.findWaiting(gameData, germans, Map.of(karelia, List.of(battleship))))
        .singleElement()
        .satisfies(battle -> assertThat(battle.bombardingUnits()).containsExactly(battleship));
    assertThat(PendingBattleSetup.findWaiting(gameData, germans, Map.of())).isEmpty();
  }

  @Test
  void planesThatFoughtInTheAirStayOutOfTheWaitingBattle() {
    final List<Unit> attackers = infantry(gameData).create(2, germans);
    attackers.forEach(unit -> unit.setAlreadyMoved(BigDecimal.ONE));
    final Unit escort = fighter(gameData).create(1, germans).getFirst();
    escort.setAlreadyMoved(BigDecimal.ONE);
    mark(escort, Unit.PropertyName.WAS_IN_COMBAT);
    final Unit interceptor = fighter(gameData).create(1, russians).getFirst();
    mark(interceptor, Unit.PropertyName.WAS_IN_AIR_BATTLE);
    addTo(karelia, attackers);
    addTo(karelia, List.of(escort, interceptor));

    assertThat(PendingBattleSetup.findWaiting(gameData, germans, Map.of(karelia, List.of())))
        .singleElement()
        .satisfies(
            battle -> {
              assertThat(battle.attackingUnits()).containsExactlyInAnyOrderElementsOf(attackers);
              assertThat(battle.defendingUnits()).isNotEmpty().doesNotContain(interceptor);
            });
  }

  private void mark(final Unit unit, final Unit.PropertyName property) {
    gameData.performChange(ChangeFactory.unitPropertyChange(unit, true, property));
  }

  private Unit landFromSeaZoneWithBattleship() {
    // the map starts with a Russian sub here, which would be a sea battle of its own
    removeFrom(seaZone, List.copyOf(seaZone.getUnits()));
    final List<Unit> landed = infantry(gameData).create(2, germans);
    landed.forEach(unit -> unit.setWasAmphibious(true).setAlreadyMoved(BigDecimal.ONE));
    addTo(karelia, landed);
    final Unit carrier = transport(gameData).create(germans);
    carrier.setUnloaded(landed);
    final Unit battleship = battleship(gameData).create(germans);
    addTo(seaZone, List.of(carrier, battleship));
    return battleship;
  }

  private void declareRaid(final List<Unit> raiders) {
    final Territory germany = gameData.getMap().getTerritoryOrNull("Germany");
    AbstractMoveDelegate.getBattleTracker(gameData)
        .addBattle(
            new Route(germany, easternEurope, karelia),
            raiders,
            true,
            germans,
            newDelegateBridge(germans),
            null,
            null,
            Map.of(),
            false);
  }

  private PendingBattleSetup battleIn(final Territory territory) {
    return PendingBattleSetup.findAll(gameData, germans).stream()
        .filter(battle -> battle.territory().equals(territory))
        .findFirst()
        .orElseThrow();
  }
}
