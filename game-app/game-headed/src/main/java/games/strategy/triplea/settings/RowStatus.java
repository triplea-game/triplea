package games.strategy.triplea.settings;

import games.strategy.engine.framework.I18n;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** What a row of the settings window says about the last edit made in it. */
sealed interface RowStatus {
  RowStatus NONE = new None();

  /** The lines to show; empty if there is nothing to say. */
  String text();

  /** The values that Undo restores; empty if there is nothing to undo. */
  default List<EnteredValue<?>> undoable() {
    return List.of();
  }

  /** The row holds what it held when the window opened. */
  record None() implements RowStatus {
    @Override
    public String text() {
      return "";
    }
  }

  /** The row's values are not stored, and why. */
  record NotSaved(String reason) implements RowStatus {
    @Override
    public String text() {
      return reason;
    }
  }

  /**
   * The row's values are stored.
   *
   * @param was The values before; blank if they are the same again, must stay hidden or are too
   *     many to list.
   * @param note What else the player has to know or do, or blank.
   */
  record Saved(String was, String note, List<EnteredValue<?>> undoable) implements RowStatus {
    @Override
    public String text() {
      final String saved =
          was.isBlank()
              ? I18n.text("settings.RowStatus.saved")
              : I18n.text("settings.RowStatus.savedWas", was);
      return Stream.of(saved, note)
          .filter(line -> !line.isBlank())
          .collect(Collectors.joining("\n"));
    }
  }
}
