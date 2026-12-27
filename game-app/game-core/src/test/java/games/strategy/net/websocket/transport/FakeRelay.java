package games.strategy.net.websocket.transport;

import com.google.gson.Gson;
import games.strategy.engine.message.json.MessageFrames;
import games.strategy.net.INode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import org.triplea.game.server.relay.GameRelayEnvelope;
import org.triplea.game.server.relay.RelayControl.BootPayload;
import org.triplea.game.server.relay.RelayControl.MemberInfo;
import org.triplea.game.server.relay.RelayControl.MemberLeftPayload;
import org.triplea.game.server.relay.RelayControl.WelcomePayload;

/**
 * Passes messages between {@link SignedRelaySession}s on the calling thread, as the relay does. To
 * make it dishonest, a test tells it to hold a player's messages, and hands the player others.
 */
final class FakeRelay {
  private static final Gson GSON = new Gson();

  /** Whether the relay leaves players connected whom the host removes. */
  boolean ignoresBoot = false;

  /** The time for all players, which only passes when a test says so. */
  private final AtomicLong nanoTime = new AtomicLong();

  /** For players who join from now on. The default is too long for any test. */
  Duration checkpointInterval = Duration.ofDays(1);

  private final Map<String, Player> players = new LinkedHashMap<>();

  /** Added to by the timers of players too. */
  private final Queue<Runnable> deliveries = new ConcurrentLinkedQueue<>();

  /** A player's session, and all that it reported. */
  final class Player implements SignedRelaySession.Events {
    final String nodeId = UUID.randomUUID().toString();
    final RelayCredentials credentials;
    final SignedRelaySession session;

    /** Game messages, as "sender: text". */
    final List<String> received = new ArrayList<>();

    final Map<String, INode> others = new LinkedHashMap<>();
    INode localNode;
    INode host;
    volatile String leftBecause;

    /** All that this player has sent to the relay. */
    final List<GameRelayEnvelope> sent = new CopyOnWriteArrayList<>();

    /** The messages of other members that were delivered. */
    final List<GameRelayEnvelope> delivered = new ArrayList<>();

    /** Envelopes that the relay keeps instead of delivering them, or null if it delivers. */
    List<GameRelayEnvelope> held;

    private Player(final RelayCredentials credentials) {
      this.credentials = credentials;
      session = new SignedRelaySession(credentials, this, checkpointInterval, nanoTime::get);
    }

    void send(final Player recipient, final String text) {
      session.send(recipient.nodeId, text);
      deliverAll();
    }

    void sendToAll(final String text) {
      session.send(null, text);
      deliverAll();
    }

    void sendCheckpoints() {
      session.sendCheckpoints();
      deliverAll();
    }

    /** Hands over an envelope that this player should not get, or not now. */
    void receive(final GameRelayEnvelope envelope) {
      session.onEnvelope(envelope);
      deliverAll();
    }

    List<String> otherNames() {
      return others.values().stream().map(INode::getName).toList();
    }

    @Override
    public void sendToRelay(final GameRelayEnvelope envelope) {
      sent.add(envelope);
      route(this, envelope);
    }

    @Override
    public void joined(final String nodeId, final INode node) {
      localNode = node;
    }

    @Override
    public void memberAdded(final String nodeId, final INode node) {
      others.put(nodeId, node);
    }

    @Override
    public void memberRemoved(final String nodeId) {
      others.remove(nodeId);
    }

    @Override
    public void hostFound(final INode node) {
      host = node;
    }

    @Override
    public void messageReceived(final String nodeId, final String payload) {
      received.add(others.get(nodeId).getName() + ": " + payload);
    }

    @Override
    public void mustLeave(final String reason) {
      leftBecause = reason;
    }
  }

  /** Adds a player whose passes and greetings all arrive as they should. */
  Player join(final RelayCredentials credentials) {
    final Player player = connect(credentials);
    players.values().stream()
        .filter(other -> other != player)
        .forEach(
            other ->
                deliver(
                    other,
                    control(
                        GameRelayEnvelope.TYPE_MEMBER_JOINED,
                        new MemberInfo(
                            player.nodeId,
                            credentials.getPass().playerName(),
                            credentials.getSignedPass()))));
    deliver(player, welcome(player));
    deliverAll();
    return player;
  }

  /** Adds a player whom the relay routes messages to, without telling anyone. */
  Player connect(final RelayCredentials credentials) {
    final Player player = new Player(credentials);
    players.put(player.nodeId, player);
    return player;
  }

  void letTimePass(final Duration duration) {
    nanoTime.addAndGet(duration.toNanos());
  }

  boolean isMember(final Player player) {
    return players.containsKey(player.nodeId);
  }

  void leave(final Player player) {
    players.remove(player.nodeId);
    players
        .values()
        .forEach(
            other ->
                deliver(
                    other,
                    control(
                        GameRelayEnvelope.TYPE_MEMBER_LEFT, new MemberLeftPayload(player.nodeId))));
    deliverAll();
  }

  private GameRelayEnvelope welcome(final Player player) {
    return control(
        GameRelayEnvelope.TYPE_WELCOME,
        new WelcomePayload(
            player.nodeId,
            player.credentials.getPass().host(),
            players.values().stream()
                .map(
                    member ->
                        new MemberInfo(
                            member.nodeId,
                            member.credentials.getPass().playerName(),
                            member.credentials.getSignedPass()))
                .toList(),
            MessageFrames.VERSION));
  }

  static GameRelayEnvelope control(final String type, final Object payload) {
    return new GameRelayEnvelope("game", null, null, type, GSON.toJson(payload));
  }

  private void route(final Player sender, final GameRelayEnvelope envelope) {
    switch (envelope.type()) {
      case GameRelayEnvelope.TYPE_BOOT -> {
        if (!ignoresBoot) {
          Optional.ofNullable(
                  players.get(GSON.fromJson(envelope.payload(), BootPayload.class).targetNodeId()))
              .ifPresent(this::leave);
        }
      }
      case GameRelayEnvelope.TYPE_GAME -> {
        final GameRelayEnvelope stamped =
            new GameRelayEnvelope(
                "game",
                envelope.to(),
                sender.nodeId,
                envelope.type(),
                envelope.payload(),
                envelope.signature());
        players.values().stream()
            .filter(player -> player != sender)
            .filter(player -> envelope.to() == null || envelope.to().equals(player.nodeId))
            .forEach(player -> deliver(player, stamped));
      }
      default -> throw new IllegalArgumentException(envelope.type());
    }
  }

  private void deliver(final Player player, final GameRelayEnvelope envelope) {
    deliveries.add(
        () -> {
          if (player.held != null) {
            player.held.add(envelope);
            return;
          }
          player.session.onEnvelope(envelope);
          if (GameRelayEnvelope.TYPE_GAME.equals(envelope.type())) {
            player.delivered.add(envelope);
          }
        });
  }

  private void deliverAll() {
    for (Runnable next = deliveries.poll(); next != null; next = deliveries.poll()) {
      next.run();
    }
  }
}
