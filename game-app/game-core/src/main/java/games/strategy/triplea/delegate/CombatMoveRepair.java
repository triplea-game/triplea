package games.strategy.triplea.delegate;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.Properties;
import games.strategy.triplea.formatter.MyFormatter;
import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import lombok.Getter;
import org.triplea.java.collections.IntegerMap;

/**
 * A repair bought during combat move in the merged turn. It is paid and done at once, so that a
 * repaired air or naval base gives its movement bonus during the same move, also to units that have
 * already moved. It can be undone until a unit has used that bonus.
 */
public class CombatMoveRepair implements Serializable {
  @Serial private static final long serialVersionUID = 4437210986230927634L;

  private final CompositeChange change;
  @Getter private final IntegerMap<Unit> repaired;
  @Getter private final IntegerMap<Resource> cost;
  private final Map<Unit, Integer> bonusGiven;
  // a unit already out of movement is stored as having moved more than it could
  private final Map<Unit, BigDecimal> movedBeforeRepair;

  private CombatMoveRepair(
      final CompositeChange change,
      final IntegerMap<Unit> repaired,
      final IntegerMap<Resource> cost,
      final Map<Unit, Integer> bonusGiven) {
    this.change = change;
    this.repaired = repaired;
    this.cost = cost;
    this.bonusGiven = bonusGiven;
    movedBeforeRepair = new HashMap<>();
    bonusGiven.keySet().forEach(unit -> movedBeforeRepair.put(unit, unit.getAlreadyMoved()));
  }

  /**
   * Pays for and makes {@code repairRules}, and gives the bonus of repaired bases to units that
   * started the turn next to them. Returns the repair made, or why it was refused.
   */
  static Result repair(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final Map<Unit, IntegerMap<RepairRule>> repairRules,
      final List<UndoableMove> movesMade) {
    final GameData data = bridge.getData();
    final Optional<String> refused = whyRefused(data, player, repairRules);
    if (refused.isPresent()) {
      return Result.refused(refused.get());
    }
    final IntegerMap<Resource> cost = PurchaseDelegate.getRepairCosts(repairRules, player, data);
    final IntegerMap<Unit> newDamage =
        PurchaseDelegate.getDamageAfterRepairs(PurchaseDelegate.getUnitRepairs(repairRules));
    if (newDamage.isEmpty()) {
      return Result.refused(I18n.text("rules.CombatMoveRepair.nothingToRepair"));
    }
    final IntegerMap<Unit> repaired = new IntegerMap<>();
    newDamage
        .keySet()
        .forEach(unit -> repaired.put(unit, unit.getUnitDamage() - newDamage.getInt(unit)));
    final Collection<Territory> territories =
        data.getMap().getTerritories().stream()
            .filter(territory -> !Collections.disjoint(territory.getUnits(), newDamage.keySet()))
            .collect(Collectors.toList());
    final CompositeChange repairChange = new CompositeChange();
    repairChange.add(PurchaseDelegate.damageChange(data, newDamage));
    for (final Map.Entry<Resource, Integer> entry : cost.entrySet()) {
      repairChange.add(
          ChangeFactory.changeResourcesChange(player, entry.getKey(), -entry.getValue()));
    }
    bridge
        .getHistoryWriter()
        .startEvent(
            player.getName()
                + " repair damage of "
                + MyFormatter.integerUnitMapToString(repaired, ", ", "x ", true)
                + " during combat move",
            new HashSet<>(newDamage.keySet()));
    bridge.addChange(repairChange);
    final Map<Unit, Integer> bonusGiven = new HashMap<>();
    final Change bonusChange =
        giveBonusMovement(bridge, player, territories, movesMade, bonusGiven);
    return Result.made(
        new CombatMoveRepair(
            new CompositeChange(repairChange, bonusChange), repaired, cost, bonusGiven));
  }

  private static Optional<String> whyRefused(
      final GameData data,
      final GamePlayer player,
      final Map<Unit, IntegerMap<RepairRule>> repairRules) {
    if (CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(data, player)
        .filter(delegate -> delegate.isPurchaseLeftForCombatMove(player))
        .isEmpty()) {
      return Optional.of(I18n.text("rules.CombatMoveRepair.notInMergedTurn"));
    }
    if (!Properties.getDamageFromBombingDoneToUnitsInsteadOfTerritories(data.getProperties())
        || player.getRepairFrontier() == null) {
      return Optional.of(I18n.text("rules.CombatMoveRepair.noRepairsInGame"));
    }
    if (repairRules.values().stream().anyMatch(rules -> !rules.isPositive())) {
      return Optional.of(I18n.text("rules.PurchaseDelegate.negativeQuantity"));
    }
    final Set<GamePlayer> repairPlayers =
        CombatMovePurchase.getRepairPlayersForCurrentCombatMove(data, player);
    final List<RepairRule> allowedRules = player.getRepairFrontier().getRules();
    for (final Map.Entry<Unit, IntegerMap<RepairRule>> entry : repairRules.entrySet()) {
      if (!repairPlayers.contains(entry.getKey().getOwner())
          || !allowedRules.containsAll(entry.getValue().keySet())) {
        return Optional.of(
            I18n.text("rules.CombatMoveRepair.mayNotRepair", entry.getKey().getType().getName()));
      }
    }
    if (!player.getResources().has(PurchaseDelegate.getRepairCosts(repairRules, player, data))) {
      return Optional.of(I18n.text("rules.PurchaseDelegate.notEnoughResources"));
    }
    return Optional.empty();
  }

  /**
   * Raises the bonus of units that started the turn where a repaired unit now gives more, the way
   * the bonus is worked out when combat move starts. Puts how much each unit got in {@code given}.
   */
  private static Change giveBonusMovement(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final Collection<Territory> repairedTerritories,
      final List<UndoableMove> movesMade,
      final Map<Unit, Integer> given) {
    final GameData data = bridge.getData();
    final CompositeChange change = new CompositeChange();
    if (!Properties.getUnitsMayGiveBonusMovement(data.getProperties())
        || !GameStepPropertiesHelper.isGiveBonusMovement(data)) {
      return change;
    }
    final Set<Territory> near = new HashSet<>(repairedTerritories);
    repairedTerritories.forEach(territory -> near.addAll(data.getMap().getNeighbors(territory)));
    for (final Territory territory : data.getMap().getTerritories()) {
      for (final Unit unit : territory.getUnits()) {
        if (!unit.isOwnedBy(player)) {
          continue;
        }
        final Territory start = startOfTurn(unit, territory, movesMade);
        if (!near.contains(start)) {
          continue;
        }
        final int bonus = MoveDelegate.bonusMovementAt(player, data, start, unit).orElse(0);
        if (bonus > unit.getBonusMovement()) {
          given.put(unit, bonus - unit.getBonusMovement());
          change.add(
              ChangeFactory.unitPropertyChange(unit, bonus, Unit.PropertyName.BONUS_MOVEMENT));
        }
      }
    }
    if (!change.isEmpty()) {
      bridge.getHistoryWriter().addChildToEvent("Giving bonus movement to units near repairs");
      bridge.addChange(change);
    }
    return change;
  }

  private static Territory startOfTurn(
      final Unit unit, final Territory now, final List<UndoableMove> movesMade) {
    return movesMade.stream()
        .filter(move -> move.getUnits().contains(unit))
        .findFirst()
        .map(UndoableMove::getRoute)
        .map(Route::getStart)
        .orElse(now);
  }

  /** Returns why this repair can't be undone, or nothing if it can. */
  Optional<String> whyNotUndoable() {
    return bonusGiven.entrySet().stream()
        .filter(entry -> usesBonus(entry.getKey(), entry.getValue(), movedBeforeRepair))
        .findAny()
        .map(
            entry ->
                I18n.text("rules.CombatMoveRepair.bonusUsed", entry.getKey().getType().getName()));
  }

  private static boolean usesBonus(
      final Unit unit, final int bonus, final Map<Unit, BigDecimal> movedBeforeRepair) {
    final BigDecimal withoutBonus =
        BigDecimal.valueOf(unit.getMaxMovementAllowed() - bonus)
            .max(movedBeforeRepair.getOrDefault(unit, BigDecimal.ZERO));
    return unit.getAlreadyMoved().compareTo(withoutBonus) > 0;
  }

  void undo(final IDelegateBridge bridge, final GamePlayer player) {
    bridge
        .getHistoryWriter()
        .startEvent(
            player.getName()
                + " undo repair of "
                + MyFormatter.integerUnitMapToString(repaired, ", ", "x ", true),
            new HashSet<>(repaired.keySet()));
    bridge.addChange(change.invert());
  }

  /** Either a repair that was made or why it was refused. */
  record Result(@Nullable CombatMoveRepair repair, @Nullable String error) {
    static Result made(final CombatMoveRepair repair) {
      return new Result(repair, null);
    }

    static Result refused(final String error) {
      return new Result(null, error);
    }
  }
}
