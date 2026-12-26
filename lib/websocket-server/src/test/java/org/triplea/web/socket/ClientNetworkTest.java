package org.triplea.web.socket;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.net.InetAddresses;
import java.net.InetAddress;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ClientNetworkTest {
  private static InetAddress network(final String address) {
    return ClientNetwork.of(InetAddresses.forString(address));
  }

  @Test
  @DisplayName("IPv6 addresses in one /64 are one client, others are not")
  void ipv6() {
    assertThat(network("2001:db8:1:2:3:4:5:6")).isEqualTo(network("2001:db8:1:2::1"));
    assertThat(network("2001:db8:1:2::1")).isNotEqualTo(network("2001:db8:1:3::1"));
  }

  @Test
  @DisplayName("Each IPv4 address is a client, also when it is written as an IPv6 address")
  void ipv4() {
    assertThat(network("192.0.2.1")).isNotEqualTo(network("192.0.2.2"));
    assertThat(network("::ffff:192.0.2.1")).isEqualTo(network("192.0.2.1"));
  }
}
