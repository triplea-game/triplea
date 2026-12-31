package games.strategy.triplea.ui;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.events.TerritoryListener;
import games.strategy.triplea.delegate.battle.BattleState;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.odds.calculator.AggregateResults;
import games.strategy.triplea.odds.calculator.BattleCalculatorFactory;
import games.strategy.triplea.odds.calculator.BattleOddsOptions;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.LossOrder;
import games.strategy.triplea.odds.calculator.ConcurrentBattleCalculator;
import games.strategy.triplea.odds.calculator.IBattleCalculator;
import games.strategy.triplea.odds.calculator.PendingBattleSetup;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.settings.GameSetting;
import games.strategy.triplea.ui.panels.map.BattleCard;
import games.strategy.triplea.ui.panels.map.BattleOddsCard;
import games.strategy.triplea.ui.panels.map.BattleOddsCard.Side;
import games.strategy.triplea.util.TuvCostsCalculator;
import games.strategy.triplea.util.TuvUtils;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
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
  // cards the player hasn't changed follow the saved defaults
  private final Consumer<GameSetting<Boolean>> booleanDefaultChanged = s -> scheduleRefresh();
  private final Consumer<GameSetting<String>> textDefaultChanged = s -> scheduleRefresh();

  // guarded by this
  private @Nullable GamePlayer attacker;
  private @Nullable GameStep step;
  private @Nullable GameStep lastStep;
  private @Nullable IBattleCalculator calculator;
  private @Nullable ScheduledFuture<?> pendingRefresh;
  // BattleCalculator keeps a cancel until the end of its next run, so only cancel a running one
  private @Nullable IBattleCalculator simulatingWith;
  private int generation;
  private boolean hidden;
  private boolean hiddenByPlayer;
  private List<BattleOddsCard> shownCards = List.of();
  // set on the event thread, read by the simulations
  private final Map<Territory, BattleOddsOptions> options = new ConcurrentHashMap<>();

  // only touched on the executor thread
  private Map<Territory, Entry> entries = Map.of();
  private final Map<IBattleCalculator, Set<Unit>> landedInCopy = new IdentityHashMap<>();
  // the beta calculator ignores "keep one land unit", so cards with it use the standard one
  private @Nullable IBattleCalculator standardCalculator;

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
    ClientSetting.popupKeepOneAttackingLandUnit.addListener(booleanDefaultChanged);
    ClientSetting.popupAttackerLossOrder.addListener(textDefaultChanged);
    scheduleRefresh();
  }

  void stopIfStepChanged() {
    final GameStep currentStep = currentStep();
    synchronized (this) {
      final boolean battlesStart =
          currentStep != lastStep && GameStep.isBattleStepName(currentStep.getName());
      lastStep = currentStep;
      // the battles to fight show up, but the finished ones stay hidden, such as to place units
      if (battlesStart) {
        hiddenByPlayer = false;
      }
      if (attacker != null && currentStep != step) {
        stop();
      } else if (battlesStart) {
        updateMap();
      }
    }
  }

  synchronized void stop() {
    if (attacker == null) {
      return;
    }
    data.removeTerritoryListener(territoryListener);
    ClientSetting.popupKeepOneAttackingLandUnit.removeListener(booleanDefaultChanged);
    ClientSetting.popupAttackerLossOrder.removeListener(textDefaultChanged);
    generation++;
    if (pendingRefresh != null) {
      pendingRefresh.cancel(false);
    }
    final IBattleCalculator finishedCalculator = calculator;
    finishedCalculator.cancel();
    if (simulatingWith != null) {
      simulatingWith.cancel();
    }
    executor.execute(
        () -> {
          entries = Map.of();
          landedInCopy.clear();
          if (standardCalculator != null) {
            standardCalculator.setGameData(null);
            standardCalculator = null;
          }
          // releases the cloned game data the simulation workers hold
          finishedCalculator.setGameData(null);
        });
    attacker = null;
    step = null;
    calculator = null;
    options.clear();
    showCards(List.of());
  }

  /** Hides the cards while the map shows history, where they would describe the wrong state. */
  synchronized void setHidden(final boolean hidden) {
    if (this.hidden != hidden) {
      this.hidden = hidden;
      updateMap();
    }
  }

  /**
   * Lets the player clear the cards off the map for a look at it, and bring them back. With no
   * cards up there is nothing to hide, and a hidden state nobody can see would carry over.
   *
   * @param otherCardsShown whether the map has cards of waiting or finished battles
   */
  synchronized void toggleShownByPlayer(final boolean otherCardsShown) {
    if (!hiddenByPlayer && shownCards.isEmpty() && !otherCardsShown) {
      return;
    }
    hiddenByPlayer = !hiddenByPlayer;
    updateMap();
  }

  /** Refights the battle in that territory with these options, showing them on its card at once. */
  synchronized void setOptions(final Territory territory, final BattleOddsOptions newOptions) {
    if (attacker == null) {
      return;
    }
    options.put(territory, newOptions);
    showCards(
        shownCards.stream()
            .map(
                card ->
                    card.territory().equals(territory) ? card.asRecalculating(newOptions) : card)
            .toList());
    scheduleRefresh();
  }

  BattleOddsOptions optionsFor(final Territory territory) {
    return options.getOrDefault(territory, BattleOddsOptions.defaults());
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
    if (simulatingWith != null) {
      // results for the old unit lineup are useless now
      simulatingWith.cancel();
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
    final Set<Unit> landed;
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      battles = battleFinder.apply(data, player);
      landed = landedThisTurn();
    }
    prepare(calc, landed);
    final Map<Territory, Entry> next = new LinkedHashMap<>();
    for (final PendingBattleSetup battle : battles) {
      final Entry previous = entries.get(battle.territory());
      final BattleOddsOptions battleOptions = optionsFor(battle.territory());
      if (previous != null
          && !previous.card().calculating()
          && previous.card().options().equals(battleOptions)
          && previous.setup().isSameBattleAs(battle)) {
        next.put(battle.territory(), previous);
      } else {
        final BattleOddsCard card =
            previous == null
                ? BattleOddsCard.calculating(
                    battle.territory(), battleOptions, BattleOddsOptions.optionsFor(battle))
                : previous.card().asRecalculating(battleOptions);
        next.put(battle.territory(), new Entry(battle, card));
      }
    }
    entries = next;
    publish(refreshGeneration);

    for (final Entry entry : List.copyOf(next.values())) {
      if (!entry.card().calculating()) {
        continue;
      }
      final BattleOddsOptions battleOptions = entry.card().options();
      final IBattleCalculator battleCalc =
          calculatorFor(calc, battleOptions.forBattle(entry.setup()), landed);
      Optional<BattleOddsCard> card =
          simulate(battleCalc, entry.setup(), battleOptions, runCount, refreshGeneration);
      if (card.isEmpty() && isCurrent(refreshGeneration)) {
        // a cancel that reached the calculator just as its last run ended stops this run instead
        card = simulate(battleCalc, entry.setup(), battleOptions, runCount, refreshGeneration);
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

  // The standard calculator fights with its own copy of each unit, so a copy made before units
  // landed would leave out the marines' landing bonus.
  private void prepare(final IBattleCalculator calc, final Set<Unit> landed) {
    if (!landed.equals(landedInCopy.get(calc))) {
      calc.setGameData(data);
      landedInCopy.put(calc, landed);
    }
  }

  static IBattleCalculator newCalculatorFor(final BattleOddsOptions fought) {
    return needsStandardCalculator(fought)
        ? new ConcurrentBattleCalculator()
        : BattleCalculatorFactory.newBattleCalculator();
  }

  private static boolean needsStandardCalculator(final BattleOddsOptions fought) {
    // any other order of losses already names the land unit to keep, which the beta honours
    return fought.keepOneAttackingLandUnit() && fought.attackerLossOrder() == LossOrder.DEFAULT;
  }

  private IBattleCalculator calculatorFor(
      final IBattleCalculator calc, final BattleOddsOptions fought, final Set<Unit> landed) {
    if (!needsStandardCalculator(fought) || calc instanceof ConcurrentBattleCalculator) {
      return calc;
    }
    if (standardCalculator == null) {
      standardCalculator = new ConcurrentBattleCalculator();
    }
    prepare(standardCalculator, landed);
    return standardCalculator;
  }

  private Set<Unit> landedThisTurn() {
    return StreamSupport.stream(data.getUnits().spliterator(), false)
        .filter(Unit::getWasAmphibious)
        .collect(Collectors.toSet());
  }

  private synchronized boolean isCurrent(final int refreshGeneration) {
    return refreshGeneration == generation;
  }

  private Optional<BattleOddsCard> simulate(
      final IBattleCalculator calc,
      final PendingBattleSetup battle,
      final BattleOddsOptions battleOptions,
      final int runCount,
      final int refreshGeneration) {
    synchronized (this) {
      if (refreshGeneration != generation) {
        return Optional.empty();
      }
      simulatingWith = calc;
    }
    try {
      return simulate(calc, battle, battleOptions, runCount, data);
    } finally {
      synchronized (this) {
        simulatingWith = null;
      }
    }
  }

  /** Empty when the calculator is cancelled before its first run. */
  static Optional<BattleOddsCard> simulate(
      final IBattleCalculator calc,
      final PendingBattleSetup battle,
      final BattleOddsOptions battleOptions,
      final int runCount,
      final GameData data) {
    final BattleOddsOptions fought = battleOptions.applyTo(calc, battle, data);
    // each unit keeps its own landed-from-sea flag, so marines that walked in get no bonus
    calc.setAmphibious(false);
    final AggregateResults results =
        calc.calculate(
            battle.attacker(),
            battle.defender(),
            battle.territory(),
            battle.attackingUnits(),
            battle.defendingUnits(),
            battle.bombardingUnits(),
            battle.territoryEffects(),
            fought.retreatWhenOnlyAirLeft(),
            runCount);
    if (results.getRollCount() == 0) {
      return Optional.empty();
    }
    final double captureChance =
        battle.territory().isWater()
            ? Double.NaN
            : (double) results.getAttackerCaptureCount() / results.getRollCount();
    final double tuvSwing;
    final Side attacker;
    final Side defender;
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      tuvSwing =
          results.getAverageTuvSwing(
              battle.attacker(),
              battle.attackingUnits(),
              battle.defender(),
              battle.defendingUnits(),
              data);
      attacker =
          side(battle, BattleState.Side.OFFENSE, results.getAverageAttackingUnitsLeft(), data);
      defender =
          side(battle, BattleState.Side.DEFENSE, results.getAverageDefendingUnitsLeft(), data);
    }
    return Optional.of(
        new BattleOddsCard(
            battle.territory(),
            results.getAttackerWinPercent(),
            captureChance,
            attacker,
            defender,
            tuvSwing,
            false,
            battleOptions,
            BattleOddsOptions.optionsFor(battle)));
  }

  private static Side side(
      final PendingBattleSetup battle,
      final BattleState.Side side,
      final double surviving,
      final GameData data) {
    final boolean attacks = side == BattleState.Side.OFFENSE;
    final List<Unit> units = attacks ? battle.attackingUnits() : battle.defendingUnits();
    final List<Unit> enemies = attacks ? battle.defendingUnits() : battle.attackingUnits();
    final GamePlayer player = attacks ? battle.attacker() : battle.defender();
    final int power =
        new BattleStrengths(data, BattleType.NORMAL, battle.territory())
            .of(side, units, enemies, true).values().stream()
                .mapToInt(BattleCard.UnitStrength::power)
                .sum();
    return new Side(
        units.size(),
        surviving,
        TuvUtils.getTuv(units, new TuvCostsCalculator().getCostsForTuv(player)),
        power);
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
