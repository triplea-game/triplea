package games.strategy.triplea.settings;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One finished edit in a row of the settings window: the values to store, or why they can't be. It
 * decides what the row then says; only {@link #store()} changes a setting.
 */
public final class SettingEdit {
  /** More old values than this, eg: after turning off all sounds, are too many to read. */
  private static final int MAX_ORIGINAL_TEXTS = 4;

  private final List<EnteredValue<?>> values;
  private final Optional<String> problem;
  private final String note;
  private final boolean canUndo;

  private SettingEdit(
      final List<EnteredValue<?>> values,
      final Optional<String> problem,
      final String note,
      final boolean canUndo) {
    this.values = values;
    this.problem = problem;
    this.note = note;
    this.canUndo = canUndo;
  }

  public static SettingEdit of(final EnteredValue<?>... values) {
    return new SettingEdit(List.of(values), Optional.empty(), "", true);
  }

  /** An edit that stores nothing, and what the player has to do about it. */
  public static SettingEdit notSaved(final String reason) {
    return new SettingEdit(List.of(), Optional.of(reason), "", false);
  }

  /** The edit of a row that consists of several controls. */
  static SettingEdit combine(final Collection<SettingEdit> edits) {
    return new SettingEdit(
        edits.stream().flatMap(edit -> edit.values.stream()).toList(),
        edits.stream().flatMap(edit -> edit.problem.stream()).findFirst(),
        edits.stream()
            .map(edit -> edit.note)
            .filter(note -> !note.isBlank())
            .findFirst()
            .orElse(""),
        edits.stream().allMatch(edit -> edit.canUndo));
  }

  /** Adds a line that shows once the edit is stored. */
  SettingEdit withNote(final String newNote) {
    return new SettingEdit(values, problem, newNote, canUndo);
  }

  /** For values that are no longer good once they are replaced, eg: a revoked login token. */
  SettingEdit withoutUndo() {
    return new SettingEdit(values, problem, note, false);
  }

  /** Whether storing this edit changes any setting. */
  boolean hasChanges() {
    return findProblem().isEmpty() && !values.stream().allMatch(EnteredValue::isStored);
  }

  /** What the row says after this edit, given what it says now. Ask before {@link #store()}. */
  RowStatus statusAfter(final RowStatus current) {
    final Optional<String> reason = findProblem();
    if (reason.isPresent()) {
      return new RowStatus.NotSaved(reason.get());
    }
    if (!hasChanges() && !(current instanceof RowStatus.NotSaved)) {
      return current;
    }
    final List<EnteredValue<?>> changedValues =
        values.stream().filter(value -> !value.isOriginal()).toList();
    if (changedValues.isEmpty()) {
      return hasChanges() ? new RowStatus.Saved("", note, List.of()) : RowStatus.NONE;
    }
    return new RowStatus.Saved(describe(changedValues), note, canUndo ? values : List.of());
  }

  private static String describe(final List<EnteredValue<?>> changedValues) {
    final List<String> texts =
        changedValues.stream()
            .flatMap(value -> value.tracked().originalText().stream())
            .distinct()
            .toList();
    if (texts.size() > MAX_ORIGINAL_TEXTS) {
      return "";
    }
    return texts.stream()
        // one 'not set' says it all, and next to a real value it says nothing
        .filter(text -> texts.size() == 1 || !text.equals(TrackedSetting.notSet()))
        .collect(Collectors.joining(", "));
  }

  private Optional<String> findProblem() {
    return Stream.concat(
            problem.stream(), values.stream().flatMap(value -> value.problem().stream()))
        .findFirst();
  }

  void store() {
    values.stream().filter(value -> !value.isStored()).forEach(EnteredValue::store);
  }
}
