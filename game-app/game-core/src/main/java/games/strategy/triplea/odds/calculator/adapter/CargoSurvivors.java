package games.strategy.triplea.odds.calculator.adapter;

import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.odds.calculator.context.model.BattleResult;
import games.strategy.triplea.odds.calculator.context.model.BattleScenario;
import games.strategy.triplea.odds.calculator.context.model.CombatFlag;
import games.strategy.triplea.odds.calculator.context.model.Force;
import games.strategy.triplea.odds.calculator.context.model.Key;
import games.strategy.triplea.odds.calculator.context.model.SimulationResults;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import lombok.experimental.UtilityClass;
import org.triplea.java.collections.CollectionUtils;

/**
 * Settles which cargo is left after a simulated sea battle. The simulator pools a side's cargo, so
 * the first transport it sinks takes a full load down even if most transports are empty. The engine
 * sinks each transport with what is aboard, empty ones first ({@code UnitBattleComparator}). Cargo
 * never fights, so settling it afterwards changes nothing else.
 */
@UtilityClass
public class CargoSurvivors {
  public static SimulationResults settle(
      final SimulationResults results,
      final BattleScenario scenario,
      final Collection<Unit> attacking,
      final Collection<Unit> defending) {
    final UnaryOperator<Force> attackers = settler(scenario.attackers(), attacking);
    final UnaryOperator<Force> defenders = settler(scenario.defenders(), defending);
    return new SimulationResults(
        results.results().stream()
            .map(
                run ->
                    new BattleResult(
                        attackers.apply(run.attackerSurvivors()),
                        defenders.apply(run.defenderSurvivors()),
                        run.roundsFought(),
                        run.outcome()))
            .toList());
  }

  /** Leaves a side alone if it has no cargo at sea, or cargo that no transport of it carries. */
  private static UnaryOperator<Force> settler(final Force start, final Collection<Unit> units) {
    final List<Key> cargoKeys =
        start.counts().keySet().stream().filter(CargoSurvivors::isCargo).toList();
    final List<Unit> cargo = CollectionUtils.getMatches(units, Matches.unitIsLand());
    if (cargoKeys.isEmpty()
        || !cargo.stream().map(Unit::getTransportedBy).allMatch(new HashSet<>(units)::contains)) {
      return UnaryOperator.identity();
    }
    final List<Unit> fullestFirst =
        units.stream()
            .sorted(
                Comparator.comparingInt((Unit unit) -> unit.getTransporting(cargo).size())
                    .reversed())
            .toList();
    return survivors -> settle(survivors, cargoKeys, cargo, fullestFirst);
  }

  private static Force settle(
      final Force survivors,
      final List<Key> cargoKeys,
      final List<Unit> cargo,
      final List<Unit> fullestFirst) {
    final Map<Key, Integer> counts = new LinkedHashMap<>(survivors.counts());
    counts.keySet().removeIf(CargoSurvivors::isCargo);
    final Set<Unit> afloat =
        new HashSet<>(SurvivorMapper.selectOriginals(new Force(counts), fullestFirst));
    for (final Unit unit : cargo) {
      if (afloat.contains(unit.getTransportedBy())) {
        counts.merge(keyOf(unit, cargoKeys), 1, Integer::sum);
      }
    }
    return new Force(counts);
  }

  private static Key keyOf(final Unit unit, final List<Key> cargoKeys) {
    return cargoKeys.stream()
        .filter(key -> key.profile().type().name().equals(unit.getType().getName()))
        .findFirst()
        .orElseThrow();
  }

  private static boolean isCargo(final Key key) {
    return key.profile().flags().contains(CombatFlag.IS_DEPENDENT);
  }
}
