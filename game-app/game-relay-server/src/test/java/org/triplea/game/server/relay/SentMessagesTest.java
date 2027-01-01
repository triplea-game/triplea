package org.triplea.game.server.relay;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SentMessagesTest {
  private final SentMessages<String> sent = new SentMessages<>(10);

  @Test
  @DisplayName("Whatever has not arrived can be sent again, in order")
  void missedMessages() {
    sent.add("a", 1);
    sent.add("b", 1);
    sent.add("c", 1);

    assertThat(sent.getAllAfter(0)).contains(List.of("a", "b", "c"));
    assertThat(sent.getAllAfter(2)).contains(List.of("c"));
    assertThat(sent.getAllAfter(3)).contains(List.of());
  }

  @Test
  @DisplayName("Confirmed messages make room, and the count goes on")
  void confirm() {
    sent.add("a", 6);
    sent.add("b", 4);

    sent.confirm(1);
    sent.add("c", 6);

    assertThat(sent.size()).isEqualTo(10);
    assertThat(sent.getAllAfter(1)).contains(List.of("b", "c"));
    // An old confirmation can arrive late
    sent.confirm(0);
    assertThat(sent.getAllAfter(1)).contains(List.of("b", "c"));
  }

  @Test
  @DisplayName("A count that no longer fits, or never did, gives nothing rather than a gap")
  void impossibleCounts() {
    sent.add("a", 6);
    sent.add("b", 6);

    assertThat(sent.getAllAfter(0)).as("'a' was dropped to make room").isEmpty();
    assertThat(sent.getAllAfter(1)).contains(List.of("b"));
    assertThat(sent.getAllAfter(3)).isEmpty();
    assertThat(sent.getAllAfter(-1)).isEmpty();
  }

  @Test
  @DisplayName("Confirming more than was sent does no harm")
  void confirmTooMuch() {
    sent.add("a", 1);

    sent.confirm(Long.MAX_VALUE);
    sent.add("b", 1);

    assertThat(sent.getAllAfter(1)).contains(List.of("b"));
  }

  @Test
  @DisplayName("A message larger than the limit is not kept")
  void hugeMessage() {
    sent.add("huge", 11);

    assertThat(sent.size()).isZero();
    assertThat(sent.getAllAfter(0)).isEmpty();
    assertThat(sent.getAllAfter(1)).contains(List.of());
  }
}
