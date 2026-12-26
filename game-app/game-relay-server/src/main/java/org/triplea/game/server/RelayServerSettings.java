package org.triplea.game.server;

import com.google.common.base.Splitter;
import com.google.common.net.InetAddresses;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.triplea.http.client.lobby.game.relay.JoinPassVerifier;

/**
 * How {@link RelayServerMain} runs a relay, from environment variables. README.md lists them.
 *
 * @param passVerifier Empty for a relay that anyone may join.
 * @param trustedProxies The reverse proxies in front of the relay, if any.
 * @param lobby Empty for a relay that does not register with a lobby.
 * @param drainLimit How long a relay that was told to stop waits for its games to end.
 */
record RelayServerSettings(
    InetSocketAddress bindAddress,
    Optional<JoinPassVerifier> passVerifier,
    Set<InetAddress> trustedProxies,
    Optional<Lobby> lobby,
    Duration drainLimit) {

  static final String LOBBY_KEYS = "TRIPLEA_RELAY_LOBBY_PUBLIC_KEYS";
  static final String LOBBY_URI = "TRIPLEA_RELAY_LOBBY_URI";
  static final String PUBLIC_URI = "TRIPLEA_RELAY_PUBLIC_URI";
  static final String SECRET = "TRIPLEA_RELAY_SECRET";
  static final String CAPACITY = "TRIPLEA_RELAY_CAPACITY";
  static final String TRUSTED_PROXIES = "TRIPLEA_RELAY_TRUSTED_PROXIES";
  static final String DRAIN_MINUTES = "TRIPLEA_RELAY_DRAIN_MINUTES";
  static final String PORT = "TRIPLEA_RELAY_PORT";
  static final String BIND_ADDRESS = "TRIPLEA_RELAY_BIND_ADDRESS";

  /**
   * @param publicUri The websocket address at which players reach the relay.
   * @param capacity How many games the lobby may place on the relay.
   */
  record Lobby(URI lobbyUri, String publicUri, String secret, int capacity) {}

  /**
   * @throws IllegalArgumentException If a value is unusable, or missing next to others that are
   *     set. A relay that ran anyway could admit anyone, or never get a game.
   */
  static RelayServerSettings read(final Map<String, String> environment) {
    final int port = Integer.parseInt(environment.getOrDefault(PORT, "6000"));
    final boolean registers =
        Stream.of(LOBBY_URI, PUBLIC_URI, SECRET).anyMatch(environment::containsKey);
    if (registers || environment.containsKey(TRUSTED_PROXIES)) {
      required(environment, LOBBY_KEYS);
    }
    return new RelayServerSettings(
        Optional.ofNullable(environment.get(BIND_ADDRESS))
            .map(address -> new InetSocketAddress(address, port))
            .orElseGet(() -> new InetSocketAddress(port)),
        Optional.ofNullable(environment.get(LOBBY_KEYS)).map(JoinPassVerifier::parse),
        Splitter.on(',')
            .trimResults()
            .omitEmptyStrings()
            .splitToStream(environment.getOrDefault(TRUSTED_PROXIES, ""))
            .map(InetAddresses::forString)
            .collect(Collectors.toUnmodifiableSet()),
        registers ? Optional.of(readLobby(environment)) : Optional.empty(),
        Duration.ofMinutes(Integer.parseInt(environment.getOrDefault(DRAIN_MINUTES, "240"))));
  }

  private static Lobby readLobby(final Map<String, String> environment) {
    return new Lobby(
        URI.create(required(environment, LOBBY_URI)),
        required(environment, PUBLIC_URI),
        required(environment, SECRET),
        Integer.parseInt(environment.getOrDefault(CAPACITY, "100")));
  }

  private static String required(final Map<String, String> environment, final String name) {
    final String value = environment.getOrDefault(name, "").trim();
    if (value.isEmpty()) {
      throw new IllegalArgumentException(name + " is missing");
    }
    return value;
  }
}
