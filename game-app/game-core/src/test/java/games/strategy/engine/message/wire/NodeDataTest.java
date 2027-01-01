package games.strategy.engine.message.wire;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.Gson;
import games.strategy.net.INode;
import games.strategy.net.Node;
import java.net.Inet6Address;
import java.net.InetAddress;
import org.junit.jupiter.api.Test;

class NodeDataTest {

  @Test
  void nodeIsTheSameAfterTheTripThroughJson() throws Exception {
    final INode node = new Node("host", InetAddress.getByName("192.168.0.7"), 3300);

    final INode received = sendAsJson(node);

    assertThat(received).isEqualTo(node);
    assertThat(received.getName()).isEqualTo("host");
  }

  /** The interface has a name only on the computer that the address comes from. */
  @Test
  void networkInterfaceOfAnIpv6AddressStaysBehind() throws Exception {
    final byte[] linkLocal = InetAddress.getByName("fe80::1").getAddress();
    final INode node = new Node("host", Inet6Address.getByAddress(null, linkLocal, 7), 3300);
    assertThat(node.getAddress().getHostAddress()).endsWith("%7");

    assertThat(NodeData.of(node).address()).isEqualTo("fe80:0:0:0:0:0:0:1");
    assertThat(sendAsJson(node)).isEqualTo(node);
  }

  @Test
  void hostNameIsRefused() {
    assertThatThrownBy(() -> new NodeData("host", "localhost", 3300).toNode())
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static INode sendAsJson(final INode node) {
    final Gson gson = new Gson();
    return gson.fromJson(gson.toJson(NodeData.of(node)), NodeData.class).toNode();
  }
}
