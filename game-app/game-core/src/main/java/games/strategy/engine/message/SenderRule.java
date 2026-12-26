package games.strategy.engine.message;

/**
 * Who may send a message. A rule names a role rather than a player, so it stays the same when
 * another player takes over the role.
 */
public enum SenderRule {
  /** The node that runs the game, ie: the host. */
  ENGINE,
  /** The player whose step is running, to a delegate that takes part in this step. */
  ON_TURN,
  /** Every member of the game, including observers. */
  ANYONE,
  /** The hosting player. */
  MODERATOR,
  /** The node that was asked. Such a message is only the answer to a request. */
  REPLY
}
