package games.strategy.engine.message.json;

import games.strategy.engine.message.RemoteName;
import games.strategy.net.INode;
import java.util.Collection;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/**
 * The time during which a player on another node may call the delegates of a step: from before the
 * player is asked to play the step until the player is done with it.
 */
public final class OpenTurn {
  /** Allows nothing, eg: before the first step of a player on another node. */
  public static final OpenTurn NONE = new OpenTurn(null, Set.of());

  private final INode player;
  private final Set<String> delegates;
  private boolean closed = false;
  private int runningCalls = 0;

  OpenTurn(final INode player, final Collection<RemoteName> delegates) {
    this.player = player;
    this.delegates =
        delegates.stream().map(RemoteName::getName).collect(Collectors.toUnmodifiableSet());
  }

  /**
   * Returns whether the call is allowed. If so, {@link #endCall()} must follow when it has been
   * handled.
   */
  synchronized boolean startCall(final INode sender, final String endPointName) {
    if (closed || !sender.equals(player) || !delegates.contains(endPointName)) {
      return false;
    }
    runningCalls++;
    return true;
  }

  synchronized void endCall() {
    runningCalls--;
    notifyAll();
  }

  /** Allows no further calls. Those that were allowed go on. */
  public synchronized void close() {
    closed = true;
  }

  /**
   * Waits until every call that was allowed has been handled, so that none of them changes the game
   * in the next step.
   *
   * @param giveUp Ends the wait if it returns true, eg: because the game is over.
   */
  public synchronized void awaitRunningCalls(final BooleanSupplier giveUp) {
    while (runningCalls > 0 && !giveUp.getAsBoolean()) {
      try {
        wait(100);
      } catch (final InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
    }
  }
}
