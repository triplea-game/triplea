package games.strategy.triplea.odds.calculator;

import static games.strategy.triplea.Constants.EDIT_MODE;

import com.google.common.base.Preconditions;
import games.strategy.engine.data.ChangeAttachmentChange;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.TerritoryEffect;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.engine.random.IRandomSource;
import games.strategy.engine.random.PlainRandomSource;
import games.strategy.triplea.delegate.battle.BattleResults;
import games.strategy.triplea.delegate.battle.BattleTracker;
import games.strategy.triplea.delegate.battle.MustFightBattle;
import games.strategy.triplea.delegate.battle.casualty.CasualtySelector;
import games.strategy.triplea.util.TuvCostsCalculator;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import lombok.Setter;

class BattleCalculator {
  @Nonnull private final GameData gameData;
  // Use a single TuvCostsCalculator so its computations are cached.
  private final TuvCostsCalculator tuvCalculator = new TuvCostsCalculator();
  @Setter private boolean keepOneAttackingLandUnit = false;
  @Setter private boolean amphibious = false;
  @Setter private int retreatAfterRound = -1;
  @Setter private int retreatAfterXUnitsLeft = -1;
  @Setter private String attackerOrderOfLosses = null;
  @Setter private String defenderOrderOfLosses = null;
  // Injectable so tests can supply a seeded or scripted source for reproducible simulations.
  @Setter private IRandomSource randomSource = new PlainRandomSource();
  private volatile boolean cancelled = false;
  private final AtomicBoolean isRunning = new AtomicBoolean(false);

  BattleCalculator(GameData data) {
    gameData =
        GameDataUtils.cloneGameData(data, GameDataManager.Options.forBattleCalculator())
            .orElseThrow();
  }

  BattleCalculator(byte[] data) {
    gameData = GameDataUtils.createGameDataFromBytes(data).orElseThrow();
    gameData.getProperties().set(EDIT_MODE, false);
  }

  public AggregateResults calculate(
      final GamePlayer attacker,
      final GamePlayer defender,
      final Territory location,
      final Collection<Unit> attacking,
      final Collection<Unit> defending,
      final Collection<Unit> bombarding,
      final Collection<TerritoryEffect> territoryEffects,
      final boolean retreatWhenOnlyAirLeft,
      final int runCount) {
    Preconditions.checkState(
        !isRunning.getAndSet(true), "Can't calculate while operation is still running!");
    try {
      final GamePlayer attacker2 =
          attacker == null
              ? gameData.getPlayerList().getNullPlayer()
              : gameData.getPlayerList().getPlayerId(attacker.getName());
      final GamePlayer defender2 =
          defender == null
              ? gameData.getPlayerList().getNullPlayer()
              : gameData.getPlayerList().getPlayerId(defender.getName());
      final Territory location2 = gameData.getMap().getTerritoryOrNull(location.getName());
      final Collection<Unit> attackingUnits =
          emptyTransportsFirst(translateCollectionIntoOtherGameData(attacking, gameData));
      final Collection<Unit> defendingUnits =
          emptyTransportsFirst(translateCollectionIntoOtherGameData(defending, gameData));
      final Collection<Unit> bombardingUnits =
          translateCollectionIntoOtherGameData(bombarding, gameData);
      final Collection<TerritoryEffect> territoryEffects2 =
          translateCollectionIntoOtherGameData(territoryEffects, gameData);
      gameData.performChange(ChangeFactory.removeUnits(location2, location2.getUnits()));
      gameData.performChange(
          ChangeFactory.addUnits(location2, mergeUnitCollections(attackingUnits, defendingUnits)));
      final long start = System.currentTimeMillis();
      final ListBackedAggregateResults aggregateResults = new ListBackedAggregateResults(runCount);
      final BattleTracker battleTracker = new BattleTracker();
      final List<Unit> attackerOrderOfLosses =
          OrderOfLoss.getUnitListByOrderOfLoss(
              this.attackerOrderOfLosses, attackingUnits, gameData);
      final List<Unit> defenderOrderOfLosses =
          OrderOfLoss.getUnitListByOrderOfLoss(
              this.defenderOrderOfLosses, defendingUnits, gameData);
      // asked once here, not in each simulated battle: a map can have thousands of triggers
      final boolean hasBattleTriggers =
          MustFightBattle.hasBattleTriggers(gameData.getProperties(), attacker2, defender2);
      for (int i = 0; i < runCount && !cancelled; i++) {
        final CompositeChange allChanges = new CompositeChange();
        final DummyDelegateBridge bridge =
            new DummyDelegateBridge(
                attacker2,
                gameData,
                allChanges,
                attackerOrderOfLosses,
                defenderOrderOfLosses,
                keepOneAttackingLandUnit,
                retreatAfterRound,
                retreatAfterXUnitsLeft,
                retreatWhenOnlyAirLeft,
                tuvCalculator,
                randomSource);
        final MustFightBattle battle =
            new MustFightBattle(location2, attacker2, gameData, battleTracker);
        battle.setHeadless(true);
        if (!hasBattleTriggers) {
          battle.skipBattleTriggerSearch();
        }
        if (amphibious) {
          attackingUnits.forEach(unit -> unit.setWasAmphibious(true));
        }
        battle.setUnits(
            defendingUnits, attackingUnits, bombardingUnits, defender2, territoryEffects2);
        bridge.setBattle(battle);
        battle.fight(bridge);
        aggregateResults.addResult(new BattleResults(battle, gameData));
        // restore the game to its original state
        gameData.performChange(allChanges.invert());
        if (allChanges.getChanges().stream().anyMatch(ChangeAttachmentChange.class::isInstance)) {
          // A battle trigger changed attachments. The key of the cached casualty order holds the
          // unit strengths, but not all else the order is built on (support, for one). The cache
          // is shared: for those, another thread may still have read such an order before this.
          CasualtySelector.clearOolCache();
        }
        battleTracker.clear();
        battleTracker.clearBattleRecords();
      }
      aggregateResults.setTime(System.currentTimeMillis() - start);
      cancelled = false;
      return aggregateResults;
    } finally {
      isRunning.set(false);
    }
  }

  /** An order of losses, given or cached, goes by unit type and takes the first of that type. */
  private static List<Unit> emptyTransportsFirst(final Collection<Unit> units) {
    final Map<Unit, Long> cargoCounts =
        units.stream()
            .map(Unit::getTransportedBy)
            .filter(Objects::nonNull)
            .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    final List<Unit> sorted = new ArrayList<>(units);
    sorted.sort(Comparator.comparingLong(unit -> cargoCounts.getOrDefault(unit, 0L)));
    return sorted;
  }

  private <T> Collection<T> translateCollectionIntoOtherGameData(
      Collection<T> collection, GameData otherData) {
    // translateIntoOtherGameData() uses serialization, so if the collection is not serializable,
    // copy it into one that is. In particular, HashMap.keySet() and similar are not serializable.
    if (!(collection instanceof Serializable)) {
      collection = new ArrayList<>(collection);
    }
    return GameDataUtils.translateIntoOtherGameData(collection, otherData);
  }

  private Collection<Unit> mergeUnitCollections(Collection<Unit> c1, Collection<Unit> c2) {
    var combined = new HashSet<>(c1);
    combined.addAll(c2);
    Preconditions.checkState(
        combined.size() == c1.size() + c2.size(),
        "Attackers and defenders collections must be distinct with no duplicates. "
            + "This helps catch logic errors in AI code that would otherwise be hard to debug.");
    return combined;
  }

  public void cancel() {
    cancelled = true;
  }
}
