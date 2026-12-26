package games.strategy.engine.message.wire;

import static com.google.common.base.Preconditions.checkNotNull;

import games.strategy.net.INode;
import games.strategy.net.Node;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.LinkedHashMap;
import java.util.Map;

/** A node of the network, as text and numbers. */
public record NodeData(String name, String address, int port) {
  public NodeData {
    checkNotNull(name);
    checkNotNull(address);
  }

  public static NodeData of(final INode node) {
    return new NodeData(node.getName(), withoutScope(node.getAddress()), node.getPort());
  }

  public static Map<String, NodeData> ofAll(final Map<String, INode> nodes) {
    final Map<String, NodeData> result = new LinkedHashMap<>();
    nodes.forEach((key, node) -> result.put(key, of(node)));
    return result;
  }

  public static Map<String, INode> toNodes(final Map<String, NodeData> nodes) {
    final Map<String, INode> result = new LinkedHashMap<>();
    nodes.forEach((key, node) -> result.put(key, node.toNode()));
    return result;
  }

  public INode toNode() {
    // Unlike other ways to parse an address, this never asks a name server
    return new Node(name, InetAddress.ofLiteral(address), port);
  }

  /**
   * An IPv6 address can name a network interface, eg: 'fe80::1%eth0'. That is no part of its
   * identity, and another computer can't parse the name of an interface that it doesn't have.
   */
  private static String withoutScope(final InetAddress address) {
    try {
      return InetAddress.getByAddress(address.getAddress()).getHostAddress();
    } catch (final UnknownHostException e) {
      throw new IllegalStateException("Address of a wrong length: " + address, e);
    }
  }
}
