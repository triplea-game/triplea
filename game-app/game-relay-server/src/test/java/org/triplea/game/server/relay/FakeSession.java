package org.triplea.game.server.relay;

import com.google.common.net.InetAddresses;
import com.google.gson.Gson;
import java.net.InetAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.websocket.CloseReason;
import org.triplea.game.server.relay.RelayControl.WelcomePayload;
import org.triplea.http.client.web.socket.MessageEnvelope;
import org.triplea.web.socket.OutgoingMessage;
import org.triplea.web.socket.WebSocketSession;

/** Records what the relay sends to one connection. */
final class FakeSession implements WebSocketSession {
  private static final Gson GSON = new Gson();

  final List<GameRelayEnvelope> received = new CopyOnWriteArrayList<>();
  volatile boolean open = true;
  volatile boolean admitted = false;
  volatile boolean broken = false;
  volatile String closeReason;

  /** Called in the thread that closes the session. */
  volatile Runnable onClose = () -> {};

  /** Whether the client reads what it is sent. If not, all messages wait for it. */
  volatile boolean reads = true;

  private final String id = "session-" + System.identityHashCode(this);
  private final InetAddress address;

  FakeSession(final String address) {
    this.address = InetAddresses.forString(address);
  }

  /** Sends the relay a message, in the JSON that our game client writes. */
  void says(final GameRelayRouter router, final GameRelayEnvelope envelope) {
    router.handleMessage(this, envelope, GSON.toJson(envelope.toEnvelope()).length());
  }

  @Override
  public boolean isOpen() {
    return open;
  }

  @Override
  public InetAddress getRemoteAddress() {
    return address;
  }

  @Override
  public void close(final CloseReason reason) {
    onClose.run();
    closeReason = reason.getReasonPhrase();
    open = false;
  }

  @Override
  public void sendText(final String text) {
    received.add(GSON.fromJson(text, MessageEnvelope.class).getPayload(GameRelayEnvelope.class));
  }

  @Override
  public void send(final OutgoingMessage message, final Runnable whenGone) {
    sendText(message.toString());
    if (reads) {
      whenGone.run();
    }
  }

  @Override
  public String getId() {
    return id;
  }

  /** Ends the connection as a failure of the network does. */
  void breakConnection(final GameRelayRouter router) {
    open = false;
    broken = true;
    router.onDisconnect(this);
  }

  @Override
  public boolean isBroken() {
    return broken;
  }

  @Override
  public void admit() {
    admitted = true;
  }

  WelcomePayload welcome() {
    return GSON.fromJson(payloads(GameRelayEnvelope.TYPE_WELCOME).get(0), WelcomePayload.class);
  }

  String nodeId() {
    return welcome().nodeId();
  }

  List<String> payloads(final String type) {
    return received.stream()
        .filter(envelope -> type.equals(envelope.type()))
        .map(GameRelayEnvelope::payload)
        .toList();
  }
}
