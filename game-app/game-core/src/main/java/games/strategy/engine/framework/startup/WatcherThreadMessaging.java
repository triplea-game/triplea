package games.strategy.engine.framework.startup;

import games.strategy.engine.framework.I18n;
import lombok.extern.slf4j.Slf4j;
import org.triplea.util.ExitStatus;

/** Interface to communicate lobby watcher events to user. */
public interface WatcherThreadMessaging {
  /**
   * When a host posts a game to the lobby, the lobby will verify connectivity to the host via a
   * 'reverse connection' back to the game host. If the reverse connection fails then this method is
   * invoked. Once that happens the server game should initiate a shutdown and instruct the user
   * their host is not available on the internet and give them a link on how to set up port
   * forwarding.
   *
   * <p>For a game on a relay server, which needs no such check, this is invoked if the lobby does
   * not list the game anymore.
   */
  void handleCurrentGameHostNotReachable();

  /** Simply logs notifications */
  @Slf4j
  class HeadlessWatcherThreadMessaging implements WatcherThreadMessaging {
    @Override
    public void handleCurrentGameHostNotReachable() {
      log.error(I18n.text("setup.WatcherThreadMessaging.notReachable"));
      ExitStatus.FAILURE.exit();
    }
  }
}
