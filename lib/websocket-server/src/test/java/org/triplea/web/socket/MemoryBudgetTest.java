package org.triplea.web.socket;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.net.InetAddresses;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MemoryBudgetTest {
  private final MemoryBudget budget = new MemoryBudget(1000);
  private final List<String> cutOff = new ArrayList<>();

  private MemoryBudget.Share share(final String name, final String address) {
    return budget.newShare(() -> InetAddresses.forString(address), () -> cutOff.add(name));
  }

  @Test
  @DisplayName("Nobody is cut off as long as there is room")
  void withinBudget() {
    share("a", "192.0.2.1").setReceived(500);
    share("b", "192.0.2.2").setReceived(500);

    assertThat(cutOff).isEmpty();
    assertThat(budget.getUsedBytes()).isEqualTo(1000);
  }

  @Test
  @DisplayName("The one who holds the most is cut off, not the one who needed the last bit")
  void largestIsCutOff() {
    share("small", "192.0.2.1").setReceived(100);
    share("large", "192.0.2.2").setReceived(800);

    share("last", "192.0.2.3").setReceived(200);

    assertThat(cutOff).containsExactly("large");
    assertThat(budget.getUsedBytes()).isEqualTo(300);
  }

  @Test
  @DisplayName("Many connections of one client count together, also across an IPv6 /64")
  void clientWithManyConnections() {
    share("honest", "192.0.2.1").setReceived(400);
    share("many 1", "2001:db8::1").setReceived(200);
    share("many 2", "2001:db8::2:2").setReceived(210);
    share("many 3", "2001:db8::3:3:3").setReceived(150);

    share("last", "192.0.2.2").setReceived(50);

    assertThat(cutOff).containsExactly("many 2");
  }

  @Test
  @DisplayName("A message that waits for several connections takes up memory once")
  void sharedMessage() {
    final OutgoingMessage message = new OutgoingMessage("x".repeat(400));
    final MemoryBudget.Share first = share("first", "192.0.2.1");
    final MemoryBudget.Share second = share("second", "192.0.2.2");
    first.hold(message);
    second.hold(message);
    assertThat(budget.getUsedBytes()).isEqualTo(message.size());

    first.release(message);
    assertThat(budget.getUsedBytes()).isEqualTo(message.size());

    second.release(message);
    assertThat(budget.getUsedBytes()).isZero();
    assertThat(cutOff).isEmpty();
  }

  @Test
  @DisplayName("Those who hold a message are cut off until it is gone")
  void sharedMessageIsTooMuch() {
    final OutgoingMessage message = new OutgoingMessage("x".repeat(700));
    final MemoryBudget.Share[] shares = new MemoryBudget.Share[2];
    for (final int i : new int[] {0, 1}) {
      shares[i] =
          budget.newShare(
              () -> InetAddresses.forString("192.0.2." + i),
              () -> {
                cutOff.add("holder " + i);
                shares[i].release(message);
              });
      shares[i].hold(message);
    }

    share("new", "192.0.2.3").setReceived(200);

    assertThat(cutOff).containsExactlyInAnyOrder("holder 0", "holder 1");
    assertThat(budget.getUsedBytes()).isEqualTo(200);
  }

  @Test
  @DisplayName("A closed connection holds nothing, and gets nothing more")
  void closed() {
    final MemoryBudget.Share share = share("a", "192.0.2.1");
    share.setReceived(500);

    share.close();
    assertThat(budget.getUsedBytes()).isZero();

    share.setReceived(5000);
    assertThat(budget.getUsedBytes()).isZero();
    assertThat(cutOff).isEmpty();
  }
}
