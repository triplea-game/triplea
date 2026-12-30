package games.strategy.triplea.delegate;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.base.Splitter;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameSequence;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.properties.BooleanProperty;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.triplea.Constants;
import games.strategy.triplea.Properties;
import java.io.Serializable;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import lombok.experimental.UtilityClass;
import org.triplea.java.collections.IntegerMap;

/**
 * Buying units during combat move: when the game option is on, every player gets a second purchase
 * step right after their combat move. Human players skip the normal purchase and buy in the second
 * step; for AI players the second step passes by.
 */
@UtilityClass
public class CombatMovePurchase {
  private static final String STEP_NAME_SUFFIX = "CombatPurchase";
  private static final String STEP_DISPLAY_NAME = "Buy During Combat Move";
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
   * right before a combat move. It starts as the map says, or else on if {@link
   * CombatMovePurchaseCheck} finds no reason against it.
   */
  public static void addGameOption(final GameData data) {
    try (GameData.Unlocker ignored = data.acquireWriteLock()) {
      final Serializable mapValue = data.getProperties().get(Constants.MERGE_PURCHASE_COMBAT_MOVE);
      final boolean isEditable =
          data.getProperties()
                  .getEditablePropertiesByName()
                  .get(Constants.MERGE_PURCHASE_COMBAT_MOVE)
              instanceof BooleanProperty;
      if ((mapValue != null && !isEditable) || !hasPurchaseBeforeCombatMove(data.getSequence())) {
        return;
      }
      final Set<String> reasonsAgainst = CombatMovePurchaseCheck.findReasonsAgainst(data);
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
      if (data.getProperties().get(Constants.MERGE_PURCHASE_COMBAT_MOVE) == null
          && hasPurchaseBeforeCombatMove(data.getSequence())) {
        data.getProperties()
            .addEditableProperty(
                newGameOption(
                    false,
                    null,
                    CombatMovePurchaseCheck.findReasonsAgainst(data),
                    CombatMovePurchaseCheck.showsMinorInformation(data)));
      }
    }
  }

  @VisibleForTesting
  static BooleanProperty newGameOption(
      final boolean startsOn,
      final @Nullable Boolean mapValue,
      final Set<String> reasonsAgainst,
      final boolean showsMinorInformation) {
    // which trigger, action or step it is would mean little to the host
    final List<String> plainReasons =
        reasonsAgainst.stream()
            .map(reason -> reason.substring(reason.lastIndexOf(": ") + 2))
            .filter(reason -> !reason.equals(CombatMovePurchaseCheck.UNKNOWN_STEP))
            .distinct()
            .sorted(BY_IMPORTANCE.thenComparing(Comparator.naturalOrder()))
            .toList();
    final String note;
    final String explanation;
    if (!plainReasons.isEmpty()) {
      note = "Not recommended for this map";
      explanation = "Between the two phases, " + joinReasons(plainReasons) + ".";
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
        Constants.MERGE_PURCHASE_COMBAT_MOVE,
        "<html><body style='width: 300px'>Buy units during combat move instead of before it.<br>"
            + explanation
            + hint
            + mapDefault,
        startsOn,
        note,
        !reasonsAgainst.isEmpty());
  }

  private static String joinReasons(final List<String> reasons) {
    if (reasons.size() > MAX_REASONS_SHOWN) {
      return String.join(", ", reasons.subList(0, MAX_REASONS_SHOWN)) + " and more";
    }
    return reasons.size() == 1
        ? reasons.getFirst()
        : String.join(", ", reasons.subList(0, reasons.size() - 1)) + " and " + reasons.getLast();
  }

  private static boolean hasPurchaseBeforeCombatMove(final GameSequence sequence) {
    for (int index = 0; index < sequence.size(); index++) {
      if (isNormalPurchaseStep(sequence.getStep(index))
          && findCombatMoveAfter(sequence, index) != -1) {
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
        if (isCombatMovePurchaseStep(step) && !isNeededThisTurn(sequence, index)) {
          sequence.removeStep(index);
        }
      }
    }
  }

  private static boolean isNeededThisTurn(final GameSequence sequence, final int index) {
    final GameStep step = sequence.getStep(index);
    final int current = sequence.getStepIndex();
    if (current == index) {
      return true;
    }
    if (!(step.getDelegateOptional().orElse(null) instanceof PurchaseDelegate delegate)) {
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
      final int combatMoveIndex = findCombatMoveAfter(sequence, index);
      if (combatMoveIndex == -1 || hasCombatMovePurchaseAfter(sequence, combatMoveIndex)) {
        continue;
      }
      sequence.insertStepAfter(combatMoveIndex, newCombatMovePurchaseStep(data, purchase));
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

  private static GameStep newCombatMovePurchaseStep(final GameData data, final GameStep purchase) {
    final java.util.Properties properties = new java.util.Properties();
    properties.putAll(purchase.getProperties());
    properties.setProperty(GameStep.PropertyKeys.BUY_DURING_COMBAT_MOVE, "true");
    final String name = purchase.getName();
    final String prefix = name.substring(0, name.length() - "Purchase".length());
    return new GameStep(
        prefix + STEP_NAME_SUFFIX,
        STEP_DISPLAY_NAME,
        purchase.getPlayerId(),
        purchase.getDelegate(),
        data,
        properties);
  }

  private static boolean hasCombatMovePurchaseAfter(
      final GameSequence sequence, final int combatMoveIndex) {
    return combatMoveIndex + 1 < sequence.size()
        && isCombatMovePurchaseStep(sequence.getStep(combatMoveIndex + 1));
  }

  /** -1 if anyone moves, fights, places or ends a turn first; a shared turn's purchases pass. */
  static int findCombatMoveAfter(final GameSequence sequence, final int purchaseIndex) {
    final GamePlayer player = sequence.getStep(purchaseIndex).getPlayerId();
    for (int i = purchaseIndex + 1; i < sequence.size(); i++) {
      final GameStep step = sequence.getStep(i);
      final boolean samePlayer = Objects.equals(player, step.getPlayerId());
      final String name = step.getName();
      if (samePlayer && isCombatMoveStep(step)) {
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

  private static boolean isCombatMoveStep(final GameStep step) {
    final String name = step.getName();
    return GameStep.isCombatMoveStepName(name)
        && !GameStep.isAirborneCombatMoveStepName(name)
        && !step.isNonCombat();
  }

  public static boolean isInCombatMovePurchaseStep(final GameData data) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      return isCombatMovePurchaseStep(data.getSequence().getStep());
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
      final int combatMoveIndex = findCombatMoveAfter(sequence, current);
      return combatMoveIndex != -1 && hasCombatMovePurchaseAfter(sequence, combatMoveIndex);
    }
  }

  /**
   * Saving from history at an added step that has since been removed resumes at that player's
   * combat move instead, rather than at the first step of the game.
   */
  public static Optional<GameStep> findStepToResumeInstead(
      final GameSequence sequence, final String stepName, @Nullable final GamePlayer player) {
    if (!stepName.endsWith(STEP_NAME_SUFFIX)
        || sequence.getSteps().stream().anyMatch(step -> step.getName().equals(stepName))) {
      return Optional.empty();
    }
    return sequence.getSteps().stream()
        .filter(step -> Objects.equals(player, step.getPlayerId()) && isCombatMoveStep(step))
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
      if (!player.equals(currentStep.getPlayerId())
          || !isCombatMoveStep(currentStep)
          || !hasCombatMovePurchaseAfter(sequence, current)) {
        return Optional.empty();
      }
      return sequence.getStep(current + 1).getDelegate() instanceof PurchaseDelegate delegate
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
      final int next = sequence.getStepIndex() + 1;
      if (next >= sequence.size()) {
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
