package games.strategy.triplea.delegate;

import static games.strategy.triplea.Constants.SUPPORT_ATTACHMENT_PREFIX;
import static games.strategy.triplea.Constants.UNIT_ATTACHMENT_NAME;
import static games.strategy.triplea.delegate.battle.steps.MockGameData.givenGameData;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.Constants;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.attachments.UnitSupportAttachment;
import games.strategy.triplea.delegate.battle.BattleTracker;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
final class MatchesTest {

  @Nested
  final class TerritoryHasEnemyUnitsThatCanCaptureItAndIsOwnedByTheirEnemyTest {
    private GameState gameData;
    private GamePlayer player;
    private GamePlayer alliedPlayer;
    private GamePlayer enemyPlayer;
    private Territory territory;

    private Predicate<Territory> newMatch() {
      return Matches.territoryHasEnemyUnitsThatCanCaptureItAndIsOwnedByTheirEnemy(player);
    }

    private Unit newAirUnitFor(final GamePlayer player) {
      return GameDataTestUtil.fighter(gameData).create(player);
    }

    private Unit newInfrastructureUnitFor(final GamePlayer player) {
      return GameDataTestUtil.aaGun(gameData).create(player);
    }

    private Unit newLandUnitFor(final GamePlayer player) {
      return GameDataTestUtil.infantry(gameData).create(player);
    }

    private Unit newSeaUnitFor(final GamePlayer player) {
      return GameDataTestUtil.battleship(gameData).create(player);
    }

    @BeforeEach
    void setUp() {
      gameData = TestMapGameData.DELEGATE_TEST.getGameData();

      player = GameDataTestUtil.germans(gameData);
      alliedPlayer = GameDataTestUtil.japanese(gameData);
      assertThat(player.isAtWar(alliedPlayer)).isFalse();
      enemyPlayer = GameDataTestUtil.russians(gameData);
      assertThat(player.isAtWar(enemyPlayer)).isTrue();

      territory = gameData.getMap().getTerritoryOrNull("Germany");
      territory.setOwner(player);
      territory.getUnitCollection().clear();
    }

    @Test
    void shouldNotMatchWhenTerritoryContainsOnlyAlliedLandUnits() {
      territory.getUnitCollection().add(newLandUnitFor(alliedPlayer));

      assertThat(newMatch().test(territory)).isFalse();
    }

    @Test
    void shouldMatchWhenTerritoryContainsEnemyLandUnits() {
      territory
          .getUnitCollection()
          .addAll(
              List.of(
                  newLandUnitFor(player),
                  newLandUnitFor(enemyPlayer),
                  newAirUnitFor(enemyPlayer),
                  newInfrastructureUnitFor(enemyPlayer)));

      assertThat(newMatch().test(territory)).isTrue();
    }

    @Test
    void shouldMatchWhenTerritoryContainsEnemySeaUnits() {
      territory
          .getUnitCollection()
          .addAll(
              List.of(
                  newSeaUnitFor(player),
                  newSeaUnitFor(enemyPlayer),
                  newAirUnitFor(enemyPlayer),
                  newInfrastructureUnitFor(enemyPlayer)));

      assertThat(newMatch().test(territory)).isTrue();
    }

    @Test
    void shouldNotMatchWhenTerritoryContainsOnlyEnemyAirUnits() {
      territory.getUnitCollection().add(newAirUnitFor(enemyPlayer));

      assertThat(newMatch().test(territory)).isFalse();
    }

    @Test
    void shouldNotMatchWhenTerritoryContainsOnlyEnemyInfrastructureUnits() {
      territory.getUnitCollection().add(newInfrastructureUnitFor(enemyPlayer));

      assertThat(newMatch().test(territory)).isFalse();
    }
  }

  @Nested
  final class TerritoryIsNotUnownedWaterTest {
    private GameData gameData;
    private GamePlayer player;
    private Territory landTerritory;
    private Territory seaTerritory;

    private Predicate<Territory> newMatch() {
      return Matches.territoryIsNotUnownedWater();
    }

    @BeforeEach
    void setUp() {
      gameData = TestMapGameData.DELEGATE_TEST.getGameData();

      player = GameDataTestUtil.germans(gameData);

      landTerritory = gameData.getMap().getTerritoryOrNull("Germany");
      landTerritory.setOwner(player);
      assertTrue(TerritoryAttachment.get(landTerritory).isPresent());

      seaTerritory = gameData.getMap().getTerritoryOrNull("Baltic Sea Zone");
      seaTerritory.setOwner(player);
      assertTrue(TerritoryAttachment.get(seaTerritory).isEmpty());
      TerritoryAttachment.add(
          seaTerritory, new TerritoryAttachment("name", seaTerritory, gameData));
      assertTrue(TerritoryAttachment.get(seaTerritory).isPresent());
    }

    @Test
    void shouldMatchWhenLandTerritoryIsOwnedAndHasTerritoryAttachment() {
      assertThat(newMatch().test(landTerritory)).isTrue();
    }

    @Test
    void shouldMatchWhenLandTerritoryIsOwnedAndDoesNotHaveTerritoryAttachment() {
      TerritoryAttachment.remove(landTerritory);

      assertThat(newMatch().test(landTerritory)).isTrue();
    }

    @Test
    void shouldMatchWhenLandTerritoryIsUnownedAndHasTerritoryAttachment() {
      landTerritory.setOwner(gameData.getPlayerList().getNullPlayer());

      assertThat(newMatch().test(landTerritory)).isTrue();
    }

    @Test
    void shouldMatchWhenLandTerritoryIsUnownedAndDoesNotHaveTerritoryAttachment() {
      landTerritory.setOwner(gameData.getPlayerList().getNullPlayer());
      TerritoryAttachment.remove(landTerritory);

      assertThat(newMatch().test(landTerritory)).isTrue();
    }

    @Test
    void shouldMatchWhenSeaTerritoryIsOwnedAndHasTerritoryAttachment() {
      assertThat(newMatch().test(seaTerritory)).isTrue();
    }

    @Test
    void shouldMatchWhenSeaTerritoryIsOwnedAndDoesNotHaveTerritoryAttachment() {
      TerritoryAttachment.remove(seaTerritory);

      assertThat(newMatch().test(seaTerritory)).isTrue();
    }

    @Test
    void shouldMatchWhenSeaTerritoryIsUnownedAndHasTerritoryAttachment() {
      seaTerritory.setOwner(gameData.getPlayerList().getNullPlayer());

      assertThat(newMatch().test(seaTerritory)).isTrue();
    }

    @Test
    void shouldNotMatchWhenSeaTerritoryIsUnownedAndDoesNotHaveTerritoryAttachment() {
      seaTerritory.setOwner(gameData.getPlayerList().getNullPlayer());
      TerritoryAttachment.remove(seaTerritory);

      assertThat(newMatch().test(seaTerritory)).isFalse();
    }
  }

  @Nested
  final class UnitsThatDependOnOtherUnitsTest {
    private final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
    private final GamePlayer british = GameDataTestUtil.british(gameData);
    private final GamePlayer germans = GameDataTestUtil.germans(gameData);
    private final Territory unitedKingdom = GameDataTestUtil.territory("United Kingdom", gameData);
    private final Territory portSeaZone = GameDataTestUtil.territory("110 Sea Zone", gameData);
    private final Territory openSeaZone = GameDataTestUtil.territory("104 Sea Zone", gameData);
    private final Unit infantry = GameDataTestUtil.infantry(gameData).create(british);
    private final Unit armour = GameDataTestUtil.armour(gameData).create(british);
    private final Unit fighter = GameDataTestUtil.fighter(gameData).create(british);
    private final Unit carrier = GameDataTestUtil.carrier(gameData).create(british);

    private void setProperty(final Unit unit, final String property, final String... values)
        throws Exception {
      for (final String value : values) {
        unit.getUnitAttachment().getPropertyOrThrow(property).setValue(value);
      }
    }

    private boolean canBeRepairedIn(final Territory territory, final Unit unit) {
      return Matches.unitCanBeRepairedByFacilitiesInItsTerritory(territory, british).test(unit);
    }

    @Test
    void damagedShipIsRepairedByHarbourInNeighboringLandTerritory() {
      assertThat(canBeRepairedIn(portSeaZone, carrier)).as("Not damaged").isFalse();

      carrier.setHits(1);

      assertThat(canBeRepairedIn(portSeaZone, carrier)).isTrue();
      assertThat(canBeRepairedIn(openSeaZone, carrier)).as("No harbour").isFalse();
    }

    @Test
    void shipIsRepairedOnlyWhileAPlayerOfTheTurnOwnsTheCapital() throws Exception {
      setProperty(fighter, "repairsUnits", "carrier");
      openSeaZone.getUnitCollection().add(fighter);
      carrier.setHits(1);
      assertThat(canBeRepairedIn(openSeaZone, carrier)).isTrue();

      unitedKingdom.setOwner(germans);

      assertThat(canBeRepairedIn(openSeaZone, carrier)).isFalse();

      gameData
          .getSequence()
          .getStep()
          .getProperties()
          .setProperty(GameStep.PropertyKeys.COMBINED_TURNS, "British:Americans");
      assertThat(canBeRepairedIn(openSeaZone, carrier)).as("The ally has a capital").isTrue();
      openSeaZone.setOwner(british);
      assertThat(canBeRepairedIn(openSeaZone, carrier)).as("Owner has no capital").isFalse();
    }

    @Test
    void landUnitButNotAirUnitIsRepairedByShipInNeighboringSeaZone() throws Exception {
      setProperty(carrier, "repairsUnits", "armour:fighter");
      portSeaZone.getUnitCollection().add(carrier);
      for (final Unit unit : List.of(armour, fighter)) {
        setProperty(unit, "hitPoints", "2");
        unit.setHits(1);
      }

      assertThat(canBeRepairedIn(unitedKingdom, armour)).isTrue();
      assertThat(canBeRepairedIn(unitedKingdom, fighter)).isFalse();
    }

    private boolean canBePlaced(final Unit unit, final List<Unit> present) {
      return Matches.unitWhichRequiresUnitsHasRequiredUnitsInList(present).test(unit);
    }

    private boolean canMove(final Unit unit, final List<Unit> present) {
      openSeaZone.getUnitCollection().removeIf(u -> true);
      openSeaZone.getUnitCollection().addAll(present);
      return Matches.unitHasRequiredUnitsToMove(openSeaZone).test(unit);
    }

    @Test
    void unitNeedsAllUnitsOfOneCombinationToBePlacedOrToMove() throws Exception {
      setProperty(carrier, "requiresUnits", "infantry:armour", "fighter");
      setProperty(carrier, "requiresUnitsToMove", "infantry:armour", "fighter");
      final Unit germanFighter = GameDataTestUtil.fighter(gameData).create(germans);

      for (final List<Unit> enough : List.of(List.of(infantry, armour), List.of(fighter))) {
        assertThat(canBePlaced(carrier, enough)).isTrue();
        assertThat(canMove(carrier, enough)).isTrue();
      }
      for (final List<Unit> tooFew : List.of(List.<Unit>of(), List.of(armour, germanFighter))) {
        assertThat(canBePlaced(carrier, tooFew)).isFalse();
        assertThat(canMove(carrier, tooFew)).isFalse();
      }
      assertThat(canBePlaced(infantry, List.of())).isTrue();
      assertThat(canMove(infantry, List.of())).isTrue();
    }

    @Test
    void unitNeedsTheFullNumberOfEachUnitItConsumes() throws Exception {
      setProperty(carrier, "consumesUnits", "2:infantry", "1:armour");
      final Unit secondInfantry = GameDataTestUtil.infantry(gameData).create(british);

      assertThat(canConsume(carrier, infantry, secondInfantry, armour)).isTrue();
      assertThat(canConsume(carrier, infantry, armour)).isFalse();
      assertThat(canConsume(carrier, infantry, secondInfantry)).isFalse();
      assertThat(canConsume(infantry)).as("Consumes nothing").isTrue();
    }

    private boolean canConsume(final Unit unit, final Unit... present) {
      return Matches.unitWhichConsumesUnitsHasRequiredUnits(List.of(present)).test(unit);
    }

    @Test
    void unitIsDestroyedOnlyWhenCapturedByOrFromTheListedPlayer() throws Exception {
      setProperty(infantry, "destroyedWhenCapturedBy", "BY:Germans");
      setProperty(armour, "destroyedWhenCapturedBy", "FROM:British");
      final Unit germanArmour = GameDataTestUtil.armour(gameData).create(germans);
      final Predicate<Unit> destroyedByGermans = Matches.unitDestroyedWhenCapturedByOrFrom(germans);
      final Predicate<Unit> destroyedByBritish = Matches.unitDestroyedWhenCapturedByOrFrom(british);

      assertThat(destroyedByGermans.test(infantry)).isTrue();
      assertThat(destroyedByBritish.test(infantry)).isFalse();
      assertThat(destroyedByGermans.test(armour)).isTrue();
      assertThat(destroyedByBritish.test(germanArmour)).isFalse();
    }
  }

  @Nested
  @ExtendWith(MockitoExtension.class)
  final class UnitCanBeInBattle {

    @Mock GamePlayer player;
    GameData gameData;

    @BeforeEach
    void setupGameData() {
      gameData = givenGameData().build();
    }

    @Test
    void infrastructureShouldNormallyNotBeInBattle() {
      when(gameData.getDiceSides()).thenReturn(6);
      final UnitType unitType = new UnitType("infrastructure", gameData);
      final UnitAttachment unitAttachment =
          new UnitAttachment("infrastructure", unitType, gameData);
      unitAttachment.setIsInfrastructure(true);
      unitType.addAttachment(UNIT_ATTACHMENT_NAME, unitAttachment);
      final Unit unit = unitType.createTemp(1, player).get(0);

      assertThat(Matches.unitCanBeInBattle(true, true, 1, false, List.of()).test(unit))
          .as("An infrastructure unit normally can not be in battle")
          .isFalse();
    }

    @Test
    void infrastructureWithAttackCanBeInBattleWhenAttacking() {
      when(gameData.getDiceSides()).thenReturn(6);
      final UnitType unitType = new UnitType("infrastructure", gameData);
      final UnitAttachment unitAttachment =
          new UnitAttachment("infrastructure", unitType, gameData);
      unitAttachment.setIsInfrastructure(true);
      unitAttachment.setAttack(1);
      unitType.addAttachment(UNIT_ATTACHMENT_NAME, unitAttachment);
      final Unit unit = unitType.createTemp(1, player).get(0);

      assertThat(Matches.unitCanBeInBattle(true, true, 1, false, List.of()).test(unit))
          .as("An infrastructure unit with attack can be in battle when it is attacking")
          .isTrue();
    }

    @Test
    void infrastructureWithAttackCanNotBeInBattleWhenDefending() {
      when(gameData.getDiceSides()).thenReturn(6);
      final UnitType unitType = new UnitType("infrastructure", gameData);
      final UnitAttachment unitAttachment =
          new UnitAttachment("infrastructure", unitType, gameData);
      unitAttachment.setIsInfrastructure(true);
      unitAttachment.setAttack(1);
      unitType.addAttachment(UNIT_ATTACHMENT_NAME, unitAttachment);
      final Unit unit = unitType.createTemp(1, player).get(0);

      assertThat(Matches.unitCanBeInBattle(false, true, 1, false, List.of()).test(unit))
          .as("An infrastructure unit with attack can not be in battle when it is attacking")
          .isFalse();
    }

    @Test
    void infrastructureWithDefenseCanBeInBattleWhenDefending() {
      when(gameData.getDiceSides()).thenReturn(6);
      final UnitType unitType = new UnitType("infrastructure", gameData);
      final UnitAttachment unitAttachment =
          new UnitAttachment("infrastructure", unitType, gameData);
      unitAttachment.setIsInfrastructure(true);
      unitAttachment.setDefense(1);
      unitType.addAttachment(UNIT_ATTACHMENT_NAME, unitAttachment);
      final Unit unit = unitType.createTemp(1, player).get(0);

      assertThat(Matches.unitCanBeInBattle(false, true, 1, false, List.of()).test(unit))
          .as("An infrastructure unit with defense can be in battle when it is defending")
          .isTrue();
    }

    @Test
    void infrastructureWithDefenseCanNotBeInBattleWhenAttacking() {
      when(gameData.getDiceSides()).thenReturn(6);
      final UnitType unitType = new UnitType("infrastructure", gameData);
      final UnitAttachment unitAttachment =
          new UnitAttachment("infrastructure", unitType, gameData);
      unitAttachment.setIsInfrastructure(true);
      unitAttachment.setDefense(1);
      unitType.addAttachment(UNIT_ATTACHMENT_NAME, unitAttachment);
      final Unit unit = unitType.createTemp(1, player).get(0);

      assertThat(Matches.unitCanBeInBattle(true, true, 1, false, List.of()).test(unit))
          .as("An infrastructure unit with defense can not be in battle when it is attacking")
          .isFalse();
    }

    @Test
    void infrastructureThatGivesAnyTypeOfSupportCanBeInBattle() {
      final UnitType unitType = new UnitType("infrastructure", gameData);
      final UnitAttachment unitAttachment =
          new UnitAttachment("infrastructure", unitType, gameData);
      unitAttachment.setIsInfrastructure(true);
      final UnitSupportAttachment unitSupportAttachment =
          new UnitSupportAttachment(SUPPORT_ATTACHMENT_PREFIX + "support", unitType, gameData);
      unitType.addAttachment(UNIT_ATTACHMENT_NAME, unitAttachment);
      unitType.addAttachment(SUPPORT_ATTACHMENT_PREFIX, unitSupportAttachment);
      final Unit unit = unitType.createTemp(1, player).get(0);

      assertThat(Matches.unitCanBeInBattle(true, true, 1, false, List.of()).test(unit))
          .as("An infrastructure unit that gives some support can be in battle")
          .isTrue();
    }

    @Test
    void infrastructureThatIsAaForCombatCanBeInBattleAndCanFireCanBeInTheBattle() {
      final UnitType unitType = new UnitType("infrastructure", gameData);
      final UnitAttachment unitAttachment =
          new UnitAttachment("infrastructure", unitType, gameData);
      unitAttachment.setIsInfrastructure(true);
      unitAttachment.setIsAaForCombatOnly(true);
      unitAttachment.setMaxRoundsAa(1);
      unitType.addAttachment(UNIT_ATTACHMENT_NAME, unitAttachment);
      final Unit unit = unitType.createTemp(1, player).get(0);

      assertThat(Matches.unitCanBeInBattle(true, true, 1, false, List.of()).test(unit))
          .as(
              "An infrastructure unit that is combat AA and can fire in the round can be "
                  + "in battle")
          .isTrue();
    }

    @Test
    void infrastructureThatIsAaForCombatCanBeInBattleAndCanNotFireCanNotBeInTheBattle() {
      final UnitType unitType = new UnitType("infrastructure", gameData);
      final UnitAttachment unitAttachment =
          new UnitAttachment("infrastructure", unitType, gameData);
      unitAttachment.setIsInfrastructure(true);
      unitAttachment.setIsAaForCombatOnly(true);
      unitAttachment.setMaxRoundsAa(1);
      unitType.addAttachment(UNIT_ATTACHMENT_NAME, unitAttachment);
      final Unit unit = unitType.createTemp(1, player).get(0);

      assertThat(Matches.unitCanBeInBattle(true, true, 2, false, List.of()).test(unit))
          .as(
              "An infrastructure unit that is combat AA but can only fire in round 1 and "
                  + "it is round 2 can not be in battle")
          .isFalse();
    }

    @Test
    void infrastructureThatIsAnAaTargetCanBeInBattle() {
      final UnitType unitType = new UnitType("infrastructure", gameData);
      final UnitAttachment unitAttachment =
          new UnitAttachment("infrastructure", unitType, gameData);
      unitAttachment.setIsInfrastructure(true);
      unitType.addAttachment(UNIT_ATTACHMENT_NAME, unitAttachment);
      final Unit unit = unitType.createTemp(1, player).get(0);

      final UnitType firingUnitType = new UnitType("firingAa", gameData);
      final UnitAttachment firingUnitAttachment =
          new UnitAttachment("firingAa", firingUnitType, gameData);
      firingUnitAttachment.setTargetsAa(Set.of(unitType));
      firingUnitAttachment.setIsAaForCombatOnly(true);
      firingUnitAttachment.setMaxRoundsAa(1);
      firingUnitType.addAttachment(UNIT_ATTACHMENT_NAME, firingUnitAttachment);

      assertThat(
              Matches.unitCanBeInBattle(true, true, 1, false, List.of(firingUnitType)).test(unit))
          .as(
              "An infrastructure unit that is combat AA but can only fire in round 1 and "
                  + "it is round 2 can not be in battle")
          .isTrue();
    }
  }

  /**
   * Guards the retreat rule behind {@link
   * games.strategy.triplea.delegate.battle.MustFightBattle#getAttackerRetreatTerritories()}: a sea
   * zone that was fought over only blocks retreat when a surface warship defended it. Submarines
   * and (non-combat) transports do not, since neither stops an enemy fleet from passing through.
   */
  @Nested
  @ExtendWith(MockitoExtension.class)
  final class TerritoryWasFoughtOverByNonBypassableSeaUnitsTest {
    private GameData gameData;
    private GamePlayer player;

    @Mock private BattleTracker battleTracker;
    @Mock private Territory territory;

    private Predicate<Territory> newMatch() {
      return Matches.territoryWasFoughtOverByNonBypassableUnits(
          battleTracker, gameData.getProperties());
    }

    private Unit submarine() {
      return GameDataTestUtil.submarine(gameData).create(player);
    }

    private Unit transport() {
      return GameDataTestUtil.transport(gameData).create(player);
    }

    private Unit destroyer() {
      return GameDataTestUtil.destroyer(gameData).create(player);
    }

    private Unit infantry() {
      return GameDataTestUtil.infantry(gameData).create(player);
    }

    private Unit fighter() {
      return GameDataTestUtil.fighter(gameData).create(player);
    }

    @BeforeEach
    void setUp() {
      gameData = TestMapGameData.REVISED.getGameData();
      player = GameDataTestUtil.germans(gameData);
    }

    @Nested
    class SubmarineDefenders {
      @Test
      void doesNotMatchWhenIgnoreSubInMovementIsTrue() {
        setProperty(Constants.IGNORE_SUB_IN_MOVEMENT, true);
        when(battleTracker.wasBattleFought(territory)).thenReturn(true);
        when(battleTracker.getDefendingUnitsAtStartOfBattle(territory))
            .thenReturn(List.of(submarine()));

        assertThat(newMatch().test(territory)).isFalse();
      }

      @Test
      void matchesWhenIgnoreSubInMovementIsFalse() {
        setProperty(Constants.IGNORE_SUB_IN_MOVEMENT, false);
        when(battleTracker.wasBattleFought(territory)).thenReturn(true);
        when(battleTracker.getDefendingUnitsAtStartOfBattle(territory))
            .thenReturn(List.of(submarine()));

        assertThat(newMatch().test(territory)).isTrue();
      }
    }

    @Nested
    class TransportDefenders {
      @Test
      void doesNotMatchWhenIgnoreTransportInMovementIsTrue() {
        setProperty(Constants.IGNORE_TRANSPORT_IN_MOVEMENT, true);
        when(battleTracker.wasBattleFought(territory)).thenReturn(true);
        when(battleTracker.getDefendingUnitsAtStartOfBattle(territory))
            .thenReturn(List.of(transport()));

        assertThat(newMatch().test(territory)).isFalse();
      }

      @Test
      void doesNotMatchWhenIgnoreTransportInMovementIsTrueAndTransportIsCarryingLandUnits() {
        setProperty(Constants.IGNORE_TRANSPORT_IN_MOVEMENT, true);
        when(battleTracker.wasBattleFought(territory)).thenReturn(true);
        when(battleTracker.getDefendingUnitsAtStartOfBattle(territory))
            .thenReturn(List.of(transport(), infantry()));

        assertThat(newMatch().test(territory)).isFalse();
      }

      @Test
      void matchesWhenIgnoreTransportInMovementIsFalse() {
        setProperty(Constants.IGNORE_TRANSPORT_IN_MOVEMENT, false);
        when(battleTracker.wasBattleFought(territory)).thenReturn(true);
        when(battleTracker.getDefendingUnitsAtStartOfBattle(territory))
            .thenReturn(List.of(transport()));

        assertThat(newMatch().test(territory)).isTrue();
      }

      @Test
      void matchesWhenSeaZoneContainsNonBypassableUnit() {
        setProperty(Constants.IGNORE_TRANSPORT_IN_MOVEMENT, true);
        when(battleTracker.wasBattleFought(territory)).thenReturn(true);
        when(battleTracker.getDefendingUnitsAtStartOfBattle(territory))
            .thenReturn(List.of(transport(), destroyer(), infantry()));

        assertThat(newMatch().test(territory)).isTrue();
      }
    }

    @Nested
    class SubmarineAndTransportDefenders {
      @Test
      void doesNotMatchWhenBothPropertiesAreTrue() {
        setProperty(Constants.IGNORE_SUB_IN_MOVEMENT, true);
        setProperty(Constants.IGNORE_TRANSPORT_IN_MOVEMENT, true);
        when(battleTracker.wasBattleFought(territory)).thenReturn(true);
        when(battleTracker.getDefendingUnitsAtStartOfBattle(territory))
            .thenReturn(List.of(submarine(), transport()));

        assertThat(newMatch().test(territory)).isFalse();
      }

      @Test
      void matchesWhenOnlySubPropertyIsFalse() {
        setProperty(Constants.IGNORE_SUB_IN_MOVEMENT, false);
        setProperty(Constants.IGNORE_TRANSPORT_IN_MOVEMENT, true);
        when(battleTracker.wasBattleFought(territory)).thenReturn(true);
        when(battleTracker.getDefendingUnitsAtStartOfBattle(territory))
            .thenReturn(List.of(submarine(), transport()));

        assertThat(newMatch().test(territory)).isTrue();
      }

      @Test
      void matchesWhenOnlyTransportPropertyIsFalse() {
        setProperty(Constants.IGNORE_SUB_IN_MOVEMENT, true);
        setProperty(Constants.IGNORE_TRANSPORT_IN_MOVEMENT, false);
        when(battleTracker.wasBattleFought(territory)).thenReturn(true);
        when(battleTracker.getDefendingUnitsAtStartOfBattle(territory))
            .thenReturn(List.of(submarine(), transport()));

        assertThat(newMatch().test(territory)).isTrue();
      }

      @Test
      void matchesWhenBothPropertiesAreFalse() {
        setProperty(Constants.IGNORE_SUB_IN_MOVEMENT, false);
        setProperty(Constants.IGNORE_TRANSPORT_IN_MOVEMENT, false);
        when(battleTracker.wasBattleFought(territory)).thenReturn(true);
        when(battleTracker.getDefendingUnitsAtStartOfBattle(territory))
            .thenReturn(List.of(submarine(), transport()));

        assertThat(newMatch().test(territory)).isTrue();
      }
    }

    @Nested
    class OtherDefenders {
      @Test
      void doesNotMatchWhenSeaZoneContainsOnlyAirUnits() {
        when(battleTracker.wasBattleFought(territory)).thenReturn(true);
        when(battleTracker.getDefendingUnitsAtStartOfBattle(territory))
            .thenReturn(List.of(fighter()));

        assertThat(newMatch().test(territory)).isFalse();
      }
    }

    private void setProperty(final String property, final boolean value) {
      gameData.getProperties().set(property, value);
    }
  }

  @Test
  void unitHasRepairRuleInMatchesOnlyUnitTypesTheFrontierRepairs() {
    final GameState gameData = TestMapGameData.BIG_WORLD_1942_V3.getGameData();
    final GamePlayer germans = GameDataTestUtil.germans(gameData);
    final Unit factory = GameDataTestUtil.factory(gameData).create(germans);
    final Unit aaGun = GameDataTestUtil.aaGun(gameData).create(germans);

    final Predicate<Unit> hasRepairRule = Matches.unitHasRepairRuleIn(germans.getRepairFrontier());

    assertThat(hasRepairRule.test(factory)).isTrue();
    assertThat(hasRepairRule.test(aaGun)).isFalse();
  }
}
