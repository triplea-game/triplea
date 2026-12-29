package games.strategy.triplea.ui.panels.map;

import games.strategy.engine.data.Territory;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import lombok.Builder;
import lombok.Getter;
import lombok.Singular;

/** Something the battle waits for a player to decide on its card. */
@Builder
public final class BattleQuestion {
  /** Each kind has its own place on the card for the whole battle. */
  public enum AnswerKind {
    /** Suggested, and also given while the player fights to the end. */
    MAIN,
    FIGHT_TO_THE_END,
    LEAVE
  }

  public record Answer(String label, AnswerKind kind, Runnable action) {}

  /** The side that decides; null when it only takes a click to go on. */
  @Getter private final @Nullable Side side;

  /** Null when the picked losses say it all. */
  private final @Nullable String text;

  private final @Nullable LossSelection losses;

  /** Where the units can retreat to. */
  @Builder.Default @Getter private final List<Territory> destinations = List.of();

  private @Nullable Territory destination;

  /** Whether a player who fights to the end is still asked. */
  @Getter private final boolean alwaysAsked;

  @Singular @Getter private final List<Answer> answers;

  Optional<String> getText() {
    return Optional.ofNullable(text);
  }

  public Optional<LossSelection> getLosses() {
    return Optional.ofNullable(losses);
  }

  public Optional<Territory> getDestination() {
    return Optional.ofNullable(destination);
  }

  public void setDestination(final Territory destination) {
    this.destination = destination;
  }

  boolean canAnswer() {
    return losses == null || losses.isComplete();
  }

  boolean canLeave() {
    return answers.stream().anyMatch(answer -> answer.kind() == AnswerKind.LEAVE);
  }

  public Answer getSuggestedAnswer() {
    return getAnswer(AnswerKind.MAIN);
  }

  public Answer getAnswer(final AnswerKind kind) {
    return answers.stream().filter(answer -> answer.kind() == kind).findFirst().orElseThrow();
  }
}
