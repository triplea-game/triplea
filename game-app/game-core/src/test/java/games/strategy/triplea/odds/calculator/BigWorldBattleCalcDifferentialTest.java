package games.strategy.triplea.odds.calculator;

import static games.strategy.triplea.delegate.GameDataTestUtil.aaGun;
import static games.strategy.triplea.delegate.GameDataTestUtil.americans;
import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.artillery;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.bomber;
import static games.strategy.triplea.delegate.GameDataTestUtil.carrier;
import static games.strategy.triplea.delegate.GameDataTestUtil.destroyer;
import static games.strategy.triplea.delegate.GameDataTestUtil.factory;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.submarine;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static games.strategy.triplea.odds.calculator.BattleCalcAgreement.NO_RETREAT;
import static games.strategy.triplea.odds.calculator.BattleCalcAgreement.SEEDED_RUNS;
import static games.strategy.triplea.odds.calculator.BattleCalcAgreement.assertIdenticalSurvivorsUnderAlwaysHits;
import static games.strategy.triplea.odds.calculator.BattleCalcAgreement.assertSeededBattleAgreement;
import static games.strategy.triplea.odds.calculator.BattleCalcAgreement.bounded;
import static games.strategy.triplea.odds.calculator.BattleCalcAgreement.countByType;
import static games.strategy.triplea.odds.calculator.BattleCalcAgreement.engine;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.random.PlainRandomSource;
import games.strategy.triplea.delegate.battle.BattleResults;
import games.strategy.triplea.odds.calculator.context.model.BattleOptions;
import games.strategy.triplea.odds.calculator.context.model.BattleResult;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Differential gates on the rules Big World 1942 actually plays (WW2V2, two-hit battleships, LHTR
 * heavy bombers, battleship bombard, factories and AA guns in defended territories), so the bounded
 * calculator can be trusted to drive ProAI on that map. Same oracle as {@link
 * BattleCalcDifferentialTest}: the real {@link BattleCalculator} fed the same units and dice —
 * identical survivors and outcome under {@code alwaysHits}, win% and TUV swing within a tolerance
 * under a seeded source.
 */
class BigWorldBattleCalcDifferentialTest extends AbstractClientSettingTestCase {

  private static final long SEED = 20261025L;
  private static final BattleOptions RETREAT_WHEN_ONLY_AIR_LEFT =
      new BattleOptions(true, List.of(), List.of());

  /**
   * Infrastructure that cannot fight (a factory; an AA gun past its firing round) leaves the battle
   * before main combat ({@code RemoveNonCombatants}), so it can never soak a hit, and it does not
   * keep a beaten defender alive. Weakest-first ordering used to shed it ahead of infantry.
   */
  @Nested
  class Infrastructure {
    @Test
    void aFactoryCannotSoakTheHitThatKillsTheLastDefender() {
      final GameData gameData = bigWorld();
      final Collection<Unit> defending = infantry(gameData).create(1, germans(gameData));
      defending.addAll(factory(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("France", gameData),
          infantry(gameData).create(1, russians(gameData)),
          defending);
    }

    @Test
    void factoryAndAaGunCannotSoakHitsMeantForInfantry() {
      final GameData gameData = bigWorld();
      final Collection<Unit> attacking = infantry(gameData).create(2, russians(gameData));
      attacking.addAll(armour(gameData).create(1, russians(gameData)));
      final Collection<Unit> defending = infantry(gameData).create(3, germans(gameData));
      defending.addAll(aaGun(gameData).create(1, germans(gameData)));
      defending.addAll(factory(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("France", gameData),
          attacking,
          defending);
    }

    @Test
    void anAaGunFiresAtAirThenLeavesTheBattle() {
      final GameData gameData = bigWorld();
      final Collection<Unit> attacking = infantry(gameData).create(2, russians(gameData));
      attacking.addAll(fighter(gameData).create(2, russians(gameData)));
      final Collection<Unit> defending = infantry(gameData).create(2, germans(gameData));
      defending.addAll(aaGun(gameData).create(1, germans(gameData)));
      defending.addAll(factory(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("France", gameData),
          attacking,
          defending);
    }

    @Test
    void seededAttackOnADefendedFactoryTerritoryMatchesTheEngine() {
      final GameData gameData = bigWorld();
      final Collection<Unit> attacking = infantry(gameData).create(3, russians(gameData));
      attacking.addAll(armour(gameData).create(2, russians(gameData)));
      attacking.addAll(fighter(gameData).create(1, russians(gameData)));
      final Collection<Unit> defending = infantry(gameData).create(4, germans(gameData));
      defending.addAll(aaGun(gameData).create(1, germans(gameData)));
      defending.addAll(factory(gameData).create(1, germans(gameData)));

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
   * Bombarding battleships fire once, in round 1, before general combat ({@code NavalBombardment});
   * with Big World's default (no bombard return fire) their casualties are cleared before they can
   * shoot back. Bombarders are not in the battle, so they are never hit and never survivors.
   */
  @Nested
  class Bombard {
    @Test
    void aBombardingBattleshipKillsADefenderBeforeItCanFire() {
      final GameData gameData = bigWorld();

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
    void bombardFiresOnlyInTheFirstRoundAndNeverHitsInfrastructure() {
      final GameData gameData = bigWorld();
      final Collection<Unit> defending = infantry(gameData).create(4, germans(gameData));
      defending.addAll(factory(gameData).create(1, germans(gameData)));
      defending.addAll(aaGun(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("France", gameData),
          infantry(gameData).create(2, russians(gameData)),
          defending,
          battleship(gameData).create(1, russians(gameData)));
    }

    @Test
    void seededAmphibiousAssaultWithBombardMatchesTheEngine() {
      final GameData gameData = bigWorld();
      final Collection<Unit> attacking = infantry(gameData).create(3, russians(gameData));
      attacking.addAll(armour(gameData).create(1, russians(gameData)));
      final Collection<Unit> defending = infantry(gameData).create(4, germans(gameData));
      defending.addAll(factory(gameData).create(1, germans(gameData)));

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
   * The engine's default casualty pick spends every spare hit point of a multi-HP unit (a Big World
   * battleship) before it kills anything ({@code CasualtySelector#getDefaultCasualties}), so a
   * battleship soaks a hit that would otherwise sink an escort.
   */
  @Nested
  class TwoHitBattleships {
    @Test
    void aBattleshipTakesDamageBeforeAnEscortDies() {
      final GameData gameData = bigWorld();
      final Collection<Unit> defending = battleship(gameData).create(1, germans(gameData));
      defending.addAll(destroyer(gameData).create(2, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          territory("SZ 17 English Channel", gameData),
          destroyer(gameData).create(2, americans(gameData)),
          defending);
    }

    @Test
    void anAttackingBattleshipSoaksTheFirstHit() {
      final GameData gameData = bigWorld();
      final Collection<Unit> attacking = battleship(gameData).create(1, americans(gameData));
      attacking.addAll(destroyer(gameData).create(1, americans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          territory("SZ 17 English Channel", gameData),
          attacking,
          submarine(gameData).create(1, germans(gameData)));
    }

    @Test
    void seededMixedFleetBattleMatchesTheEngine() {
      final GameData gameData = bigWorld();
      final Collection<Unit> attacking = battleship(gameData).create(1, americans(gameData));
      attacking.addAll(destroyer(gameData).create(2, americans(gameData)));
      attacking.addAll(fighter(gameData).create(2, americans(gameData)));
      final Collection<Unit> defending = battleship(gameData).create(1, germans(gameData));
      defending.addAll(carrier(gameData).create(1, germans(gameData)));
      defending.addAll(fighter(gameData).create(2, germans(gameData)));
      defending.addAll(submarine(gameData).create(2, germans(gameData)));

      assertSeededBattleAgreement(
          gameData,
          americans(gameData),
          germans(gameData),
          territory("SZ 17 English Channel", gameData),
          attacking,
          defending,
          List.of());
    }
  }

  /**
   * Land cargo in a sea battle is not in the fight: it sinks with its transport and never keeps its
   * side alive. Big World transports carry mixed loads (infantry plus armour or artillery).
   */
  @Nested
  class MixedCargo {
    @Test
    void aSunkTransportTakesBothCargoTypesDownWithIt() {
      final GameData gameData = bigWorld();
      final List<Unit> transports = transport(gameData).create(1, germans(gameData));
      final Collection<Unit> defending = new ArrayList<>(transports);
      defending.addAll(load(transports.get(0), infantry(gameData).create(1, germans(gameData))));
      defending.addAll(load(transports.get(0), armour(gameData).create(1, germans(gameData))));
      defending.addAll(destroyer(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          territory("SZ 17 English Channel", gameData),
          destroyer(gameData).create(2, americans(gameData)),
          defending);
    }

    @Test
    void seededAttackOnLoadedTransportsMatchesTheEngine() {
      final GameData gameData = bigWorld();
      final List<Unit> transports = transport(gameData).create(2, germans(gameData));
      final Collection<Unit> defending = new ArrayList<>(transports);
      for (final Unit carrier : transports) {
        defending.addAll(load(carrier, infantry(gameData).create(1, germans(gameData))));
        defending.addAll(load(carrier, armour(gameData).create(1, germans(gameData))));
      }
      defending.addAll(destroyer(gameData).create(1, germans(gameData)));
      final Collection<Unit> attacking = destroyer(gameData).create(1, americans(gameData));
      attacking.addAll(fighter(gameData).create(1, americans(gameData)));

      assertSeededBattleAgreement(
          gameData,
          americans(gameData),
          germans(gameData),
          territory("SZ 17 English Channel", gameData),
          attacking,
          defending,
          List.of());
    }
  }

  /**
   * Only the attacker retreats: the engine never asks a defender ({@code DummyPlayer#retreatQuery}
   * is reached for the attacker and for submerging subs only), and an attacker that retreats, or
   * whose every unit evades, loses the battle ({@code OffensiveGeneralRetreat}, {@code
   * EvaderRetreat}). ProAI's strafe check runs with {@code retreatWhenOnlyAirLeft}.
   */
  @Nested
  class Retreat {
    @Test
    void seededStrafeWithAirRetreatMatchesTheEngine() {
      final GameData gameData = bigWorld();
      final Collection<Unit> attacking = infantry(gameData).create(2, russians(gameData));
      attacking.addAll(armour(gameData).create(1, russians(gameData)));
      attacking.addAll(fighter(gameData).create(2, russians(gameData)));
      final Collection<Unit> defending = infantry(gameData).create(3, germans(gameData));
      defending.addAll(fighter(gameData).create(2, germans(gameData)));

      assertSeededBattleAgreement(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("France", gameData),
          attacking,
          defending,
          List.of(),
          RETREAT_WHEN_ONLY_AIR_LEFT);
    }
  }

  /**
   * When two unit types tie on every casualty criterion (a Big World destroyer and sub: same
   * strength, cost and both sub/destroyer), the engine's stable sort and reversal take the
   * last-listed one first ({@code CasualtyOrderOfLosses}). The pick decides whether the subs stay
   * pinned, so it has to follow the caller's unit order, not a hash order.
   */
  @Nested
  class CasualtyTies {
    @Test
    void theLastListedOfTwoTiedTypesDiesFirst() {
      final GameData gameData = bigWorld();
      final Collection<Unit> defending = destroyer(gameData).create(1, germans(gameData));
      defending.addAll(submarine(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          territory("SZ 17 English Channel", gameData),
          destroyer(gameData).create(1, americans(gameData)),
          defending);
    }

    @Test
    void theLastListedOfTwoTiedTypesDiesFirstInEitherOrder() {
      final GameData gameData = bigWorld();
      final Collection<Unit> defending = submarine(gameData).create(1, germans(gameData));
      defending.addAll(destroyer(gameData).create(1, germans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          territory("SZ 17 English Channel", gameData),
          destroyer(gameData).create(1, americans(gameData)),
          defending);
    }
  }

  /**
   * Big World is WW2V2: a sub whose enemy fields a destroyer still fires in the sub phase, beside
   * the enemy's sneak attack, but its own victims are not cleared and fire back in general combat
   * ({@code OffensiveFirstStrike}, {@code ClearFirstStrikeCasualties#getSidesToClear}).
   */
  @Nested
  class Ww2v2Submarines {
    @Test
    void aPinnedDefendingSubStillFiresWhileTheAttackingSubsSneak() {
      final GameData gameData = bigWorld();
      final Collection<Unit> attacking = submarine(gameData).create(1, americans(gameData));
      attacking.addAll(destroyer(gameData).create(1, americans(gameData)));

      assertIdenticalSurvivorsUnderAlwaysHits(
          gameData,
          americans(gameData),
          germans(gameData),
          territory("SZ 17 English Channel", gameData),
          attacking,
          submarine(gameData).create(2, germans(gameData)));
    }

    @Test
    void seededSubsAgainstAMixedFleetMatchTheEngine() {
      final GameData gameData = bigWorld();
      final Collection<Unit> attacking = submarine(gameData).create(3, germans(gameData));
      attacking.addAll(fighter(gameData).create(1, germans(gameData)));
      final Collection<Unit> defending = destroyer(gameData).create(1, americans(gameData));
      defending.addAll(submarine(gameData).create(1, americans(gameData)));
      defending.addAll(transport(gameData).create(1, americans(gameData)));

      assertSeededBattleAgreement(
          gameData,
          germans(gameData),
          americans(gameData),
          territory("SZ 17 English Channel", gameData),
          attacking,
          defending,
          List.of());
    }
  }

  /**
   * The engine picks AA casualties at random among the planes ({@code
   * AaCasualtySelector#findRandomTargets}), not by the casualty order, so a gun is as likely to
   * drop a bomber as a fighter.
   */
  @Nested
  class AaCasualties {
    @Test
    void seededAaFireKillsBombersAsOftenAsTheEngine() {
      final GameData gameData = bigWorld();
      final Collection<Unit> attacking = fighter(gameData).create(4, russians(gameData));
      attacking.addAll(bomber(gameData).create(4, russians(gameData)));
      final Collection<Unit> defending = infantry(gameData).create(1, germans(gameData));
      defending.addAll(aaGun(gameData).create(1, germans(gameData)));
      final Territory france = territory("France", gameData);

      final List<BattleResults> engine =
          engine(
                  gameData,
                  russians(gameData),
                  germans(gameData),
                  france,
                  attacking,
                  defending,
                  List.of(),
                  NO_RETREAT,
                  new PlainRandomSource(SEED),
                  SEEDED_RUNS)
              .getResults();
      final List<BattleResult> bounded =
          bounded(
                  russians(gameData),
                  germans(gameData),
                  france,
                  attacking,
                  defending,
                  List.of(),
                  NO_RETREAT,
                  new PlainRandomSource(SEED),
                  SEEDED_RUNS)
              .results();

      final double engineBombers =
          engine.stream()
              .mapToInt(r -> countByType(r.getRemainingAttackingUnits()).getOrDefault("bomber", 0))
              .average()
              .orElseThrow();
      final double boundedBombers =
          bounded.stream()
              .mapToInt(r -> countByType(r.attackerSurvivors()).getOrDefault("bomber", 0))
              .average()
              .orElseThrow();
      assertThat(boundedBombers).as("mean surviving bombers").isCloseTo(engineBombers, within(0.1));
    }
  }

  /**
   * Whole Big World battles of the size ProAI weighs: a supported land assault with air, AA, a
   * factory and bombarding battleships, and a fleet action with two-hit battleships, carriers, subs
   * on both sides and loaded transports. Win% and the TUV swing ProAI scores must track the engine.
   */
  @Nested
  class FullBattles {
    @Test
    void seededAmphibiousAssaultOnAnIndustrialTerritoryMatchesTheEngine() {
      final GameData gameData = bigWorld();
      final Collection<Unit> attacking = infantry(gameData).create(6, russians(gameData));
      attacking.addAll(artillery(gameData).create(3, russians(gameData)));
      attacking.addAll(armour(gameData).create(3, russians(gameData)));
      attacking.addAll(fighter(gameData).create(3, russians(gameData)));
      attacking.addAll(bomber(gameData).create(1, russians(gameData)));
      final Collection<Unit> defending = infantry(gameData).create(8, germans(gameData));
      defending.addAll(artillery(gameData).create(2, germans(gameData)));
      defending.addAll(armour(gameData).create(2, germans(gameData)));
      defending.addAll(fighter(gameData).create(2, germans(gameData)));
      defending.addAll(aaGun(gameData).create(1, germans(gameData)));
      defending.addAll(factory(gameData).create(1, germans(gameData)));

      assertSeededBattleAgreement(
          gameData,
          russians(gameData),
          germans(gameData),
          territory("France", gameData),
          attacking,
          defending,
          battleship(gameData).create(2, russians(gameData)));
    }

    @Test
    void seededFleetActionMatchesTheEngine() {
      final GameData gameData = bigWorld();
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
          territory("SZ 17 English Channel", gameData),
          attacking,
          defending,
          List.of());
    }

    @Test
    void seededArmourAndAirBreakthroughMatchesTheEngine() {
      final GameData gameData = bigWorld();
      final Collection<Unit> attacking = infantry(gameData).create(2, germans(gameData));
      attacking.addAll(artillery(gameData).create(2, germans(gameData)));
      attacking.addAll(armour(gameData).create(5, germans(gameData)));
      attacking.addAll(fighter(gameData).create(2, germans(gameData)));
      attacking.addAll(bomber(gameData).create(2, germans(gameData)));
      final Collection<Unit> defending = infantry(gameData).create(7, russians(gameData));
      defending.addAll(artillery(gameData).create(1, russians(gameData)));
      defending.addAll(armour(gameData).create(2, russians(gameData)));
      defending.addAll(fighter(gameData).create(1, russians(gameData)));
      defending.addAll(aaGun(gameData).create(1, russians(gameData)));

      assertSeededBattleAgreement(
          gameData,
          germans(gameData),
          russians(gameData),
          territory("France", gameData),
          attacking,
          defending,
          List.of());
    }
  }

  /**
   * Big World as a running game sees it: the map sets "Two hit battleship", which the
   * initialization delegate (not run for a bare fixture) applies by giving battleships 2 HP.
   */
  private static GameData bigWorld() {
    final GameData gameData = TestMapGameData.BIG_WORLD_1942.getGameData();
    battleship(gameData).getUnitAttachment().setHitPoints(2);
    return gameData;
  }

  private static Collection<Unit> load(final Unit carrier, final Collection<Unit> cargo) {
    cargo.forEach(unit -> unit.setTransportedBy(carrier));
    return cargo;
  }
}
