package games.strategy.engine.message.json;

import games.strategy.engine.framework.GameRunner;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.SenderRule;
import games.strategy.net.IMessenger;
import games.strategy.net.INode;
import games.strategy.net.IServerMessenger;
import java.util.Collection;
import lombok.RequiredArgsConstructor;

/** Decides whether another node may send a message to this one, by its {@link SenderRule}. */
@RequiredArgsConstructor
final class SenderCheck {
  private static final Runnable NOTHING = () -> {};

  /**
   * What a player may send, in characters. Enough to move 3000 units at once, each with its
   * transport. Longer messages carry a whole game, and come from the engine or the moderator.
   */
  static final int MAX_LENGTH_FROM_PLAYER = 1_000_000;

  private final IMessenger messenger;
  private volatile OpenTurn openTurn = OpenTurn.NONE;

  /** From now on, only the given player is on turn, and only until the turn is closed. */
  OpenTurn openTurn(final INode player, final Collection<RemoteName> delegates) {
    final OpenTurn turn = new OpenTurn(player, delegates);
    openTurn = turn;
    return turn;
  }

  /**
   * Admits a message if the sender may send it.
   *
   * @return What must run once the message has been handled.
   * @throws MessageRefusedException If the message must not be handled.
   */
  Runnable admit(
      final GameMessageType<?> type,
      final int length,
      final INode sender,
      final String endPointName) {
    final SenderRule rule = type.getSenderRule();
    refuseUnless(
        length <= MAX_LENGTH_FROM_PLAYER
            || rule == SenderRule.ENGINE
            || rule == SenderRule.MODERATOR,
        "Too long: " + length);
    switch (rule) {
      case ENGINE ->
          refuseUnless(sender.equals(messenger.getServerNode()), "Only the host may send this");
      case MODERATOR ->
          refuseUnless(isModerator(sender), "Only the moderator of the game may send this");
      case REPLY -> refuseUnless(false, "Nobody asked for this");
      case ON_TURN -> {
        final OpenTurn turn = openTurn;
        refuseUnless(
            turn.startCall(sender, endPointName),
            "Only the player whose step is running may send this, during the step");
        return turn::endCall;
      }
      case ANYONE -> {}
    }
    return NOTHING;
  }

  private boolean isModerator(final INode sender) {
    return messenger instanceof IServerMessenger serverMessenger
        // Every player may choose the map and the options of a bot
        && (GameRunner.headless() || serverMessenger.isModerator(sender));
  }

  private static void refuseUnless(final boolean allowed, final String reason) {
    if (!allowed) {
      throw new MessageRefusedException(reason);
    }
  }
}
