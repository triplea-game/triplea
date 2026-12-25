package games.strategy.triplea.odds.calculator;

import static games.strategy.triplea.delegate.GameDataTestUtil.aaGun;
import static games.strategy.triplea.delegate.GameDataTestUtil.americans;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.artillery;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.bomber;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.carrier;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.factory;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.makeGameLowLuck;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.submarine;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static games.strategy.triplea.delegate.GameDataTestUtil.unitType;
import static games.strategy.triplea.odds.calculator.BattleCalcAgreement.assertIdenticalSurvivorsUnderAlwaysHits;
import static games.strategy.triplea.odds.calculator.BattleCalcAgreement.assertSeededBattleAgreement;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.odds.calculator.context.model.BattleOptions;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Differential gates on the rules World War II Revised (WW2V2, Low Luck as the AI harness plays it)
 * and World War II v3 (1941 and 1942, dice) actually play, so the bounded calculator can be trusted
 * to drive ProAI on those maps. Same oracle as {@link BigWorldBattleCalcDifferentialTest}: the real
 * {@link BattleCalculator} fed the same units and dice — identical survivors and outcome under
 * {@code alwaysHits}, win% and TUV swing within a tolerance under a seeded source.
 */
class ClassicWw2BattleCalcDifferentialTest extends AbstractClientSettingTestCase {

  private static final BattleOptions RETREAT_WHEN_ONLY_AIR_LEFT =
      new BattleOptions(true, List.of(), List.of());

  /**
   * v3 sets {@code Naval Bombard Casualties Return Fire}: a defender killed by bombardment is not
   * removed before general combat ({@code ClearBombardmentCasualties}), so it still fires back in
   * round 1.
   */
  @Nested
  class V3BombardReturnFire {
    @Test
    void aBombardedDefenderStillFiresBackInTheFirstRound() {
      final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("France", gameData),
          infantry(gameData).create(2, russians(gameData)),
          infantry(gameData).create(2, germans(gameData)),
          battleship(gameData).create(1, russians(gameData)));
    }

    @Test
    void seededAmphibiousAssaultWithCruiserAndBattleshipBombardMatchesTheEngine() {
      final GameData gameData = TestMapGameData.WW2V3_1942.getGameData();
      final Collection<Unit> attacking = infantry(gameData).create(3, russians(gameData));
      attacking.addAll(armour(gameData).create(1, russians(gameData)));
      final Collection<Unit> bombarding = battleship(gameData).create(1, russians(gameData));
      bombarding.addAll(unitType("cruiser", gameData).create(1, russians(gameData)));

      assertSeededBattleAgreement(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("France", gameData),
          attacking,
          infantry(gameData).create(4, germans(gameData)),
          bombarding);
    }

    @Test
    void seededLargeAssaultWithBombardMatchesTheEngine() {
      final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
      final Collection<Unit> attacking = infantry(gameData).create(6, russians(gameData));
      attacking.addAll(artillery(gameData).create(3, russians(gameData)));
      attacking.addAll(armour(gameData).create(3, russians(gameData)));
      attacking.addAll(fighter(gameData).create(3, russians(gameData)));
      final Collection<Unit> defending = infantry(gameData).create(8, germans(gameData));
      defending.addAll(artillery(gameData).create(2, germans(gameData)));
      defending.addAll(armour(gameData).create(2, germans(gameData)));
      defending.addAll(fighter(gameData).create(2, germans(gameData)));

      assertSeededBattleAgreement(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("France", gameData),
          attacking,
          defending,
          battleship(gameData).create(2, russians(gameData)));
    }
  }

  /**
   * Under low luck the engine spreads AA hits over groups of like planes before any random pick
   * ({@code AaCasualtySelector#getLowLuckAaCasualties}): every {@code diceSides / strength} planes
   * of one type take one guaranteed hit, and only the leftover hits fall at random on the planes
   * outside a full group.
   */
  @Nested
  class RevisedLowLuckAa {
    @Test
    void guaranteedAaHitsFallOnFullGroupsAndTheExtraHitOnTheRest() {
      final GameData gameData = revisedLowLuck();
      final Collection<Unit> attacking = bomber(gameData).create(1, russians(gameData));
      attacking.addAll(fighter(gameData).create(12, russians(gameData)));
      final Collection<Unit> defending = infantry(gameData).create(2, germans(gameData));
      defending.addAll(aaGun(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("Western Europe", gameData),
          attacking,
          defending,
          List.of());
    }
  }

  /**
   * v3 air cannot hit a sub without a destroyer, and a sub cannot hit air. Facing only air, a sub
   * submerges at the start of the round without being asked ({@code SubmergeSubsVsOnlyAirStep});
   * once neither side can hurt the other, the battle ends in a draw ({@code
   * CheckGeneralBattleEnd#isStalemate}), before the next round could submerge anything.
   */
  @Nested
  class V3SubsAgainstAir {
    @Test
    void subsThatSinkTheCarrierStalemateItsFightersIntoADraw() {
      final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
      final Collection<Unit> defending = carrier(gameData).create(1, germans(gameData));
      defending.addAll(fighter(gameData).create(2, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("5 Sea Zone", gameData),
          submarine(gameData).create(2, russians(gameData)),
          defending,
          List.of());
    }

    @Test
    void aSubFacingOnlyAirSubmergesAndLeavesItsTransportsToThePlanes() {
      final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
      final Collection<Unit> defending = submarine(gameData).create(1, germans(gameData));
      defending.addAll(transport(gameData).create(2, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("5 Sea Zone", gameData),
          fighter(gameData).create(3, russians(gameData)),
          defending,
          List.of());
    }

    @Test
    void seededSubsAgainstACarrierAndItsFightersMatchTheEngine() {
      final GameData gameData = TestMapGameData.WW2V3_1942.getGameData();
      final Collection<Unit> defending = carrier(gameData).create(1, germans(gameData));
      defending.addAll(fighter(gameData).create(2, germans(gameData)));

      assertSeededBattleAgreement(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("5 Sea Zone", gameData),
          submarine(gameData).create(2, russians(gameData)),
          defending,
          List.of());
    }

    @Test
    void seededAirAgainstASubAndTransportsMatchesTheEngine() {
      final GameData gameData = TestMapGameData.WW2V3_1942.getGameData();
      final Collection<Unit> defending = submarine(gameData).create(1, germans(gameData));
      defending.addAll(transport(gameData).create(2, germans(gameData)));

      assertSeededBattleAgreement(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("5 Sea Zone", gameData),
          fighter(gameData).create(3, russians(gameData)),
          defending,
          List.of());
    }
  }

  /**
   * v3 restricts transport casualties per firing group ({@code SelectMainBattleCasualties}): a
   * transport is spared only while a combatant that same group can hit is left. Air cannot hit a v3
   * sub without a destroyer, so the sub does not shield the transports from the planes.
   */
  @Nested
  class V3TransportRestriction {
    @Test
    void aSubAirCannotHitDoesNotShieldTransportsFromAir() {
      final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
      final Collection<Unit> attacking = fighter(gameData).create(2, russians(gameData));
      attacking.addAll(unitType("cruiser", gameData).create(1, russians(gameData)));
      final Collection<Unit> defending = submarine(gameData).create(1, germans(gameData));
      defending.addAll(transport(gameData).create(2, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("5 Sea Zone", gameData),
          attacking,
          defending,
          List.of());
    }

    @Test
    void seededAirAndCruiserAgainstASubAndTransportsMatchTheEngine() {
      final GameData gameData = TestMapGameData.WW2V3_1942.getGameData();
      final Collection<Unit> attacking = fighter(gameData).create(2, russians(gameData));
      attacking.addAll(unitType("cruiser", gameData).create(1, russians(gameData)));
      final Collection<Unit> defending = submarine(gameData).create(2, germans(gameData));
      defending.addAll(transport(gameData).create(3, germans(gameData)));

      assertSeededBattleAgreement(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("5 Sea Zone", gameData),
          attacking,
          defending,
          List.of());
    }
  }

  /**
   * A v3 bomber has a transport capacity (for paratroopers) but carries nothing in a sea battle, so
   * losing one sinks no cargo: land units go down only with the ship they ride in.
   */
  @Nested
  class V3BomberCapacity {
    @Test
    void aLostBomberTakesNoCargoWithIt() {
      final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
      final List<Unit> transports = transport(gameData).create(1, russians(gameData));
      final Collection<Unit> attacking = battleship(gameData).create(1, russians(gameData));
      attacking.addAll(bomber(gameData).create(1, russians(gameData)));
      attacking.addAll(transports);
      attacking.addAll(load(transports.get(0), infantry(gameData).create(2, russians(gameData))));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("5 Sea Zone", gameData),
          attacking,
          destroyer(gameData).create(2, germans(gameData)),
          List.of());
    }
  }

  /**
   * Neither map sets {@code Allied Air Independent}, so an attacking unit the attacker does not own
   * never fires ({@code FiringGroupSplitterGeneral}), though it can still be hit.
   */
  @Nested
  class AlliedAttackers {
    @Test
    void alliedFightersInTheAttackHoldTheirFire() {
      final GameData gameData = revisedLowLuck();
      final Collection<Unit> attacking = infantry(gameData).create(2, russians(gameData));
      attacking.addAll(fighter(gameData).create(2, british(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("Western Europe", gameData),
          attacking,
          infantry(gameData).create(3, germans(gameData)),
          List.of());
    }

    @Test
    void seededAttackWithAlliedAirMatchesTheEngine() {
      final GameData gameData = TestMapGameData.WW2V3_1942.getGameData();
      final Collection<Unit> attacking = infantry(gameData).create(4, russians(gameData));
      attacking.addAll(armour(gameData).create(2, russians(gameData)));
      attacking.addAll(fighter(gameData).create(2, british(gameData)));
      attacking.addAll(bomber(gameData).create(1, americans(gameData)));
      final Collection<Unit> defending = infantry(gameData).create(5, germans(gameData));
      defending.addAll(aaGun(gameData).create(1, germans(gameData)));

      assertSeededBattleAgreement(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("France", gameData),
          attacking,
          defending,
          List.of());
    }
  }

  /**
   * Whole Revised battles under low luck, as the AI harness plays the map, at the size ProAI
   * weighs: a supported amphibious assault on an industrial territory with air, AA and bombarding
   * battleships; an armour-and-air breakthrough; a strafe that pulls out when only air is left; and
   * a fleet action with two-hit battleships, carriers, subs on both sides and loaded transports.
   */
  @Nested
  class RevisedLowLuckFullBattles {
    @Test
    void seededAmphibiousAssaultOnAnIndustrialTerritoryMatchesTheEngine() {
      final GameData gameData = revisedLowLuck();
      final Collection<Unit> attacking = infantry(gameData).create(6, russians(gameData));
      attacking.addAll(artillery(gameData).create(3, russians(gameData)));
      attacking.addAll(armour(gameData).create(3, russians(gameData)));
      attacking.addAll(fighter(gameData).create(3, russians(gameData)));
      attacking.addAll(bomber(gameData).create(1, russians(gameData)));
      final Collection<Unit> defending = infantry(gameData).create(9, germans(gameData));
      defending.addAll(artillery(gameData).create(2, germans(gameData)));
      defending.addAll(armour(gameData).create(2, germans(gameData)));
      defending.addAll(fighter(gameData).create(2, germans(gameData)));
      defending.addAll(aaGun(gameData).create(1, germans(gameData)));
      defending.addAll(factory(gameData).create(1, germans(gameData)));

      assertSeededBattleAgreement(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("Western Europe", gameData),
          attacking,
          defending,
          battleship(gameData).create(2, russians(gameData)));
    }

    @Test
    void seededArmourAndAirBreakthroughMatchesTheEngine() {
      final GameData gameData = revisedLowLuck();
      final Collection<Unit> attacking = infantry(gameData).create(2, germans(gameData));
      attacking.addAll(artillery(gameData).create(2, germans(gameData)));
      attacking.addAll(armour(gameData).create(5, germans(gameData)));
      attacking.addAll(fighter(gameData).create(6, germans(gameData)));
      attacking.addAll(bomber(gameData).create(2, germans(gameData)));
      final Collection<Unit> defending = infantry(gameData).create(10, russians(gameData));
      defending.addAll(artillery(gameData).create(1, russians(gameData)));
      defending.addAll(armour(gameData).create(3, russians(gameData)));
      defending.addAll(fighter(gameData).create(2, russians(gameData)));
      defending.addAll(aaGun(gameData).create(1, russians(gameData)));

      assertSeededBattleAgreement(
          gameData,
          germans(gameData),
          russians(gameData),
          territory("Karelia S.S.R.", gameData),
          attacking,
          defending,
          List.of());
    }

    @Test
    void seededStrafeThatRetreatsWhenOnlyAirIsLeftMatchesTheEngine() {
      final GameData gameData = revisedLowLuck();
      final Collection<Unit> attacking = infantry(gameData).create(4, russians(gameData));
      attacking.addAll(armour(gameData).create(3, russians(gameData)));
      attacking.addAll(fighter(gameData).create(4, russians(gameData)));
      attacking.addAll(bomber(gameData).create(2, russians(gameData)));
      final Collection<Unit> defending = infantry(gameData).create(9, germans(gameData));
      defending.addAll(artillery(gameData).create(1, germans(gameData)));
      defending.addAll(fighter(gameData).create(1, germans(gameData)));
      defending.addAll(aaGun(gameData).create(1, germans(gameData)));

      assertSeededBattleAgreement(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("Western Europe", gameData),
          attacking,
          defending,
          List.of(),
          RETREAT_WHEN_ONLY_AIR_LEFT);
    }

    @Test
    void seededFleetActionMatchesTheEngine() {
      final GameData gameData = revisedLowLuck();
      final Collection<Unit> attacking = battleship(gameData).create(2, americans(gameData));
      attacking.addAll(destroyer(gameData).create(2, americans(gameData)));
      attacking.addAll(carrier(gameData).create(1, americans(gameData)));
      attacking.addAll(fighter(gameData).create(2, americans(gameData)));
      attacking.addAll(submarine(gameData).create(2, americans(gameData)));
      attacking.addAll(bomber(gameData).create(1, americans(gameData)));
      final List<Unit> transports = transport(gameData).create(2, germans(gameData));
      final Collection<Unit> defending = new ArrayList<>(transports);
      for (final Unit carrier : transports) {
        defending.addAll(load(carrier, infantry(gameData).create(1, germans(gameData))));
        defending.addAll(load(carrier, artillery(gameData).create(1, germans(gameData))));
      }
      defending.addAll(battleship(gameData).create(1, germans(gameData)));
      defending.addAll(destroyer(gameData).create(1, germans(gameData)));
      defending.addAll(submarine(gameData).create(4, germans(gameData)));
      defending.addAll(carrier(gameData).create(1, germans(gameData)));
      defending.addAll(fighter(gameData).create(2, germans(gameData)));

      assertSeededBattleAgreement(
          gameData,
          americans(gameData),
          germans(gameData),
          territory("7 Sea Zone", gameData),
          attacking,
          defending,
          List.of());
    }
  }

  /**
   * Whole v3 battles at the size ProAI weighs, with the map's dice: an amphibious assault on an
   * industrial territory under battleship and cruiser bombardment whose casualties return fire, and
   * a fleet action with restricted transports, cruisers, air that cannot reach subs without a
   * destroyer, and subs on both sides.
   */
  @Nested
  class V3FullBattles {
    @Test
    void seededAmphibiousAssaultOnAnIndustrialTerritoryMatchesTheEngine() {
      final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
      final Collection<Unit> attacking = infantry(gameData).create(6, russians(gameData));
      attacking.addAll(artillery(gameData).create(3, russians(gameData)));
      attacking.addAll(armour(gameData).create(3, russians(gameData)));
      attacking.addAll(fighter(gameData).create(3, russians(gameData)));
      attacking.addAll(bomber(gameData).create(1, russians(gameData)));
      final Collection<Unit> defending = infantry(gameData).create(9, germans(gameData));
      defending.addAll(artillery(gameData).create(2, germans(gameData)));
      defending.addAll(armour(gameData).create(2, germans(gameData)));
      defending.addAll(fighter(gameData).create(2, germans(gameData)));
      defending.addAll(aaGun(gameData).create(1, germans(gameData)));
      defending.addAll(factory(gameData).create(1, germans(gameData)));
      final Collection<Unit> bombarding = battleship(gameData).create(1, russians(gameData));
      bombarding.addAll(unitType("cruiser", gameData).create(2, russians(gameData)));

      assertSeededBattleAgreement(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("France", gameData),
          attacking,
          defending,
          bombarding);
    }

    @Test
    void seededFleetActionMatchesTheEngine() {
      final GameData gameData = TestMapGameData.WW2V3_1942.getGameData();
      final Collection<Unit> attacking = battleship(gameData).create(1, americans(gameData));
      attacking.addAll(unitType("cruiser", gameData).create(2, americans(gameData)));
      attacking.addAll(carrier(gameData).create(1, americans(gameData)));
      attacking.addAll(fighter(gameData).create(2, americans(gameData)));
      attacking.addAll(bomber(gameData).create(2, americans(gameData)));
      attacking.addAll(submarine(gameData).create(2, americans(gameData)));
      final List<Unit> transports = transport(gameData).create(3, germans(gameData));
      final Collection<Unit> defending = new ArrayList<>(transports);
      for (final Unit carrier : transports) {
        defending.addAll(load(carrier, infantry(gameData).create(1, germans(gameData))));
        defending.addAll(load(carrier, armour(gameData).create(1, germans(gameData))));
      }
      defending.addAll(battleship(gameData).create(1, germans(gameData)));
      defending.addAll(destroyer(gameData).create(1, germans(gameData)));
      defending.addAll(submarine(gameData).create(3, germans(gameData)));
      defending.addAll(carrier(gameData).create(1, germans(gameData)));
      defending.addAll(fighter(gameData).create(2, germans(gameData)));

      assertSeededBattleAgreement(
          gameData,
          americans(gameData),
          germans(gameData),
          territory("5 Sea Zone", gameData),
          attacking,
          defending,
          List.of());
    }

    @Test
    void seededAirAndSubsAgainstAnUnescortedSubFleetMatchesTheEngine() {
      final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
      final Collection<Unit> attacking = fighter(gameData).create(3, americans(gameData));
      attacking.addAll(bomber(gameData).create(2, americans(gameData)));
      attacking.addAll(submarine(gameData).create(2, americans(gameData)));
      final Collection<Unit> defending = submarine(gameData).create(3, germans(gameData));
      defending.addAll(transport(gameData).create(2, germans(gameData)));
      defending.addAll(unitType("cruiser", gameData).create(1, germans(gameData)));

      assertSeededBattleAgreement(
          gameData,
          americans(gameData),
          germans(gameData),
          territory("5 Sea Zone", gameData),
          attacking,
          defending,
          List.of());
    }
  }

  private static Collection<Unit> load(final Unit carrier, final Collection<Unit> cargo) {
    cargo.forEach(unit -> unit.setTransportedBy(carrier));
    return cargo;
  }

  private static GameData revisedLowLuck() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    makeGameLowLuck(gameData);
    return gameData;
  }
}
