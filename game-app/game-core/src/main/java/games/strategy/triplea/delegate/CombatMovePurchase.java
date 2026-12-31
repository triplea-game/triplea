package games.strategy.triplea.delegate;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Splitter;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameSequence;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.ProductionFrontier;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.properties.BooleanProperty;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.triplea.Constants;
import games.strategy.triplea.Properties;
import games.strategy.triplea.attachments.TerritoryAttachment;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import javax.annotation.Nullable;
import lombok.experimental.UtilityClass;
import org.triplea.java.collections.IntegerMap;

/**
 * Buying units during combat move: when the game option is on, every player gets a second purchase
 * step right after their combat move. Human players skip the normal purchase and buy in the second
 * step; for AI players the second step passes by.
 *
 * <p>A map whose normal purchase step is already right after combat move gets no second step. Its
 * players plan their purchase during combat move, and pay for it in the normal step.
 *
 * <p>All of this works the same for a purchase right before or after non-combat move. Each purchase
 * goes with the move next to it, so a map can have several of these orders, even in one turn.
 * Unless it says otherwise, "combat move" in the names here means the move the purchase goes with.
 */
@UtilityClass
public class CombatMovePurchase {
  private static final String STEP_NAME_SUFFIX = "CombatPurchase";
  private static final String NON_COMBAT_STEP_NAME_SUFFIX = "NonCombatPurchase";
  private static final String STEP_DISPLAY_NAME = "Buy During Combat Move";
  private static final String NON_COMBAT_STEP_DISPLAY_NAME = "Buy During Non Combat Move";
  private static final int MAX_REASONS_SHOWN = 3;

  /** What matters most to a player who buys units comes first. */
  private static final Comparator<String> BY_IMPORTANCE =
      Comparator.comparingInt(
          reason -> {
            final int index =
                List.of(
                        "units can be added or removed",
                        "dice can be rolled",
                        "territories can change owner",
                        "money can change",
                        "resources can be spent",
                        "what you can buy can change",
                        "production can change")
                    .indexOf(reason);
            return index == -1 ? Integer.MAX_VALUE : index;
          });

  /**
   * Gives the host the game option to turn this on, unless the map locks it or has no purchase
   * right before or after a move. It starts as the map says, or else on if {@link
   * CombatMovePurchaseCheck} finds no reason against it.
   */
  public static void addGameOption(final GameData data) {
    try (GameData.Unlocker ignored = data.acquireWriteLock()) {
      final Serializable mapValue = data.getProperties().get(Constants.MERGE_PURCHASE_AND_MOVE);
      final boolean isEditable =
          data.getProperties().getEditablePropertiesByName().get(Constants.MERGE_PURCHASE_AND_MOVE)
              instanceof BooleanProperty;
      if ((mapValue != null && !isEditable) || !hasPurchaseNextToMove(data.getSequence())) {
        return;
      }
      final ReasonsAgainst reasonsAgainst = findReasonsAgainst(data);
      data.getProperties()
          .addEditableProperty(
              newGameOption(
                  mapValue == null ? reasonsAgainst.isEmpty() : (Boolean) mapValue,
                  (Boolean) mapValue,
                  reasonsAgainst,
                  CombatMovePurchaseCheck.showsMinorInformation(data)));
    }
  }

  /** For a save made before the option existed: off, so that the game goes on as it was. */
  public static void addGameOptionToSave(final GameData data) {
    try (GameData.Unlocker ignored = data.acquireWriteLock()) {
      if (data.getProperties().get(Constants.MERGE_PURCHASE_AND_MOVE) == null
          && hasPurchaseNextToMove(data.getSequence())) {
        data.getProperties()
            .addEditableProperty(
                newGameOption(
                    false,
                    null,
                    findReasonsAgainst(data),
                    CombatMovePurchaseCheck.showsMinorInformation(data)));
      }
    }
  }

  /**
   * Reasons for purchases that come before the move and for those that come after it, each null if
   * the map has no such purchase.
   */
  record ReasonsAgainst(
      @Nullable Set<String> whenBuyingFirst, @Nullable Set<String> whenMovingFirst) {
    boolean isEmpty() {
      return (whenBuyingFirst == null || whenBuyingFirst.isEmpty())
          && (whenMovingFirst == null || whenMovingFirst.isEmpty());
    }

    boolean hasBothOrders() {
      return whenBuyingFirst != null && whenMovingFirst != null;
    }
  }

  private static ReasonsAgainst findReasonsAgainst(final GameData data) {
    return new ReasonsAgainst(
        hasPurchaseBeforeMove(data.getSequence())
            ? CombatMovePurchaseCheck.findReasonsWhenBuyingFirst(data)
            : null,
        hasPurchaseAfterMove(data.getSequence())
            ? CombatMovePurchaseCheck.findReasonsWhenMovingFirst(data)
            : null);
  }

  @VisibleForTesting
  static BooleanProperty newGameOption(
      final boolean startsOn,
      final @Nullable Boolean mapValue,
      final ReasonsAgainst reasonsAgainst,
      final boolean showsMinorInformation) {
    final List<String> whenBuyingFirst = toPlainReasons(reasonsAgainst.whenBuyingFirst());
    final List<String> whenMovingFirst = toPlainReasons(reasonsAgainst.whenMovingFirst());
    final String note;
    final String explanation;
    if (!whenBuyingFirst.isEmpty() || !whenMovingFirst.isEmpty()) {
      note = "Not recommended for this map";
      final boolean bothOrders = reasonsAgainst.hasBothOrders();
      final List<String> sentences = new ArrayList<>();
      if (!whenBuyingFirst.isEmpty()) {
        sentences.add(
            (bothOrders ? "Between a purchase and the move after it, " : "Between the two phases, ")
                + joinReasons(whenBuyingFirst)
                + ".");
      }
      if (!whenMovingFirst.isEmpty()) {
        sentences.add(
            (bothOrders ? "Between a move and the purchase after it, " : "Between the two phases, ")
                + joinReasons(whenMovingFirst)
                + ". If your money, your units or what you can buy changed, the purchase window opens"
                + " again before you pay.");
      }
      explanation = String.join(" ", sentences);
    } else if (!reasonsAgainst.isEmpty()) {
      note = "Unclear for this map";
      explanation = "This map's XML has complex features.";
    } else {
      note = "Recommended for this map";
      explanation =
          showsMinorInformation
              ? "Some extra information may be visible while buying (AA losses, etc.), but this is"
                  + " deemed minor."
              : "Nothing in this map's rules happens between the two phases.";
    }
    final String mapDefault =
        mapValue == null
            ? ""
            : "<br>This map turns it " + (mapValue ? "on" : "off") + " by default.";
    final String hint = reasonsAgainst.isEmpty() || startsOn ? "" : " You can still turn it on.";
    return new BooleanProperty(
        Constants.MERGE_PURCHASE_AND_MOVE,
        "<html><body style='width: 300px'>Buy units during your move instead of in a"
            + " separate purchase phase."
            + (reasonsAgainst.hasBothOrders()
                ? " This map has purchases both before and after a move, and all of them are merged."
                : "")
            + "<br>"
            + explanation
            + hint
            + mapDefault,
        startsOn,
        note,
        !reasonsAgainst.isEmpty());
  }

  /** Which trigger, action or step it is would mean little to the host. */
  private static List<String> toPlainReasons(final @Nullable Set<String> reasons) {
    return reasons == null
        ? List.of()
        : reasons.stream()
            .map(reason -> reason.substring(reason.lastIndexOf(": ") + 2))
            .filter(reason -> !reason.equals(CombatMovePurchaseCheck.UNKNOWN_STEP))
            .distinct()
            .sorted(BY_IMPORTANCE.thenComparing(Comparator.naturalOrder()))
            .toList();
  }

  private static String joinReasons(final List<String> reasons) {
    if (reasons.size() > MAX_REASONS_SHOWN) {
      return String.join(", ", reasons.subList(0, MAX_REASONS_SHOWN)) + " and more";
    }
    return reasons.size() == 1
        ? reasons.getFirst()
        : String.join(", ", reasons.subList(0, reasons.size() - 1)) + " and " + reasons.getLast();
  }

  private static boolean hasPurchaseNextToMove(final GameSequence sequence) {
    return hasPurchaseBeforeMove(sequence) || hasPurchaseAfterMove(sequence);
  }

  private static boolean hasPurchaseAfterMove(final GameSequence sequence) {
    return IntStream.range(0, sequence.size())
        .anyMatch(index -> findMoveBefore(sequence, index) != -1);
  }

  static boolean hasPurchaseBeforeMove(final GameSequence sequence) {
    for (int index = 0; index < sequence.size(); index++) {
      if (isNormalPurchaseStep(sequence.getStep(index)) && findMoveAfter(sequence, index) != -1) {
        return true;
      }
    }
    return false;
  }

  /** Safe on saves, including saves made without these steps. */
  public static void addCombatMovePurchaseSteps(final GameData data) {
    try (GameData.Unlocker ignored = data.acquireWriteLock()) {
      addCombatMovePurchaseSteps(data, data.getSequence());
    }
  }

  /**
   * Takes the added steps out again, so a game without the option plays as before. A step that a
   * turn in progress still needs is kept until the next load.
   */
  public static void removeUnusedCombatMovePurchaseSteps(final GameData data) {
    try (GameData.Unlocker ignored = data.acquireWriteLock()) {
      final GameSequence sequence = data.getSequence();
      for (int index = sequence.size() - 1; index >= 0; index--) {
        final GameStep step = sequence.getStep(index);
        if (isNeededThisTurn(sequence, index)) {
          continue;
        }
        if (isCombatMovePurchaseStep(step)) {
          sequence.removeStep(index);
        }
        step.getProperties().remove(GameStep.PropertyKeys.PLANNED_DURING_COMBAT_MOVE);
      }
    }
  }

  private static boolean isNeededThisTurn(final GameSequence sequence, final int index) {
    final GameStep step = sequence.getStep(index);
    final int current = sequence.getStepIndex();
    if (current == index) {
      return true;
    }
    if (!isPlannedPurchaseStep(step)
        || !(step.getDelegateOptional().orElse(null) instanceof PurchaseDelegate delegate)) {
      return false;
    }
    return delegate.isPurchaseLeftForCombatMove(step.getPlayerId())
        || (current == index - 1 && delegate.getPendingProductionRules() != null);
  }

  private static void addCombatMovePurchaseSteps(final GameData data, final GameSequence sequence) {
    for (int index = 0; index < sequence.size(); index++) {
      final GameStep purchase = sequence.getStep(index);
      if (!isNormalPurchaseStep(purchase)) {
        continue;
      }
      final int moveIndex = findMoveAfter(sequence, index);
      if (moveIndex == -1 || hasCombatMovePurchaseAfter(sequence, moveIndex)) {
        continue;
      }
      sequence.insertStepAfter(
          moveIndex, newCombatMovePurchaseStep(data, purchase, sequence.getStep(moveIndex)));
    }
    for (int index = 0; index < sequence.size(); index++) {
      if (findMoveBefore(sequence, index) != -1) {
        sequence
            .getStep(index)
            .getProperties()
            .setProperty(GameStep.PropertyKeys.PLANNED_DURING_COMBAT_MOVE, "true");
      }
    }
  }

  /**
   * Returns {@code purchase}, with units taken off if needed so that it costs no more than {@code
   * available}. Units of the most expensive rule are taken off first.
   */
  public static IntegerMap<ProductionRule> fitToResources(
      final IntegerMap<ProductionRule> purchase, final IntegerMap<Resource> available) {
    final IntegerMap<ProductionRule> fitted = new IntegerMap<>(purchase);
    while (!available.greaterThanOrEqualTo(costOf(fitted))) {
      final ProductionRule mostExpensive =
          fitted.keySet().stream()
              .filter(rule -> fitted.getInt(rule) > 0)
              .max(Comparator.comparingInt(rule -> rule.getCosts().totalValues()))
              .orElseThrow();
      fitted.add(mostExpensive, -1);
      if (fitted.getInt(mostExpensive) == 0) {
        fitted.removeKey(mostExpensive);
      }
    }
    return fitted;
  }

  public static IntegerMap<Resource> leftAfter(
      final IntegerMap<Resource> resources, final IntegerMap<Resource> spent) {
    final IntegerMap<Resource> left = new IntegerMap<>(resources);
    left.subtract(spent);
    for (final Resource resource : left.keySet()) {
      left.put(resource, Math.max(0, left.getInt(resource)));
    }
    return left;
  }

  public static IntegerMap<Resource> costOf(final IntegerMap<ProductionRule> purchase) {
    return PurchaseDelegate.getCosts(purchase);
  }

  private static GameStep newCombatMovePurchaseStep(
      final GameData data, final GameStep purchase, final GameStep move) {
    final java.util.Properties properties = new java.util.Properties();
    properties.putAll(purchase.getProperties());
    properties.setProperty(GameStep.PropertyKeys.BUY_DURING_COMBAT_MOVE, "true");
    final String name = purchase.getName();
    final String prefix = name.substring(0, name.length() - "Purchase".length());
    return new GameStep(
        prefix + (move.isNonCombat() ? NON_COMBAT_STEP_NAME_SUFFIX : STEP_NAME_SUFFIX),
        move.isNonCombat() ? NON_COMBAT_STEP_DISPLAY_NAME : STEP_DISPLAY_NAME,
        purchase.getPlayerId(),
        purchase.getDelegate(),
        data,
        properties);
  }

  private static boolean hasCombatMovePurchaseAfter(
      final GameSequence sequence, final int moveIndex) {
    return moveIndex + 1 < sequence.size()
        && isCombatMovePurchaseStep(sequence.getStep(moveIndex + 1));
  }

  /** -1 if {@code moveIndex} has no step after it that pays for a planned purchase. */
  private static int findPlannedPurchaseAfter(final GameSequence sequence, final int moveIndex) {
    final GamePlayer player = sequence.getStep(moveIndex).getPlayerId();
    int index = moveIndex + 1;
    while (index < sequence.size() && isAirborneMoveOf(player, sequence.getStep(index))) {
      index++;
    }
    return index < sequence.size()
            && isPlannedPurchaseStep(sequence.getStep(index))
            && Objects.equals(player, sequence.getStep(index).getPlayerId())
        ? index
        : -1;
  }

  /**
   * The move that a map's own purchase step comes right after, or -1. Only the same player's
   * airborne move may be in between. A purchase between two moves goes with the one after it.
   */
  static int findMoveBefore(final GameSequence sequence, final int purchaseIndex) {
    final GameStep purchase = sequence.getStep(purchaseIndex);
    if (!isNormalPurchaseStep(purchase) || findMoveAfter(sequence, purchaseIndex) != -1) {
      return -1;
    }
    int index = purchaseIndex - 1;
    while (index >= 0 && isAirborneMoveOf(purchase.getPlayerId(), sequence.getStep(index))) {
      index--;
    }
    return index >= 0
            && isMergeableMoveStep(sequence.getStep(index))
            && Objects.equals(purchase.getPlayerId(), sequence.getStep(index).getPlayerId())
        ? index
        : -1;
  }

  private static boolean isAirborneMoveOf(final GamePlayer player, final GameStep step) {
    return GameStep.isAirborneCombatMoveStepName(step.getName())
        && Objects.equals(player, step.getPlayerId());
  }

  /** -1 if anyone moves, fights, places or ends a turn first; a shared turn's purchases pass. */
  static int findMoveAfter(final GameSequence sequence, final int purchaseIndex) {
    final GamePlayer player = sequence.getStep(purchaseIndex).getPlayerId();
    for (int i = purchaseIndex + 1; i < sequence.size(); i++) {
      final GameStep step = sequence.getStep(i);
      final boolean samePlayer = Objects.equals(player, step.getPlayerId());
      final String name = step.getName();
      if (samePlayer && isMergeableMoveStep(step)) {
        return i;
      }
      if (step.getPlayerId() == null
          || GameStep.isMoveStepName(name)
          || GameStep.isBattleStepName(name)
          || GameStep.isPlaceStepName(name)
          || GameStep.isBidStepName(name)
          || GameStep.isEndTurnStepName(name)
          || (samePlayer && GameStep.isPurchaseStepName(name))) {
        return -1;
      }
    }
    return -1;
  }

  public static boolean isCombatMovePurchaseStep(final GameStep step) {
    return Boolean.parseBoolean(
        step.getProperties().getProperty(GameStep.PropertyKeys.BUY_DURING_COMBAT_MOVE));
  }

  /** The map's own purchase step right after combat move, bought as planned during that move. */
  private static boolean isNormalPlannedPurchaseStep(final GameStep step) {
    return Boolean.parseBoolean(
        step.getProperties().getProperty(GameStep.PropertyKeys.PLANNED_DURING_COMBAT_MOVE));
  }

  /** Whether a purchase planned during combat move is paid in {@code step}. */
  public static boolean isPlannedPurchaseStep(final GameStep step) {
    return isCombatMovePurchaseStep(step) || isNormalPlannedPurchaseStep(step);
  }

  /**
   * Whether {@code player} may buy in the current step, or plan to, without having skipped a
   * purchase before, because the map has it right after combat move.
   */
  public static boolean isBuyingAfterCombatMoveAnyway(
      final GameData data, final GamePlayer player) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      final GameSequence sequence = data.getSequence();
      final GameStep step = sequence.getStep();
      if (!player.equals(step.getPlayerId())) {
        return false;
      }
      final int purchaseIndex =
          isMergeableMoveStep(step)
              ? findPlannedPurchaseAfter(sequence, sequence.getStepIndex())
              : sequence.getStepIndex();
      return purchaseIndex != -1
          && isNormalPlannedPurchaseStep(sequence.getStep(purchaseIndex))
          && TerritoryAttachment.doWeHaveEnoughCapitalsToProduce(player, data.getMap());
    }
  }

  /**
   * Whether the current step can spend resources gained during the combat move before it, which the
   * plan made during that move could not.
   */
  public static boolean canSpendGainsOfCombatMove(final GameData data) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      final GameStep step = data.getSequence().getStep();
      return isNormalPlannedPurchaseStep(step)
          && step.getDelegate() instanceof PurchaseDelegate delegate
          && !delegate.getGainedDuringCombatMove().allValuesEqual(0);
    }
  }

  /** Leaves out what {@code player} can no longer buy, as after a trigger changed it. */
  public static IntegerMap<ProductionRule> stillOffered(
      final IntegerMap<ProductionRule> purchase, final GamePlayer player) {
    final IntegerMap<ProductionRule> offered = new IntegerMap<>(purchase);
    final ProductionFrontier frontier = player.getProductionFrontier();
    purchase.keySet().stream()
        .filter(rule -> frontier == null || !frontier.getRules().contains(rule))
        .forEach(offered::removeKey);
    return offered;
  }

  static boolean isNormalPurchaseStep(final GameStep step) {
    if (step.getPlayerId() == null
        || !GameStep.isPurchaseStepName(step.getName())
        || isCombatMovePurchaseStep(step)) {
      return false;
    }
    final String bidProperty = step.getProperties().getProperty(GameStep.PropertyKeys.BID);
    if (bidProperty != null && Boolean.parseBoolean(bidProperty)) {
      return false;
    }
    if (Boolean.parseBoolean(
        step.getProperties().getProperty(GameStep.PropertyKeys.ONLY_REPAIR_IF_DISABLED))) {
      return false;
    }
    final Optional<IDelegate> delegate = step.getDelegateOptional();
    return delegate.isPresent()
        && delegate.get() instanceof PurchaseDelegate
        && !(delegate.get() instanceof BidPurchaseDelegate)
        && !(delegate.get() instanceof NoPuPurchaseDelegate);
  }

  private static boolean isMergeableMoveStep(final GameStep step) {
    final String name = step.getName();
    return (GameStep.isCombatMoveStepName(name) || GameStep.isNonCombatMoveStepName(name))
        && !GameStep.isAirborneCombatMoveStepName(name);
  }

  public static boolean isInPlannedPurchaseStep(final GameData data) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      return isPlannedPurchaseStep(data.getSequence().getStep());
    }
  }

  public static boolean canDeferCurrentPurchase(final GameData data, final GamePlayer player) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      final GameSequence sequence = data.getSequence();
      final int current = sequence.getStepIndex();
      final GameStep step = sequence.getStep();
      if (!player.equals(step.getPlayerId()) || !isNormalPurchaseStep(step)) {
        return false;
      }
      final int moveIndex = findMoveAfter(sequence, current);
      return moveIndex != -1 && hasCombatMovePurchaseAfter(sequence, moveIndex);
    }
  }

  /**
   * Saving from history at an added step that has since been removed resumes at that player's move
   * instead, rather than at the first step of the game.
   */
  public static Optional<GameStep> findStepToResumeInstead(
      final GameSequence sequence, final String stepName, @Nullable final GamePlayer player) {
    if (!stepName.endsWith(STEP_NAME_SUFFIX)
        || sequence.getSteps().stream().anyMatch(step -> step.getName().equals(stepName))) {
      return Optional.empty();
    }
    final boolean nonCombat = stepName.endsWith(NON_COMBAT_STEP_NAME_SUFFIX);
    return sequence.getSteps().stream()
        .filter(step -> Objects.equals(player, step.getPlayerId()) && isMergeableMoveStep(step))
        .filter(step -> step.isNonCombat() == nonCombat)
        .findFirst();
  }

  /**
   * Records that {@code player} skips the current purchase step, so the step after their combat
   * move is played even if the option is turned off or someone else takes over the nation.
   */
  public static void leaveCurrentPurchaseForCombatMove(
      final GameData data, final GamePlayer player) {
    currentPurchaseDelegate(data).ifPresent(d -> d.leavePurchaseForCombatMove(player));
  }

  /** Call during combat move or the purchase step after it. */
  public static boolean isPurchaseLeftForCombatMove(final GameData data, final GamePlayer player) {
    return currentPurchaseDelegate(data)
        .or(() -> findPurchaseDelegateForCurrentCombatMove(data, player))
        .filter(d -> d.isPurchaseLeftForCombatMove(player) || d.getPendingProductionRules() != null)
        .isPresent();
  }

  /** For clients of a network game, whose copy of the delegate does not run end(). */
  public static void forgetPurchaseLeftForCombatMove(final GameData data, final GamePlayer player) {
    currentPurchaseDelegate(data).ifPresent(d -> d.forgetPurchaseLeftForCombatMove(player));
  }

  private static Optional<PurchaseDelegate> currentPurchaseDelegate(final GameData data) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      return data.getSequence().getStep().getDelegate() instanceof PurchaseDelegate delegate
          ? Optional.of(delegate)
          : Optional.empty();
    }
  }

  /** The plan made during combat move is kept on this delegate as pending production (saved). */
  public static Optional<PurchaseDelegate> findPurchaseDelegateForCurrentCombatMove(
      final GameData data, final GamePlayer player) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      final GameSequence sequence = data.getSequence();
      final int current = sequence.getStepIndex();
      final GameStep currentStep = sequence.getStep();
      if (!player.equals(currentStep.getPlayerId()) || !isMergeableMoveStep(currentStep)) {
        return Optional.empty();
      }
      final int purchaseIndex = findPlannedPurchaseAfter(sequence, current);
      return purchaseIndex != -1
              && sequence.getStep(purchaseIndex).getDelegate() instanceof PurchaseDelegate delegate
          ? Optional.of(delegate)
          : Optional.empty();
    }
  }

  public static boolean hasUnitsToRepair(final GameData data, final GamePlayer player) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      if (player.getRepairFrontier() == null
          || player.getRepairFrontier().getRules().isEmpty()
          || !Properties.getDamageFromBombingDoneToUnitsInsteadOfTerritories(
              data.getProperties())) {
        return false;
      }
      final Predicate<Unit> myDamaged =
          Matches.unitIsOwnedBy(player).and(Matches.unitHasTakenSomeBombingUnitDamage());
      return data.getMap().getTerritories().stream()
          .anyMatch(territory -> territory.anyUnitsMatch(myDamaged));
    }
  }

  public static Set<GamePlayer> getRepairPlayersForCurrentCombatMove(
      final GameData data, final GamePlayer player) {
    final Set<GamePlayer> players = new HashSet<>();
    players.add(player);
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      final GameSequence sequence = data.getSequence();
      final int next = findPlannedPurchaseAfter(sequence, sequence.getStepIndex());
      if (next == -1) {
        return players;
      }
      final String names =
          sequence.getStep(next).getProperties().getProperty(GameStep.PropertyKeys.REPAIR_PLAYERS);
      if (names != null) {
        for (final String name : Splitter.on(':').split(names)) {
          Optional.ofNullable(data.getPlayerList().getPlayerId(name)).ifPresent(players::add);
        }
      }
    }
    return players;
  }
}
