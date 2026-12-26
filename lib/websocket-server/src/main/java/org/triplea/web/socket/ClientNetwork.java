package org.triplea.web.socket;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import lombok.experimental.UtilityClass;

/**
 * Tells which addresses count as one client, for limits and bans. That is the address itself with
 * IPv4. With IPv6 it is a /64, because one client usually has all addresses in one.
 */
@UtilityClass
public class ClientNetwork {
  /** Returns the same for each address of a client: with IPv6, the first one of its /64. */
  public static InetAddress of(final InetAddress address) {
    if (!(address instanceof Inet6Address)) {
      return address;
    }
    final byte[] bytes = address.getAddress();
    Arrays.fill(bytes, 8, 16, (byte) 0);
    try {
      return InetAddress.getByAddress(bytes);
    } catch (final UnknownHostException e) {
      throw new IllegalStateException("Only for a wrong number of bytes", e);
    }
  }
}
