package games.strategy.triplea.delegate;

import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.random.IRandomStats.DiceType;
import games.strategy.triplea.attachments.AbstractUserActionAttachment;
import java.util.Optional;

/**
 * Whether the dice let a political action or a user action succeed.
 *
 * @param message what to tell about the dice, empty if the chance of the action needs none
 */
record ActionRoll(boolean success, Optional<String> message) {
  static ActionRoll roll(
      final AbstractUserActionAttachment action,
      final IDelegateBridge bridge,
      final String annotation) {
    final int hitTarget = action.getChanceToHit();
    final int diceSides = action.getChanceDiceSides();
    if (diceSides <= 0 || hitTarget >= diceSides) {
      return new ActionRoll(true, Optional.empty());
    } else if (hitTarget <= 0) {
      return new ActionRoll(false, Optional.empty());
    }
    final int rollResult =
        bridge.getRandom(diceSides, bridge.getGamePlayer(), DiceType.NONCOMBAT, annotation) + 1;
    final boolean success = rollResult <= hitTarget;
    return new ActionRoll(
        success,
        Optional.of(
            "rolling ("
                + hitTarget
                + " out of "
                + diceSides
                + ") result: "
                + rollResult
                + " = "
                + (success ? "Success!" : "Failure!")));
  }
}
