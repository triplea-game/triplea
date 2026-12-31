package games.strategy.triplea.delegate;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameSequence;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.triplea.Properties;
import games.strategy.triplea.attachments.AbstractConditionsAttachment;
import games.strategy.triplea.attachments.AbstractTriggerAttachment;
import games.strategy.triplea.attachments.AbstractUserActionAttachment;
import games.strategy.triplea.attachments.PoliticalActionAttachment;
import games.strategy.triplea.attachments.TriggerAttachment;
import games.strategy.triplea.attachments.UserActionAttachment;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.triplea.util.Tuple;

/**
 * Looks for reasons why buying units during combat move, or non-combat move, can be a different
 * choice in a game: something between a purchase and the end of the move after it that rolls dice,
 * asks another player, or changes what can be bought. If the purchase is right after the move
 * instead, something between the end of the move and the purchase.
 */
@UtilityClass
public class CombatMovePurchaseCheck {
  static final String UNKNOWN_STEP = "there is a step TripleA can't check";
  private static final String MINOR = "minor";

  private static final Map<String, Predicate<TriggerAttachment>> CHANGES_THAT_MATTER =
      Map.of(
          "money can change", TriggerAttachment.resourceMatch(),
          "what you can buy can change",
              TriggerAttachment.prodMatch().or(TriggerAttachment.prodFrontierEditMatch()),
          "technology can be gained", TriggerAttachment.techMatch(),
          "units can be added or removed",
              TriggerAttachment.placeMatch()
                  .or(TriggerAttachment.removeUnitsMatch())
                  .or(TriggerAttachment.purchaseMatch()),
          "territories can change owner", TriggerAttachment.changeOwnershipMatch());

  /** Properties that triggers change without affecting what a player would buy, or where. */
  private static final Set<String> HARMLESS_PROPERTIES =
      Set.of(
          "captureUnitOnEnteringBy",
          "kamikazeZone",
          "movementRestrictionTerritories",
          "movementRestrictionType",
          "switch");

  private static final Set<String> PROPERTIES_ABOUT_INCOME =
      Set.of(
          "blockadeZone",
          "convoyAttached",
          "convoyRoute",
          "production",
          "productionPerXTerritories");

  /** Empty if buying during the move is the same choice as buying in the purchase step. */
  public static Set<String> findReasonsAgainst(final GameData data) {
    final Set<String> reasons = findReasonsWhenBuyingFirst(data);
    reasons.addAll(findReasonsWhenMovingFirst(data));
    return reasons;
  }

  static Set<String> findReasonsWhenBuyingFirst(final GameData data) {
    return withoutMinor(findAllWhenBuyingFirst(data));
  }

  static Set<String> findReasonsWhenMovingFirst(final GameData data) {
    return withoutMinor(findAllWhenMovingFirst(data));
  }

  private static Set<String> withoutMinor(final Set<String> reasons) {
    return reasons.stream()
        .filter(found -> !found.endsWith(MINOR))
        .collect(Collectors.toCollection(TreeSet::new));
  }

  /**
   * True if a player who buys during the move can still see or do more than one who buys before it,
   * such as losing planes to AA fire, but too little to be a reason against it.
   */
  static boolean showsMinorInformation(final GameData data) {
    return (CombatMovePurchase.hasPurchaseBeforeMove(data.getSequence())
            && (canAaFireDuringMoves(data) || Properties.getUseFuelCost(data.getProperties())))
        || Stream.concat(
                findAllWhenBuyingFirst(data).stream(), findAllWhenMovingFirst(data).stream())
            .anyMatch(found -> found.endsWith(MINOR));
  }

  private static boolean canAaFireDuringMoves(final GameData data) {
    return (Properties.getAlwaysOnAa(data.getProperties())
            || !Properties.getAaTerritoryRestricted(data.getProperties()))
        && data.getUnitTypeList().stream()
            .anyMatch(unitType -> unitType.getUnitAttachment().isAaForFlyOverOnly());
  }

  private static Set<String> findAllWhenBuyingFirst(final GameData data) {
    final Set<String> reasons = new TreeSet<>();
    final GameSequence sequence = data.getSequence();
    for (int index = 0; index < sequence.size(); index++) {
      final int moveIndex =
          CombatMovePurchase.isNormalPurchaseStep(sequence.getStep(index))
              ? CombatMovePurchase.findMoveAfter(sequence, index)
              : -1;
      if (moveIndex != -1) {
        reasons.addAll(findReasonsBetween(data, index, moveIndex));
      }
    }
    return reasons;
  }

  private static Set<String> findAllWhenMovingFirst(final GameData data) {
    final Set<String> reasons = new TreeSet<>();
    final GameSequence sequence = data.getSequence();
    for (int index = 0; index < sequence.size(); index++) {
      final int moveIndex = CombatMovePurchase.findMoveBefore(sequence, index);
      if (moveIndex != -1) {
        reasons.addAll(findReasonsBeforePurchase(data, moveIndex, index));
      }
    }
    return reasons;
  }

  private static Set<String> findReasonsBeforePurchase(
      final GameData data, final int moveIndex, final int purchaseIndex) {
    if (!Properties.getTriggers(data.getProperties())) {
      return Set.of();
    }
    final Set<TriggerAttachment> triggers = new HashSet<>();
    for (int index = moveIndex; index <= purchaseIndex; index++) {
      final GameStep step = data.getSequence().getStep(index);
      if (index > moveIndex) {
        triggers.addAll(findTriggers(data, AbstractTriggerAttachment.BEFORE, step));
        triggers.addAll(findDefaultTriggers(step));
      }
      if (index < purchaseIndex) {
        triggers.addAll(findTriggers(data, AbstractTriggerAttachment.AFTER, step));
      }
    }
    return findReasonsInTriggers(
        data, triggers, data.getSequence().getStep(purchaseIndex).getPlayerId());
  }

  private static Set<String> findReasonsBetween(
      final GameData data, final int purchaseIndex, final int moveIndex) {
    final GameSequence sequence = data.getSequence();
    final GameStep purchase = sequence.getStep(purchaseIndex);
    final GameStep move = sequence.getStep(moveIndex);
    final Set<String> reasons = new TreeSet<>();
    final Set<TriggerAttachment> triggers =
        new HashSet<>(findTriggers(data, AbstractTriggerAttachment.AFTER, purchase));
    for (int index = purchaseIndex + 1; index < moveIndex; index++) {
      final GameStep step = sequence.getStep(index);
      reasons.addAll(findReasonsInStep(data, step, purchase.getPlayerId()));
      triggers.addAll(findTriggers(data, AbstractTriggerAttachment.BEFORE, step));
      triggers.addAll(findDefaultTriggers(step));
      triggers.addAll(findTriggers(data, AbstractTriggerAttachment.AFTER, step));
    }
    triggers.addAll(findTriggers(data, AbstractTriggerAttachment.BEFORE, move));
    triggers.addAll(findDefaultTriggers(move));
    triggers.addAll(findTriggers(data, AbstractTriggerAttachment.AFTER, move));
    if (Properties.getTriggers(data.getProperties())) {
      reasons.addAll(findReasonsInTriggers(data, triggers, purchase.getPlayerId()));
    }
    return reasons;
  }

  private static Collection<TriggerAttachment> findTriggers(
      final GameData data, final String beforeOrAfter, final GameStep step) {
    return TriggerAttachment.collectForAllTriggersMatching(
        new HashSet<>(data.getPlayerList().getPlayers()),
        AbstractTriggerAttachment.whenOrDefaultMatch(beforeOrAfter, step.getName()));
  }

  private static Collection<TriggerAttachment> findDefaultTriggers(final GameStep step) {
    final IDelegate delegate = step.getDelegate();
    final Predicate<TriggerAttachment> match =
        switch (delegate) {
          case MoveDelegate ignored when !step.isNonCombat() -> MoveDelegate.defaultTriggerMatch();
          case PoliticsDelegate ignored -> PoliticsDelegate.defaultTriggerMatch();
          case PurchaseDelegate ignored -> PurchaseDelegate.defaultTriggerMatch();
          case TechActivationDelegate ignored -> TechActivationDelegate.defaultTriggerMatch();
          default -> trigger -> false;
        };
    return TriggerAttachment.collectForAllTriggersMatching(Set.of(step.getPlayerId()), match);
  }

  private static Set<String> findReasonsInStep(
      final GameData data, final GameStep step, final GamePlayer buyer) {
    final GamePlayer player = step.getPlayerId();
    if (!buyer.isAllied(player) && !buyer.equals(player)) {
      return Set.of(step.getName() + ": an opponent can act");
    }
    return switch (step.getDelegate()) {
      case PurchaseDelegate ignored -> Set.of(step.getName() + ": " + MINOR);
      case TechnologyDelegate ignored when !Properties.getTechDevelopment(data.getProperties()) ->
          Set.of();
      case TechnologyDelegate ignored -> Set.of(step.getName() + ": technology can be rolled");
      case TechActivationDelegate ignored
          when !player.equals(buyer) || !Properties.getTechDevelopment(data.getProperties()) ->
          Set.of();
      case TechActivationDelegate ignored -> Set.of(step.getName() + ": technology can be gained");
      case PoliticsDelegate ignored -> {
        final Set<String> reasons = new TreeSet<>();
        if (Properties.getUsePolitics(data.getProperties())) {
          reasons.addAll(
              findReasonsInActions(
                  PoliticalActionAttachment.getPoliticalActionAttachments(player)));
        }
        if (canHandTerritoriesBack(data)) {
          reasons.add(step.getName() + ": territories can change owner");
        }
        yield reasons;
      }
      case UserActionDelegate ignored -> {
        final Collection<UserActionAttachment> actions =
            UserActionAttachment.getUserActionAttachments(player);
        final Set<String> reasons = findReasonsInActions(actions);
        reasons.addAll(
            findReasonsInTriggers(
                data,
                actions.stream()
                    .flatMap(action -> findActivated(data, action.getActivateTrigger()))
                    .toList(),
                buyer));
        yield reasons;
      }
      default -> Set.of(step.getName() + ": " + UNKNOWN_STEP);
    };
  }

  private static boolean canHandTerritoriesBack(final GameData data) {
    return data.getRelationshipTypeList().getAllRelationshipTypes().stream()
        .anyMatch(Matches.relationshipTypeGivesBackOriginalTerritories());
  }

  private static Set<String> findReasonsInActions(
      final Collection<? extends AbstractUserActionAttachment> actions) {
    final Set<String> reasons = new TreeSet<>();
    for (final AbstractUserActionAttachment action : actions) {
      reasons.add(action.getName() + ": " + MINOR);
      if (rollsDice(action)) {
        reasons.add(action.getName() + ": dice can be rolled");
      }
      if (!action.getActionAccept().isEmpty()) {
        reasons.add(action.getName() + ": another player can be asked to agree");
      }
      if (!action.getCostResources().allValuesEqual(0)) {
        reasons.add(action.getName() + ": resources can be spent");
      }
    }
    return reasons;
  }

  private static Set<String> findReasonsInTriggers(
      final GameData data, final Collection<TriggerAttachment> triggers, final GamePlayer buyer) {
    final Set<String> reasons = new TreeSet<>();
    for (final TriggerAttachment trigger : withActivatedTriggers(data, triggers)) {
      reasons.add(trigger.getName() + ": " + MINOR);
      if (rollsDice(trigger)) {
        reasons.add(trigger.getName() + ": dice can be rolled");
      }
      CHANGES_THAT_MATTER.forEach(
          (change, match) -> {
            if (match.test(trigger)) {
              reasons.add(trigger.getName() + ": " + change);
            }
          });
      if (TriggerAttachment.supportMatch().test(trigger) && trigger.getPlayers().contains(buyer)) {
        reasons.add(trigger.getName() + ": unit stats can change");
      }
      trigger.getUnitProperty().stream()
          .map(Tuple::getFirst)
          .filter(property -> !HARMLESS_PROPERTIES.contains(property))
          .forEach(property -> reasons.add(trigger.getName() + ": unit stats can change"));
      trigger.getChangedPropertiesExceptOfUnits().stream()
          .filter(property -> !HARMLESS_PROPERTIES.contains(property))
          .forEach(
              property ->
                  reasons.add(
                      trigger.getName()
                          + ": "
                          + (PROPERTIES_ABOUT_INCOME.contains(property)
                              ? "production can change"
                              : "various rules can change")));
    }
    return reasons;
  }

  private static Set<TriggerAttachment> withActivatedTriggers(
      final GameData data, final Collection<TriggerAttachment> triggers) {
    final Set<TriggerAttachment> found = new HashSet<>();
    final List<TriggerAttachment> toVisit = new ArrayList<>(triggers);
    while (!toVisit.isEmpty()) {
      final TriggerAttachment trigger = toVisit.removeLast();
      if (found.add(trigger)) {
        findActivated(data, trigger.getActivateTrigger()).forEach(toVisit::add);
      }
    }
    return found;
  }

  private static Stream<TriggerAttachment> findActivated(
      final GameData data, final List<Tuple<String, String>> activateTrigger) {
    return activateTrigger.stream()
        .map(Tuple::getFirst)
        .flatMap(
            name ->
                data.getPlayerList().getPlayers().stream()
                    .map(player -> player.getAttachment(name)))
        .filter(TriggerAttachment.class::isInstance)
        .map(TriggerAttachment.class::cast);
  }

  private static boolean rollsDice(final AbstractConditionsAttachment attachment) {
    return attachment.getChanceToHit() < attachment.getChanceDiceSides()
        || attachment.getChanceDecrementOnSuccess() > 0;
  }
}
