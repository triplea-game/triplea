package games.strategy.triplea.odds.calculator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.random.IRandomSource;
import games.strategy.engine.random.PlainRandomSource;
import games.strategy.engine.random.ScriptedRandomSource;
import games.strategy.triplea.delegate.TerritoryEffectHelper;
import games.strategy.triplea.delegate.battle.BattleResults;
import games.strategy.triplea.odds.calculator.adapter.BoundedContextAggregateResults;
import games.strategy.triplea.odds.calculator.adapter.CargoSurvivors;
import games.strategy.triplea.odds.calculator.adapter.EngineRandomSource;
import games.strategy.triplea.odds.calculator.adapter.GameDataBattleAdapter;
import games.strategy.triplea.odds.calculator.context.model.BattleOptions;
import games.strategy.triplea.odds.calculator.context.model.BattleResult;
import games.strategy.triplea.odds.calculator.context.model.BattleScenario;
import games.strategy.triplea.odds.calculator.context.model.Force;
import games.strategy.triplea.odds.calculator.context.model.Outcome;
import games.strategy.triplea.odds.calculator.context.model.SimulationResults;
import games.strategy.triplea.odds.calculator.context.reference.ReferenceBattleSimulator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.experimental.UtilityClass;

/**
 * Runs one battle through the engine ({@link BattleCalculator}, the oracle) and through the bounded
 * simulator with the same units and dice, and asserts that the two agree.
 */
@UtilityClass
class BattleCalcAgreement {
  static final int SEEDED_RUNS = 2000;
  static final BattleOptions NO_RETREAT = new BattleOptions(false, List.of(), List.of());

  private static final long SEED = 20261026L;

  static void assertIdenticalSurvivorsUnderAlwaysHits(
      final GameData gameData,
      final GamePlayer attacker,
      final GamePlayer defender,
      final Territory location,
      final Collection<Unit> attacking,
      final Collection<Unit> defending) {
    assertIdenticalSurvivorsUnderAlwaysHits(
        gameData, attacker, defender, location, attacking, defending, List.of());
  }

  /**
   * One {@code alwaysHits} run through the engine and the bounded simulator must leave the same
   * survivors by type on each side and the same winner.
   */
  static void assertIdenticalSurvivorsUnderAlwaysHits(
      final GameData gameData,
      final GamePlayer attacker,
      final GamePlayer defender,
      final Territory location,
      final Collection<Unit> attacking,
      final Collection<Unit> defending,
      final Collection<Unit> bombarding) {
    final ScriptedRandomSource dice = ScriptedRandomSource.alwaysHits();
    final BattleResults engine =
        engine(
                gameData,
                attacker,
                defender,
                location,
                attacking,
                defending,
                bombarding,
                NO_RETREAT,
                dice,
                1)
            .getResults()
            .get(0);
    final BattleResult bounded =
        bounded(attacker, defender, location, attacking, defending, bombarding, NO_RETREAT, dice, 1)
            .results()
            .get(0);

    assertThat(countByType(bounded.attackerSurvivors()))
        .as("attacker survivors")
        .isEqualTo(countByType(engine.getRemainingAttackingUnits()));
    assertThat(countByType(bounded.defenderSurvivors()))
        .as("defender survivors")
        .isEqualTo(countByType(engine.getRemainingDefendingUnits()));
    assertThat(bounded.outcome()).as("outcome").isEqualTo(outcomeOf(engine));
  }

  /**
   * Same-seed runs through both paths must agree on attacker and defender win% within 4 points, and
   * on the mean TUV swing ProAI scores attacks by within 2.5 TUV or 10% of the engine's, whichever
   * is larger. A distributional guard: the two paths consume dice in different orders.
   */
  static void assertSeededBattleAgreement(
      final GameData gameData,
      final GamePlayer attacker,
      final GamePlayer defender,
      final Territory location,
      final Collection<Unit> attacking,
      final Collection<Unit> defending,
      final Collection<Unit> bombarding) {
    assertSeededBattleAgreement(
        gameData, attacker, defender, location, attacking, defending, bombarding, NO_RETREAT);
  }

  static void assertSeededBattleAgreement(
      final GameData gameData,
      final GamePlayer attacker,
      final GamePlayer defender,
      final Territory location,
      final Collection<Unit> attacking,
      final Collection<Unit> defending,
      final Collection<Unit> bombarding,
      final BattleOptions options) {
    final AggregateResults engine =
        engine(
            gameData,
            attacker,
            defender,
            location,
            attacking,
            defending,
            bombarding,
            options,
            new PlainRandomSource(SEED),
            SEEDED_RUNS);
    final AggregateResults bounded =
        new BoundedContextAggregateResults(
            bounded(
                attacker,
                defender,
                location,
                attacking,
                defending,
                bombarding,
                options,
                new PlainRandomSource(SEED),
                SEEDED_RUNS),
            attacking,
            defending);

    assertThat(bounded.getAttackerWinPercent())
        .as("attacker win%")
        .isCloseTo(engine.getAttackerWinPercent(), within(0.04));
    assertThat(bounded.getDefenderWinPercent())
        .as("defender win%")
        .isCloseTo(engine.getDefenderWinPercent(), within(0.04));
    final double engineSwing =
        engine.getAverageTuvSwing(attacker, attacking, defender, defending, gameData);
    assertThat(bounded.getAverageTuvSwing(attacker, attacking, defender, defending, gameData))
        .as("mean TUV swing")
        .isCloseTo(engineSwing, within(Math.max(2.5, Math.abs(engineSwing) * 0.1)));
  }

  static AggregateResults engine(
      final GameData gameData,
      final GamePlayer attacker,
      final GamePlayer defender,
      final Territory location,
      final Collection<Unit> attacking,
      final Collection<Unit> defending,
      final Collection<Unit> bombarding,
      final BattleOptions options,
      final IRandomSource dice,
      final int runs) {
    final BattleCalculator oracle = new BattleCalculator(gameData);
    oracle.setRandomSource(dice);
    return oracle.calculate(
        attacker,
        defender,
        location,
        attacking,
        defending,
        bombarding,
        TerritoryEffectHelper.getEffects(location),
        options.retreatWhenOnlyAirLeft(),
        runs);
  }

  static SimulationResults bounded(
      final GamePlayer attacker,
      final GamePlayer defender,
      final Territory location,
      final Collection<Unit> attacking,
      final Collection<Unit> defending,
      final Collection<Unit> bombarding,
      final BattleOptions options,
      final IRandomSource dice,
      final int runs) {
    final BattleScenario scenario =
        new GameDataBattleAdapter()
            .toScenario(
                attacker,
                defender,
                location,
                attacking,
                defending,
                bombarding,
                TerritoryEffectHelper.getEffects(location),
                options);
    return CargoSurvivors.settle(
        new ReferenceBattleSimulator().simulate(scenario, runs, new EngineRandomSource(dice)),
        scenario,
        attacking,
        defending);
  }

  private static Outcome outcomeOf(final BattleResults engine) {
    if (engine.attackerWon()) {
      return Outcome.ATTACKER_WINS;
    }
    return engine.defenderWon() ? Outcome.DEFENDER_WINS : Outcome.DRAW;
  }

  static Map<String, Integer> countByType(final Collection<Unit> units) {
    final Map<String, Integer> counts = new HashMap<>();
    for (final Unit unit : new ArrayList<>(units)) {
      counts.merge(unit.getType().getName(), 1, Integer::sum);
    }
    return counts;
  }

  static Map<String, Integer> countByType(final Force survivors) {
    final Map<String, Integer> counts = new HashMap<>();
    survivors
        .counts()
        .forEach((key, count) -> counts.merge(key.profile().type().name(), count, Integer::sum));
    return counts;
  }
}
