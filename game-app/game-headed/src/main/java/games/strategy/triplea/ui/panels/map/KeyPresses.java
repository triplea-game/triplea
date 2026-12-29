package games.strategy.triplea.ui.panels.map;

import java.awt.event.KeyEvent;
import java.util.HashSet;
import java.util.Set;
import java.util.function.LongSupplier;

/** Tells a new press of a key from one that only repeats because the key is still down. */
final class KeyPresses {
  // longer than it takes for a key to start repeating, which was down when a popup or dialog closed
  static final int WAIT_AFTER_FOCUS_MS = 700;

  private final LongSupplier clock;
  private final Set<Integer> down = new HashSet<>();
  private long focusedSince = Long.MIN_VALUE / 2;

  KeyPresses(final LongSupplier clock) {
    this.clock = clock;
  }

  /** Has to be called for every press. */
  boolean isNew(final KeyEvent e) {
    return down.add(e.getKeyCode()) && clock.getAsLong() >= focusedSince + WAIT_AFTER_FOCUS_MS;
  }

  void released(final KeyEvent e) {
    down.remove(e.getKeyCode());
  }

  void focusGained() {
    focusedSince = clock.getAsLong();
  }

  void focusLost() {
    down.clear();
  }
}
