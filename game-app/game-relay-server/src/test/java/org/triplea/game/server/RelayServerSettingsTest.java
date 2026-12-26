package org.triplea.game.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.net.InetAddresses;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.triplea.http.client.lobby.game.relay.Ed25519;

class RelayServerSettingsTest {
  private static final Map<String, String> COMPLETE =
      Map.of(
          "TRIPLEA_RELAY_LOBBY_PUBLIC_KEYS",
          Ed25519.toText(Ed25519.generateKeyPair().getPublic()),
          "TRIPLEA_RELAY_LOBBY_URI",
          "https://lobby.example.org",
          "TRIPLEA_RELAY_PUBLIC_URI",
          "wss://relay.example.org/relay",
          "TRIPLEA_RELAY_SECRET",
          "s3cret");

  private static Map<String, String> completeWith(final String name, final String value) {
    final Map<String, String> environment = new HashMap<>(COMPLETE);
    environment.put(name, value);
    return environment;
  }

  @Test
  @DisplayName("Without any settings, anyone may join the relay and it registers nowhere")
  void nothingSet() {
    final RelayServerSettings settings = RelayServerSettings.read(Map.of());

    assertThat(settings.passVerifier()).isEmpty();
    assertThat(settings.lobby()).isEmpty();
    assertThat(settings.trustedProxies()).isEmpty();
    assertThat(settings.bindAddress()).isEqualTo(new InetSocketAddress(6000));
  }

  @Test
  @DisplayName("A relay with all that it needs to register has room for 100 games by default")
  void registers() {
    final RelayServerSettings settings = RelayServerSettings.read(COMPLETE);

    assertThat(settings.passVerifier()).isPresent();
    assertThat(settings.lobby())
        .contains(
            new RelayServerSettings.Lobby(
                URI.create("https://lobby.example.org"),
                "wss://relay.example.org/relay",
                "s3cret",
                100));
    assertThat(settings.drainLimit()).isEqualTo(Duration.ofHours(4));
  }

  @Test
  @DisplayName("Several proxies can be trusted")
  void trustedProxies() {
    final RelayServerSettings settings =
        RelayServerSettings.read(completeWith("TRIPLEA_RELAY_TRUSTED_PROXIES", "127.0.0.1, ::1"));

    assertThat(settings.trustedProxies())
        .containsExactlyInAnyOrder(
            InetAddresses.forString("127.0.0.1"), InetAddresses.forString("::1"));
  }

  @Test
  @DisplayName("Trusting a proxy without requiring passes is refused")
  void trustedProxyWithoutPasses() {
    assertThatThrownBy(
            () -> RelayServerSettings.read(Map.of("TRIPLEA_RELAY_TRUSTED_PROXIES", "127.0.0.1")))
        .hasMessage("TRIPLEA_RELAY_LOBBY_PUBLIC_KEYS is missing");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "TRIPLEA_RELAY_LOBBY_PUBLIC_KEYS",
        "TRIPLEA_RELAY_LOBBY_URI",
        "TRIPLEA_RELAY_PUBLIC_URI",
        "TRIPLEA_RELAY_SECRET"
      })
  @DisplayName("A relay that is to register does not start with a setting missing or blank")
  void incomplete(final String name) {
    final Map<String, String> withoutIt = new HashMap<>(COMPLETE);
    withoutIt.remove(name);

    assertThatThrownBy(() -> RelayServerSettings.read(withoutIt)).hasMessage(name + " is missing");
    assertThatThrownBy(() -> RelayServerSettings.read(completeWith(name, " ")))
        .hasMessage(name + " is missing");
  }

  @Test
  @DisplayName("A relay behind a proxy on the same computer listens there only")
  void bindAddress() {
    final RelayServerSettings settings =
        RelayServerSettings.read(
            Map.of("TRIPLEA_RELAY_BIND_ADDRESS", "127.0.0.1", "TRIPLEA_RELAY_PORT", "6001"));

    assertThat(settings.bindAddress()).isEqualTo(new InetSocketAddress("127.0.0.1", 6001));
  }
}
