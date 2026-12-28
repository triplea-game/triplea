package games.strategy.triplea.ui;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.triplea.delegate.CombatMovePurchase;
import games.strategy.triplea.delegate.PurchaseDelegate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import org.triplea.java.collections.IntegerMap;

/**
 * Units and repairs a player plans to buy during combat move, bought when combat move is done.
 *
 * <p>The plan is also stored as pending production on the purchase delegate that follows combat
 * move, so that it is kept in a save game. That copy is only trusted when this client has no plan
 * of its own, which is the case right after loading a game.
 */
public class CombatMovePurchasePlan {
  @Nullable private GamePlayer player;
  private int round;
  @Nullable private IntegerMap<ProductionRule> purchase;
  @Nullable private Map<Unit, IntegerMap<RepairRule>> repair;
  @Nullable private GamePlayer windowPlayer;
  private int windowRound;
  private boolean closedOnRepairTab;

  public synchronized IntegerMap<ProductionRule> getForCombatMove(
      final GameData data, final GamePlayer gamePlayer) {
    if (purchase != null) {
      return Optional.ofNullable(getOwnPlan(data, gamePlayer))
          .map(IntegerMap::new)
          .orElseGet(IntegerMap::new);
    }
    return CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(data, gamePlayer)
        .map(PurchaseDelegate::getPendingProductionRules)
        .map(IntegerMap::new)
        .orElseGet(IntegerMap::new);
  }

  /**
   * Opens the purchase window, with a Repair tab if anything can be repaired, filled in with the
   * plan, and stores what the player picks. Call on the event dispatch thread.
   */
  public IntegerMap<ProductionRule> editDuringCombatMove(
      final JFrame parent,
      final GameData data,
      final GamePlayer gamePlayer,
      final UiContext uiContext) {
    final boolean canRepair = CombatMovePurchase.hasUnitsToRepair(data, gamePlayer);
    final IntegerMap<Resource> resources = gamePlayer.getResources().getResourcesCopy();
    final Map<Unit, IntegerMap<RepairRule>> plannedRepairs =
        canRepair ? getRepairForCombatMove(data, gamePlayer) : Map.of();
    // the player may no longer afford the planned repairs, for example after an edit
    final Map<Unit, IntegerMap<RepairRule>> repairs =
        resources.greaterThanOrEqualTo(
                PurchaseDelegate.getRepairCosts(plannedRepairs, gamePlayer, data))
            ? plannedRepairs
            : Map.of();
    final IntegerMap<Resource> leftForUnits = new IntegerMap<>(resources);
    leftForUnits.subtract(PurchaseDelegate.getRepairCosts(repairs, gamePlayer, data));
    final IntegerMap<ProductionRule> planned = getForCombatMove(data, gamePlayer);
    final IntegerMap<ProductionRule> affordable =
        CombatMovePurchase.fitToResources(planned, leftForUnits);
    if (!affordable.equals(planned)) {
      JOptionPane.showMessageDialog(
          parent,
          "The units you planned to buy cost more than you have left after repairs, "
              + "so some were taken off.",
          "Not enough to buy all planned units",
          JOptionPane.INFORMATION_MESSAGE);
    }
    final TabbedProductionPanel.PurchaseAndRepairs picked =
        TabbedProductionPanel.getProductionAndRepairs(
            gamePlayer,
            parent,
            data,
            affordable,
            canRepair
                ? CombatMovePurchase.getRepairPlayersForCurrentCombatMove(data, gamePlayer)
                : Set.of(),
            repairs,
            canRepair && startOnRepairTab(data, gamePlayer),
            uiContext);
    final IntegerMap<Resource> leftAfterRepairs = new IntegerMap<>(resources);
    leftAfterRepairs.subtract(PurchaseDelegate.getRepairCosts(picked.repairs(), gamePlayer, data));
    final IntegerMap<ProductionRule> edited =
        CombatMovePurchase.fitToResources(picked.purchase(), leftAfterRepairs);
    setForCombatMove(data, gamePlayer, edited);
    setRepairForCombatMove(data, gamePlayer, picked.repairs());
    rememberTab(picked.closedOnRepairTab());
    final boolean keep =
        PurchasePanel.tooManyToPlaceWarning(data, gamePlayer, edited)
            .map(
                question ->
                    JOptionPane.showConfirmDialog(
                            parent, question, "Buy Units", JOptionPane.YES_NO_OPTION)
                        == JOptionPane.YES_OPTION)
            .orElse(true);
    if (!keep) {
      return editDuringCombatMove(parent, data, gamePlayer, uiContext);
    }
    return edited;
  }

  /**
   * The Repair tab is shown first the first time the window opens in a turn, so damage is noticed,
   * and afterwards only if the player left the window on it.
   */
  synchronized boolean startOnRepairTab(final GameData data, final GamePlayer gamePlayer) {
    return !(gamePlayer.equals(windowPlayer) && windowRound == data.getSequence().getRound())
        || closedOnRepairTab;
  }

  synchronized void rememberTab(final boolean onRepairTab) {
    windowPlayer = player;
    windowRound = round;
    closedOnRepairTab = onRepairTab;
  }

  /** Keeps units picked in the skipped normal purchase step, unless this turn has a plan. */
  public synchronized void carryOverFromNormalPurchaseStep(
      final GameData data, final GamePlayer gamePlayer) {
    final Optional<IntegerMap<ProductionRule>> picked =
        pendingOfCurrentStep(data).filter(p -> p.totalValues() > 0);
    if (picked.isEmpty() || (isOwnPlan(data, gamePlayer) && purchase != null)) {
      return;
    }
    if (!isOwnPlan(data, gamePlayer)) {
      repair = null;
    }
    player = gamePlayer;
    round = data.getSequence().getRound();
    purchase = new IntegerMap<>(picked.get());
  }

  /** Copies the plan to the next purchase step so saves keep it. Call when combat move starts. */
  public synchronized void keepInSaveGame(final GameData data, final GamePlayer gamePlayer) {
    if (!isOwnPlan(data, gamePlayer)) {
      return;
    }
    CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(data, gamePlayer)
        .ifPresent(
            delegate -> {
              if (purchase != null) {
                delegate.setPendingProductionRules(new IntegerMap<>(purchase));
              }
              if (repair != null) {
                delegate.setPendingRepairs(copy(repair));
              }
            });
  }

  public synchronized Map<Unit, IntegerMap<RepairRule>> getRepairForCombatMove(
      final GameData data, final GamePlayer gamePlayer) {
    if (repair != null) {
      return isOwnPlan(data, gamePlayer) ? copy(repair) : new HashMap<>();
    }
    return CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(data, gamePlayer)
        .map(PurchaseDelegate::getPendingRepairs)
        .map(CombatMovePurchasePlan::copy)
        .orElseGet(HashMap::new);
  }

  public synchronized void setRepairForCombatMove(
      final GameData data,
      final GamePlayer gamePlayer,
      final Map<Unit, IntegerMap<RepairRule>> newRepair) {
    if (!isOwnPlan(data, gamePlayer)) {
      purchase = null;
    }
    player = gamePlayer;
    round = data.getSequence().getRound();
    repair = copy(newRepair);
    CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(data, gamePlayer)
        .ifPresent(delegate -> delegate.setPendingRepairs(copy(newRepair)));
  }

  public synchronized void setForCombatMove(
      final GameData data,
      final GamePlayer gamePlayer,
      final IntegerMap<ProductionRule> newPurchase) {
    if (!isOwnPlan(data, gamePlayer)) {
      repair = null;
    }
    player = gamePlayer;
    round = data.getSequence().getRound();
    purchase = new IntegerMap<>(newPurchase);
    CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(data, gamePlayer)
        .ifPresent(delegate -> delegate.setPendingProductionRules(new IntegerMap<>(newPurchase)));
  }

  /** Returns and forgets the planned repairs; an empty map means the player chose none. */
  public synchronized Optional<Map<Unit, IntegerMap<RepairRule>>> takeRepairForPurchaseStep(
      final GameData data, final GamePlayer gamePlayer) {
    if (!CombatMovePurchase.isInCombatMovePurchaseStep(data)) {
      return Optional.empty();
    }
    final Optional<Map<Unit, IntegerMap<RepairRule>>> planned =
        repair == null
            ? pendingRepairsOfCurrentStep(data)
            : Optional.of(repair).filter(r -> isOwnPlan(data, gamePlayer));
    repair = null;
    clearPendingRepairsOfCurrentStep(data);
    return planned.map(CombatMovePurchasePlan::copy);
  }

  public synchronized Optional<IntegerMap<ProductionRule>> takeForPurchaseStep(
      final GameData data, final GamePlayer gamePlayer) {
    if (!CombatMovePurchase.isInCombatMovePurchaseStep(data)) {
      return Optional.empty();
    }
    final IntegerMap<ProductionRule> plan =
        purchase != null ? getOwnPlan(data, gamePlayer) : pendingOfCurrentStep(data).orElse(null);
    clear();
    setPendingOfCurrentStep(data, null);
    return Optional.ofNullable(plan).filter(p -> p.totalValues() > 0).map(IntegerMap::new);
  }

  /** Includes a plan kept in a save game. Call during the purchase step after combat move. */
  public synchronized boolean hasPlanForPurchaseStep(
      final GameData data, final GamePlayer gamePlayer) {
    if (!CombatMovePurchase.isInCombatMovePurchaseStep(data)) {
      return false;
    }
    if (isOwnPlan(data, gamePlayer)
        && (repair != null && !repair.isEmpty()
            || purchase != null && purchase.totalValues() > 0)) {
      return true;
    }
    return pendingOfCurrentStep(data).filter(p -> p.totalValues() > 0).isPresent()
        || pendingRepairsOfCurrentStep(data).filter(r -> !r.isEmpty()).isPresent();
  }

  public synchronized void clear() {
    player = null;
    purchase = null;
    repair = null;
  }

  private boolean isOwnPlan(final GameData data, final GamePlayer gamePlayer) {
    return gamePlayer.equals(player) && round == data.getSequence().getRound();
  }

  private static Map<Unit, IntegerMap<RepairRule>> copy(
      final Map<Unit, IntegerMap<RepairRule>> repairs) {
    final Map<Unit, IntegerMap<RepairRule>> copy = new HashMap<>();
    repairs.forEach((unit, rules) -> copy.put(unit, new IntegerMap<>(rules)));
    return copy;
  }

  @Nullable
  private IntegerMap<ProductionRule> getOwnPlan(final GameData data, final GamePlayer gamePlayer) {
    return isOwnPlan(data, gamePlayer) ? purchase : null;
  }

  public static void setPendingOfCurrentStep(
      final GameData data, @Nullable final IntegerMap<ProductionRule> plan) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      if (data.getSequence().getStep().getDelegate() instanceof PurchaseDelegate delegate) {
        delegate.setPendingProductionRules(plan);
      }
    }
  }

  /**
   * Returns what the units planned during combat move cost, so repairs in the step after it leave
   * enough for them. In any other step the units are picked after repairs, so this is zero.
   */
  public static IntegerMap<Resource> costOfUnitsPlannedBeforeRepairs(final GameData data) {
    if (!CombatMovePurchase.isInCombatMovePurchaseStep(data)) {
      return new IntegerMap<>();
    }
    return pendingOfCurrentStep(data).map(CombatMovePurchase::costOf).orElseGet(IntegerMap::new);
  }

  /** Takes off units picked earlier in this step that the player can no longer pay for. */
  public static void fitPendingOfCurrentStepToResources(
      final GameData data, final GamePlayer gamePlayer) {
    pendingOfCurrentStep(data)
        .ifPresent(
            pending ->
                setPendingOfCurrentStep(
                    data,
                    CombatMovePurchase.fitToResources(
                        pending, gamePlayer.getResources().getResourcesCopy())));
  }

  private static Optional<Map<Unit, IntegerMap<RepairRule>>> pendingRepairsOfCurrentStep(
      final GameData data) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      return data.getSequence().getStep().getDelegate() instanceof PurchaseDelegate delegate
          ? Optional.ofNullable(delegate.getPendingRepairs())
          : Optional.empty();
    }
  }

  private static void clearPendingRepairsOfCurrentStep(final GameData data) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      if (data.getSequence().getStep().getDelegate() instanceof PurchaseDelegate delegate) {
        delegate.setPendingRepairs(null);
      }
    }
  }

  static Optional<IntegerMap<ProductionRule>> pendingOfCurrentStep(final GameData data) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      final IDelegate delegate = data.getSequence().getStep().getDelegate();
      return delegate instanceof PurchaseDelegate purchaseDelegate
          ? Optional.ofNullable(purchaseDelegate.getPendingProductionRules())
          : Optional.empty();
    }
  }
}
