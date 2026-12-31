package games.strategy.triplea.ui;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.triplea.odds.calculator.BattleOddsOptions;
import games.strategy.triplea.odds.calculator.IBattleCalculator;
import games.strategy.triplea.odds.calculator.PendingBattleSetup;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.panels.map.BattleOddsCard;
import games.strategy.triplea.ui.panels.map.OpeningOdds;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;

/**
 * Works out the odds of battles as they begin, one at a time on a background thread. The battle can
 * go on meanwhile, or be over for long, so the units fight as they were when the odds were made.
 */
@Slf4j
final class OpeningOddsCalculator {
  private record UnitState(int hits, boolean amphibious) {
    static UnitState of(final Unit unit) {
      return new UnitState(unit.getHits(), unit.getWasAmphibious());
    }
  }

  private record Opening(PendingBattleSetup setup, Map<Unit, UnitState> units, OpeningOdds odds) {
    boolean isSameAs(final Opening other) {
      return setup.attacker().equals(other.setup.attacker())
          && setup.isSameBattleAs(other.setup)
          && units.equals(other.units);
    }
  }

  private final GameData data;
  private final Runnable resultListener;
  private final ExecutorService executor =
      Executors.newSingleThreadExecutor(
          runnable -> {
            final Thread thread = new Thread(runnable, "Opening odds calculator");
            thread.setDaemon(true);
            return thread;
          });
  // guarded by this
  private final Map<Territory, Opening> lastOpenings = new HashMap<>();
  private volatile @Nullable IBattleCalculator calculator;

  /**
   * @param resultListener runs on the event dispatch thread after odds are known
   */
  OpeningOddsCalculator(final GameData data, final Runnable resultListener) {
    this.data = data;
    this.resultListener = resultListener;
  }

  /**
   * The same odds again for a battle that didn't change, so that they stay as the player saw them.
   * Empty when the player turned the odds off. Caller must hold the data read lock.
   */
  synchronized Optional<OpeningOdds> oddsOf(final PendingBattleSetup setup) {
    if (ClientSetting.popupBattleCalcSimulationCount.getValueOrThrow() <= 0) {
      return Optional.empty();
    }
    final Map<Unit, UnitState> units =
        Stream.of(setup.attackingUnits(), setup.defendingUnits(), setup.bombardingUnits())
            .flatMap(Collection::stream)
            .distinct()
            .collect(Collectors.toMap(unit -> unit, UnitState::of));
    final Opening last = lastOpenings.get(setup.territory());
    final Opening opening =
        new Opening(
            setup,
            units,
            new OpeningOdds(
                result ->
                    calculateInBackground(
                        setup,
                        units,
                        odds -> {
                          result.accept(odds);
                          resultListener.run();
                        })));
    if (last != null && last.isSameAs(opening)) {
      return Optional.of(last.odds());
    }
    lastOpenings.put(setup.territory(), opening);
    return Optional.of(opening.odds());
  }

  void shutDown() {
    executor.shutdownNow();
    final IBattleCalculator running = calculator;
    if (running != null) {
      running.cancel();
    }
  }

  private void calculateInBackground(
      final PendingBattleSetup setup,
      final Map<Unit, UnitState> units,
      final Consumer<Optional<BattleOddsCard>> result) {
    try {
      executor.execute(
          () -> {
            final Optional<BattleOddsCard> odds = calculateOrEmpty(setup, units);
            SwingUtilities.invokeLater(() -> result.accept(odds));
          });
    } catch (final RejectedExecutionException e) {
      result.accept(Optional.empty());
    }
  }

  private Optional<BattleOddsCard> calculateOrEmpty(
      final PendingBattleSetup setup, final Map<Unit, UnitState> units) {
    try {
      return calculate(setup, units);
    } catch (final RuntimeException e) {
      // the battle can be fought without the odds
      log.info("Opening odds failed", e);
      return Optional.empty();
    }
  }

  private Optional<BattleOddsCard> calculate(
      final PendingBattleSetup setup, final Map<Unit, UnitState> units) {
    final Optional<GameData> copy = copyWith(units);
    if (copy.isEmpty()) {
      return Optional.empty();
    }
    final BattleOddsOptions options = BattleOddsOptions.defaults();
    final IBattleCalculator calc = PopupBattleCalculator.newCalculatorFor(options.forBattle(setup));
    calculator = calc;
    try {
      calc.setGameData(copy.get());
      return PopupBattleCalculator.simulate(
          calc,
          setup,
          options,
          ClientSetting.popupBattleCalcSimulationCount.getValueOrThrow(),
          data);
    } finally {
      calculator = null;
      // releases the copies that the simulation workers hold
      calc.setGameData(null);
    }
  }

  private Optional<GameData> copyWith(final Map<Unit, UnitState> units) {
    final Optional<byte[]> bytes;
    // writing the game takes the write lock, which a read lock held here would block forever
    try (GameData.Unlocker ignored = data.acquireWriteLock()) {
      bytes = GameDataUtils.gameDataToBytes(data, GameDataManager.Options.forBattleCalculator());
    }
    final Optional<GameData> copy = bytes.flatMap(GameDataUtils::createGameDataFromBytes);
    copy.ifPresent(
        gameData ->
            units.forEach(
                (unit, state) -> {
                  final Unit copied = gameData.getUnits().get(unit.getId());
                  copied.setHits(state.hits());
                  copied.setWasAmphibious(state.amphibious());
                }));
    return copy;
  }
}
