package games.strategy.triplea.ui;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.events.TerritoryListener;
import games.strategy.triplea.odds.calculator.AggregateResults;
import games.strategy.triplea.odds.calculator.BattleCalculatorFactory;
import games.strategy.triplea.odds.calculator.IBattleCalculator;
import games.strategy.triplea.odds.calculator.PendingBattleSetup;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.panels.map.BattleOddsCard;
import games.strategy.triplea.ui.panels.map.BattleOddsCard.Side;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;

/**
 * Keeps an odds card next to every battle the player sets up during combat move. Battles are
 * simulated one at a time on a single background thread, and only those whose units changed, so
 * several cards recalculating never compete with the map for CPU.
 */
@Slf4j
final class PopupBattleCalculator {
  /** Where the cards go; the map panel in the game. */
  interface CardDisplay {
    void setBattleOddsCards(List<BattleOddsCard> cards);

    void setBattleOddsCardsVisible(boolean visible);
  }

  // long enough to merge the remove + add events of one move into a single recalculation
  private static final long DEBOUNCE_MILLIS = 200;

  private record Entry(PendingBattleSetup setup, BattleOddsCard card) {}

  private final GameData data;
  private final CardDisplay display;
  private final BiFunction<GameData, GamePlayer, List<PendingBattleSetup>> battleFinder;
  private final Supplier<IBattleCalculator> calculatorFactory;
  private final ScheduledExecutorService executor =
      Executors.newSingleThreadScheduledExecutor(
          runnable -> {
            final Thread thread = new Thread(runnable, "Popup battle calculator");
            thread.setDaemon(true);
            return thread;
          });
  private final TerritoryListener territoryListener =
      new TerritoryListener() {
        @Override
        public void unitsChanged(final Territory territory) {
          scheduleRefresh();
        }

        @Override
        public void ownerChanged(final Territory territory) {
          scheduleRefresh();
        }

        @Override
        public void attachmentChanged(final Territory territory) {}
      };

  // guarded by this
  private @Nullable GamePlayer attacker;
  private @Nullable GameStep step;
  private @Nullable IBattleCalculator calculator;
  private @Nullable ScheduledFuture<?> pendingRefresh;
  // BattleCalculator keeps a cancel until the end of its next run, so only cancel a running one
  private boolean simulating;
  private int generation;
  private boolean hidden;
  private boolean hiddenByPlayer;
  private List<BattleOddsCard> shownCards = List.of();

  // only touched on the executor thread
  private Map<Territory, Entry> entries = Map.of();
  private @Nullable IBattleCalculator copiedFor;
  private @Nullable CopiedUnits inCopy;

  /** For the host, including local games: only the host's battle tracker is kept up to date. */
  static PopupBattleCalculator forHost(final GameData data, final CardDisplay display) {
    return new PopupBattleCalculator(
        data, display, PendingBattleSetup::findAll, BattleCalculatorFactory::newBattleCalculator);
  }

  static PopupBattleCalculator forJoinedPlayer(final GameData data, final CardDisplay display) {
    return new PopupBattleCalculator(
        data,
        display,
        PendingBattleSetup::findAllForJoinedPlayer,
        BattleCalculatorFactory::newBattleCalculator);
  }

  @VisibleForTesting
  PopupBattleCalculator(
      final GameData data,
      final CardDisplay display,
      final Supplier<IBattleCalculator> calculatorFactory) {
    this(data, display, PendingBattleSetup::findAll, calculatorFactory);
  }

  private PopupBattleCalculator(
      final GameData data,
      final CardDisplay display,
      final BiFunction<GameData, GamePlayer, List<PendingBattleSetup>> battleFinder,
      final Supplier<IBattleCalculator> calculatorFactory) {
    this.data = data;
    this.display = display;
    this.battleFinder = battleFinder;
    this.calculatorFactory = calculatorFactory;
  }

  /**
   * Starts showing cards for the attacker's combat move; repeat calls in the same step are no-ops.
   */
  void start(final GamePlayer player) {
    // read before locking this: data change listeners take this lock while the data is locked
    final GameStep currentStep = currentStep();
    synchronized (this) {
      start(player, currentStep);
    }
  }

  private void start(final GamePlayer player, final GameStep currentStep) {
    if (player.equals(attacker) && currentStep == step) {
      return;
    }
    stop();
    if (ClientSetting.popupBattleCalcSimulationCount.getValueOrThrow() <= 0) {
      return;
    }
    attacker = player;
    step = currentStep;
    hiddenByPlayer = false;
    calculator = calculatorFactory.get();
    data.addTerritoryListener(territoryListener);
    scheduleRefresh();
  }

  void stopIfStepChanged() {
    final GameStep currentStep = currentStep();
    synchronized (this) {
      if (attacker != null && currentStep != step) {
        stop();
      }
    }
  }

  synchronized void stop() {
    if (attacker == null) {
      return;
    }
    data.removeTerritoryListener(territoryListener);
    generation++;
    if (pendingRefresh != null) {
      pendingRefresh.cancel(false);
    }
    final IBattleCalculator finishedCalculator = calculator;
    finishedCalculator.cancel();
    executor.execute(
        () -> {
          entries = Map.of();
          copiedFor = null;
          // releases the cloned game data the simulation workers hold
          finishedCalculator.setGameData(null);
        });
    attacker = null;
    step = null;
    calculator = null;
    showCards(List.of());
  }

  /** Hides the cards while the map shows history, where they would describe the wrong state. */
  synchronized void setHidden(final boolean hidden) {
    this.hidden = hidden;
    updateMap();
  }

  /**
   * Lets the player clear the cards off the map for a look at it, and bring them back. With no
   * cards up there is nothing to hide, and a hidden state nobody can see would carry over.
   */
  synchronized void toggleShownByPlayer() {
    if (!hiddenByPlayer && shownCards.isEmpty()) {
      return;
    }
    hiddenByPlayer = !hiddenByPlayer;
    updateMap();
  }

  /** The battle as the card in that territory counts it, so the full calculator can match it. */
  Optional<PendingBattleSetup> battleIn(final Territory territory) {
    final GamePlayer player;
    synchronized (this) {
      player = attacker;
    }
    if (player == null) {
      return Optional.empty();
    }
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      return battleFinder.apply(data, player).stream()
          .filter(battle -> battle.territory().equals(territory))
          .findFirst();
    }
  }

  private synchronized void updateMap() {
    // the cards stay set while hidden, so the map keeps where they were dragged
    display.setBattleOddsCards(shownCards);
    display.setBattleOddsCardsVisible(!hidden && !hiddenByPlayer);
  }

  void shutDown() {
    stop();
    executor.shutdownNow();
  }

  private GameStep currentStep() {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      return data.getSequence().getStep();
    }
  }

  private synchronized void scheduleRefresh() {
    if (attacker == null) {
      return;
    }
    final int refreshGeneration = ++generation;
    if (simulating) {
      // results for the old unit lineup are useless now
      calculator.cancel();
    }
    if (pendingRefresh != null) {
      pendingRefresh.cancel(false);
    }
    pendingRefresh =
        executor.schedule(() -> refresh(refreshGeneration), DEBOUNCE_MILLIS, TimeUnit.MILLISECONDS);
  }

  private void refresh(final int refreshGeneration) {
    try {
      refreshOrThrow(refreshGeneration);
    } catch (final RuntimeException e) {
      // the cards are a hint, so a failure here should not pop up an error dialog on every move
      log.info("Popup battle calculator failed", e);
    }
  }

  private void refreshOrThrow(final int refreshGeneration) {
    final GamePlayer player;
    final IBattleCalculator calc;
    synchronized (this) {
      if (refreshGeneration != generation) {
        return;
      }
      player = attacker;
      calc = calculator;
    }
    final int runCount = ClientSetting.popupBattleCalcSimulationCount.getValueOrThrow();
    if (runCount <= 0) {
      entries = Map.of();
      publish(refreshGeneration);
      return;
    }
    final List<PendingBattleSetup> battles;
    final CopiedUnits units;
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      battles = battleFinder.apply(data, player);
      units = copiedUnits();
    }
    // The standard calculator fights with its own copy of each unit, so a copy made before units
    // landed or boarded would leave out the marines' landing bonus or the troops a sunk
    // transport takes down.
    if (calc != copiedFor || !units.equals(inCopy)) {
      calc.setGameData(data);
      copiedFor = calc;
      inCopy = units;
    }
    final Map<Territory, Entry> next = new LinkedHashMap<>();
    for (final PendingBattleSetup battle : battles) {
      final Entry previous = entries.get(battle.territory());
      if (previous != null
          && !previous.card().calculating()
          && previous.setup().isSameBattleAs(battle)) {
        next.put(battle.territory(), previous);
      } else {
        final BattleOddsCard card =
            previous == null
                ? BattleOddsCard.calculating(battle.territory())
                : previous.card().asRecalculating();
        next.put(battle.territory(), new Entry(battle, card));
      }
    }
    entries = next;
    publish(refreshGeneration);

    for (final Entry entry : List.copyOf(next.values())) {
      if (!entry.card().calculating()) {
        continue;
      }
      Optional<BattleOddsCard> card = simulate(calc, entry.setup(), runCount, refreshGeneration);
      if (card.isEmpty() && isCurrent(refreshGeneration)) {
        // a cancel that reached the calculator just as its last run ended stops this run instead
        card = simulate(calc, entry.setup(), runCount, refreshGeneration);
      }
      if (!isCurrent(refreshGeneration)) {
        return;
      }
      card.ifPresent(
          c -> {
            next.put(entry.setup().territory(), new Entry(entry.setup(), c));
            publish(refreshGeneration);
          });
    }
  }

  private CopiedUnits copiedUnits() {
    final Set<Unit> landed = new HashSet<>();
    final Map<Unit, Unit> aboard = new HashMap<>();
    for (final Unit unit : data.getUnits()) {
      if (unit.getWasAmphibious()) {
        landed.add(unit);
      }
      final Unit transport = unit.getTransportedBy();
      if (transport != null) {
        aboard.put(unit, transport);
      }
    }
    return new CopiedUnits(landed, aboard);
  }

  private record CopiedUnits(Set<Unit> landed, Map<Unit, Unit> aboard) {}

  private synchronized boolean isCurrent(final int refreshGeneration) {
    return refreshGeneration == generation;
  }

  private Optional<BattleOddsCard> simulate(
      final IBattleCalculator calc,
      final PendingBattleSetup battle,
      final int runCount,
      final int refreshGeneration) {
    synchronized (this) {
      if (refreshGeneration != generation) {
        return Optional.empty();
      }
      simulating = true;
    }
    try {
      return simulateOrEmpty(calc, battle, runCount);
    } finally {
      synchronized (this) {
        simulating = false;
      }
    }
  }

  private Optional<BattleOddsCard> simulateOrEmpty(
      final IBattleCalculator calc, final PendingBattleSetup battle, final int runCount) {
    calc.setRetreatAfterRound(-1);
    calc.setRetreatAfterXUnitsLeft(-1);
    calc.setKeepOneAttackingLandUnit(false);
    // each unit keeps its own landed-from-sea flag, so marines that walked in get no bonus
    calc.setAmphibious(false);
    calc.setAttackerOrderOfLosses(null);
    calc.setDefenderOrderOfLosses(null);
    final AggregateResults results =
        calc.calculate(
            battle.attacker(),
            battle.defender(),
            battle.territory(),
            battle.attackingUnits(),
            battle.defendingUnits(),
            battle.bombardingUnits(),
            battle.territoryEffects(),
            false,
            runCount);
    if (results.getRollCount() == 0) {
      return Optional.empty();
    }
    final double captureChance =
        battle.territory().isWater()
            ? Double.NaN
            : (double) results.getAttackerCaptureCount() / results.getRollCount();
    final double tuvSwing;
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      tuvSwing =
          results.getAverageTuvSwing(
              battle.attacker(),
              battle.attackingUnits(),
              battle.defender(),
              battle.defendingUnits(),
              data);
    }
    return Optional.of(
        new BattleOddsCard(
            battle.territory(),
            results.getAttackerWinPercent(),
            captureChance,
            new Side(battle.attackingUnits().size(), results.getAverageAttackingUnitsLeft()),
            new Side(battle.defendingUnits().size(), results.getAverageDefendingUnitsLeft()),
            tuvSwing,
            false));
  }

  private synchronized void publish(final int refreshGeneration) {
    if (refreshGeneration == generation) {
      showCards(entries.values().stream().map(Entry::card).toList());
    }
  }

  private synchronized void showCards(final List<BattleOddsCard> cards) {
    shownCards = cards;
    updateMap();
  }
}
