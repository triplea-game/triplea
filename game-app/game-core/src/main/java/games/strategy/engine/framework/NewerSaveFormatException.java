package games.strategy.engine.framework;

import java.io.IOException;

/** The save is in a format that only a newer version of TripleA can read. */
final class NewerSaveFormatException extends IOException {
  private static final long serialVersionUID = 1L;

  NewerSaveFormatException() {
    super(
        "This save game was made with a newer version of TripleA. "
            + "Update TripleA to the latest version to open it.");
  }
}
