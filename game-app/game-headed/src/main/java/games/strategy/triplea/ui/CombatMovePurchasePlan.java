package games.strategy.triplea.ui;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.delegate.CombatMovePlan;
import games.strategy.triplea.delegate.CombatMovePurchase;
import games.strategy.triplea.delegate.CombatMoveRepair;
import games.strategy.triplea.delegate.GameStepPropertiesHelper;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.PurchaseDelegate;
import games.strategy.triplea.delegate.PurchaseSituation;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import org.triplea.java.collections.IntegerMap;

/**
 * Units a player plans to buy during combat move, or non-combat move, bought when it is done.
 * Repairs are made at once instead (see {@link games.strategy.triplea.delegate.CombatMoveRepair}).
 *
 * <p>The plan is also stored as pending production on the purchase delegate that follows combat
 * move, so that it is kept in a save game. That copy is only trusted when this client has no plan
 * of its own, which is the case right after loading a game.
 */
public class CombatMovePurchasePlan {
  @Nullable private GamePlayer player;
  private int round;
  @Nullable private IntegerMap<ProductionRule> purchase;
  @Nullable private PurchaseSituation situationAfterMove;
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
   * plan and the repairs {@code made} so far, and stores the units the player picks. Returns the
   * repairs picked, which are made at once rather than planned. Resources {@code gained} during
   * combat move are shown but can't be spent. Call on the event dispatch thread.
   */
  public Map<Unit, IntegerMap<RepairRule>> editDuringCombatMove(
      final JFrame parent,
      final GameData data,
      final GamePlayer gamePlayer,
      final UiContext uiContext,
      final @Nullable CombatMoveRepair made,
      final IntegerMap<Resource> gained) {
    return made == null
        ? editDuringCombatMove(
            parent,
            data,
            gamePlayer,
            uiContext,
            Map.of(),
            new IntegerMap<>(),
            new IntegerMap<>(),
            gained)
        : editDuringCombatMove(
            parent,
            data,
            gamePlayer,
            uiContext,
            made.getRules(),
            made.getRepaired(),
            made.getCost(),
            gained);
  }

  private Map<Unit, IntegerMap<RepairRule>> editDuringCombatMove(
      final JFrame parent,
      final GameData data,
      final GamePlayer gamePlayer,
      final UiContext uiContext,
      final Map<Unit, IntegerMap<RepairRule>> initialRepairs,
      final IntegerMap<Unit> repaired,
      final IntegerMap<Resource> refund,
      final IntegerMap<Resource> gained) {
    final boolean canRepair =
        !CombatMovePurchase.isBuyingAfterCombatMoveAnyway(data, gamePlayer)
            && (CombatMovePurchase.hasUnitsToRepair(data, gamePlayer) || !repaired.isEmpty());
    // the repairs made so far are paid, and taken back if the player lowers them
    final IntegerMap<Resource> own = gamePlayer.getResources().getResourcesCopy();
    own.add(refund);
    final IntegerMap<Resource> resources = CombatMovePurchase.leftAfter(own, gained);
    final IntegerMap<Resource> leftForUnits = new IntegerMap<>(resources);
    leftForUnits.subtract(PurchaseDelegate.getRepairCosts(initialRepairs, gamePlayer, data));
    final IntegerMap<ProductionRule> planned = getForCombatMove(data, gamePlayer);
    final IntegerMap<ProductionRule> affordable =
        CombatMovePurchase.fitToResources(planned, leftForUnits);
    if (!affordable.equals(planned)) {
      JOptionPane.showMessageDialog(
          parent,
          I18n.text("actions.CombatMovePurchasePlan.unitsTakenOff"),
          I18n.text("actions.CombatMovePurchasePlan.unitsTakenOffTitle"),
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
            initialRepairs,
            repaired,
            refund,
            gained,
            canRepair && startOnRepairTab(data, gamePlayer),
            uiContext);
    final IntegerMap<Resource> leftAfterRepairs = new IntegerMap<>(resources);
    leftAfterRepairs.subtract(PurchaseDelegate.getRepairCosts(picked.repairs(), gamePlayer, data));
    final IntegerMap<ProductionRule> edited =
        CombatMovePurchase.fitToResources(picked.purchase(), leftAfterRepairs);
    setForCombatMove(data, gamePlayer, edited);
    rememberTab(picked.closedOnRepairTab());
    final boolean keep =
        PurchasePanel.tooManyToPlaceWarning(data, gamePlayer, edited)
            .map(
                question ->
                    JOptionPane.showConfirmDialog(
                            parent,
                            question,
                            I18n.text("actions.CombatMovePurchasePlan.confirmTitle"),
                            JOptionPane.YES_NO_OPTION)
                        == JOptionPane.YES_OPTION)
            .orElse(true);
    if (!keep) {
      return editDuringCombatMove(
          parent, data, gamePlayer, uiContext, picked.repairs(), repaired, refund, gained);
    }
    return picked.repairs();
  }

  /**
   * The Repair tab is shown first the first time the window opens in a turn, so damage is noticed,
   * and afterwards only if the player left the window on it.
   */
  synchronized boolean startOnRepairTab(final GameData data, final GamePlayer gamePlayer) {
    return !wasOpenedThisTurn(data, gamePlayer) || closedOnRepairTab;
  }

  /**
   * Whether the purchase step after combat move still has to settle repairs next to the planned
   * units, because this client did not offer them during combat move, as after loading a game or on
   * a map that has the purchase there anyway.
   */
  public boolean offersRepairsAtPurchaseStep(final GameData data, final GamePlayer gamePlayer) {
    return CombatMovePurchase.isInPlannedPurchaseStep(data)
        && (!wasOpenedThisTurn(data, gamePlayer)
            || CombatMovePurchase.isBuyingAfterCombatMoveAnyway(data, gamePlayer))
        && hasPlanForPurchaseStep(data, gamePlayer)
        && CombatMovePurchase.hasUnitsToRepair(data, gamePlayer);
  }

  public boolean planLeavesMoneyForARepair(final GameData data, final GamePlayer gamePlayer) {
    if (gamePlayer.getRepairFrontier() == null) {
      return false;
    }
    final IntegerMap<Resource> left =
        CombatMovePurchase.leftAfter(
            CombatMovePlan.spendable(gamePlayer, gainedDuringCombatMove(data)),
            CombatMovePurchase.costOf(planForPurchaseStep(data, gamePlayer)));
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      return data.getMap().getTerritories().stream()
          .flatMap(territory -> territory.getUnits().stream())
          .filter(
              Matches.unitIsOwnedByAnyOf(
                      GameStepPropertiesHelper.getRepairPlayers(data, gamePlayer))
                  .and(Matches.unitHasTakenSomeBombingUnitDamage()))
          .anyMatch(unit -> canPayOneRepair(unit, left, gamePlayer, data));
    }
  }

  private static boolean canPayOneRepair(
      final Unit unit,
      final IntegerMap<Resource> left,
      final GamePlayer gamePlayer,
      final GameData data) {
    return gamePlayer.getRepairFrontier().getRules().stream()
        .filter(rule -> rule.getAnyResultKey().equals(unit.getType()))
        .anyMatch(
            rule -> {
              final IntegerMap<RepairRule> one = new IntegerMap<>();
              one.put(rule, 1);
              return left.greaterThanOrEqualTo(
                  PurchaseDelegate.getRepairCosts(Map.of(unit, one), gamePlayer, data));
            });
  }

  /** Nothing can be repaired with what the plan leaves, so no repair window is shown this turn. */
  public synchronized void skipRepairsAtPurchaseStep(
      final GameData data, final GamePlayer gamePlayer) {
    windowPlayer = gamePlayer;
    windowRound = data.getSequence().getRound();
  }

  /**
   * Opens the purchase window with the planned units and the Repair tab first, and keeps the units
   * picked as the plan. Returns the repairs picked. Call on the event dispatch thread.
   */
  public Map<Unit, IntegerMap<RepairRule>> editAtPurchaseStep(
      final JFrame parent,
      final GameData data,
      final GamePlayer gamePlayer,
      final Collection<GamePlayer> repairPlayers,
      final UiContext uiContext) {
    final TabbedProductionPanel.PurchaseAndRepairs picked =
        TabbedProductionPanel.getProductionAndRepairs(
            gamePlayer,
            parent,
            data,
            planForPurchaseStep(data, gamePlayer),
            repairPlayers,
            Map.of(),
            new IntegerMap<>(),
            new IntegerMap<>(),
            gainedDuringCombatMove(data),
            true,
            uiContext);
    final IntegerMap<Resource> leftAfterRepairs =
        CombatMovePlan.spendable(gamePlayer, gainedDuringCombatMove(data));
    leftAfterRepairs.subtract(PurchaseDelegate.getRepairCosts(picked.repairs(), gamePlayer, data));
    keepForPurchaseStep(
        data, gamePlayer, CombatMovePurchase.fitToResources(picked.purchase(), leftAfterRepairs));
    return picked.repairs();
  }

  /** Resources gained during combat move, which a purchase step added after it can't spend. */
  public static IntegerMap<Resource> gainedDuringCombatMove(final GameData data) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      final GameStep step = data.getSequence().getStep();
      return CombatMovePurchase.isCombatMovePurchaseStep(step)
              && step.getDelegate() instanceof PurchaseDelegate delegate
          ? delegate.getGainedDuringCombatMove()
          : new IntegerMap<>();
    }
  }

  private static IntegerMap<Resource> spendableAtPurchaseStep(
      final GameData data, final GamePlayer gamePlayer) {
    return CombatMovePlan.spendable(gamePlayer, gainedDuringCombatMove(data));
  }

  public synchronized IntegerMap<ProductionRule> planForPurchaseStep(
      final GameData data, final GamePlayer gamePlayer) {
    final IntegerMap<ProductionRule> plan =
        purchase != null ? getOwnPlan(data, gamePlayer) : pendingOfCurrentStep(data).orElse(null);
    return plan == null ? new IntegerMap<>() : new IntegerMap<>(plan);
  }

  private synchronized void keepForPurchaseStep(
      final GameData data, final GamePlayer gamePlayer, final IntegerMap<ProductionRule> plan) {
    clear();
    setPendingOfCurrentStep(data, plan);
    windowPlayer = gamePlayer;
    windowRound = data.getSequence().getRound();
  }

  /** Whether the purchase window was opened in this combat move, so repairs were offered. */
  public synchronized boolean wasOpenedThisTurn(final GameData data, final GamePlayer gamePlayer) {
    return gamePlayer.equals(windowPlayer) && windowRound == data.getSequence().getRound();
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
    player = gamePlayer;
    round = data.getSequence().getRound();
    purchase = new IntegerMap<>(picked.get());
  }

  /** Copies the plan to the next purchase step so saves keep it. Call when combat move starts. */
  public synchronized void keepInSaveGame(final GameData data, final GamePlayer gamePlayer) {
    if (!isOwnPlan(data, gamePlayer) || purchase == null) {
      return;
    }
    CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(data, gamePlayer)
        .ifPresent(delegate -> delegate.setPendingProductionRules(new IntegerMap<>(purchase)));
  }

  public synchronized void setForCombatMove(
      final GameData data,
      final GamePlayer gamePlayer,
      final IntegerMap<ProductionRule> newPurchase) {
    player = gamePlayer;
    round = data.getSequence().getRound();
    purchase = new IntegerMap<>(newPurchase);
    CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(data, gamePlayer)
        .ifPresent(delegate -> delegate.setPendingProductionRules(new IntegerMap<>(newPurchase)));
  }

  /** Call when a move is done, before the host ends it. */
  public synchronized void rememberSituation(final GameData data, final GamePlayer gamePlayer) {
    final boolean isAnotherMoveBeforePurchase = situationAfterMove != null;
    if (isAnotherMoveBeforePurchase
        || CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(data, gamePlayer)
            .isPresent()) {
      situationAfterMove = PurchaseSituation.of(data, gamePlayer);
    }
  }

  /**
   * Whether anything the player would look at when buying has changed since the move, such as by a
   * trigger that adds units. Also true if it isn't known, as after loading a game saved in the
   * purchase step. Answers once for each move.
   */
  public synchronized boolean isSituationChangedSinceMove(
      final GameData data, final GamePlayer gamePlayer) {
    final PurchaseSituation before = situationAfterMove;
    situationAfterMove = null;
    return before == null || !before.equals(PurchaseSituation.of(data, gamePlayer));
  }

  public synchronized Optional<IntegerMap<ProductionRule>> takeForPurchaseStep(
      final GameData data, final GamePlayer gamePlayer) {
    if (!CombatMovePurchase.isInPlannedPurchaseStep(data)) {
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
    if (!CombatMovePurchase.isInPlannedPurchaseStep(data)) {
      return false;
    }
    if (isOwnPlan(data, gamePlayer) && purchase != null && purchase.totalValues() > 0) {
      return true;
    }
    return pendingOfCurrentStep(data).filter(p -> p.totalValues() > 0).isPresent();
  }

  public synchronized void clear() {
    player = null;
    purchase = null;
  }

  /** Call when a purchase is done, as the same turn can have another one. */
  public synchronized void forgetWindow() {
    windowPlayer = null;
  }

  private boolean isOwnPlan(final GameData data, final GamePlayer gamePlayer) {
    return gamePlayer.equals(player) && round == data.getSequence().getRound();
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
    if (!CombatMovePurchase.isInPlannedPurchaseStep(data)) {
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
                        pending, spendableAtPurchaseStep(data, gamePlayer))));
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
