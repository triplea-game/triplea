package games.strategy.net;

import games.strategy.engine.framework.system.SystemProperties;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import org.triplea.java.IpAddressParser;

/** Class to hold information about a packet destination or source. */
@ToString
@Getter(onMethod_ = {@Override})
@AllArgsConstructor
@EqualsAndHashCode(exclude = "name")
public class Node implements INode {
  public static final INode NULL_NODE = new Node("NULL", getLocalHost(), -1);
  private static final long serialVersionUID = -2908980662926959943L;

  private final String name;
  private final InetAddress address;
  private final int port;

  public Node(final String name, final InetSocketAddress address) {
    // Note: we use `InetSocketAddress.getHostString()` and not `InetSocketAddress.getAddress()`.
    // `InetSocketAddress.getAddress()` returns null when we are using an unresolved IP address.
    this(name, IpAddressParser.fromString(address.getHostString()), address.getPort());
  }

  /**
   * Returns the localhost InetAddress, or the loopback address if this machine's host name does not
   * resolve.
   */
  static InetAddress getLocalHost() {
    try {
      // On Mac, InetAddress.getLocalHost() can be extremely slow (30 seconds)
      // due to a bug in macOS Sierra and higher. Use a work around to avoid
      // this. See: https://thoeni.io/post/macos-sierra-java/
      return SystemProperties.isMac()
          ? InetAddress.getByName("localhost")
          : InetAddress.getLocalHost();
    } catch (final UnknownHostException e) {
      return InetAddress.getLoopbackAddress();
    }
  }

  @Override
  public int compareTo(final INode o) {
    if (o == null) {
      return -1;
    }
    return this.name.compareToIgnoreCase(o.getName());
  }

  @Override
  public InetSocketAddress getSocketAddress() {
    return new InetSocketAddress(address, port);
  }
}
