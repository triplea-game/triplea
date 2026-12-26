package org.triplea.web.socket;

import java.nio.ByteBuffer;
import java.util.List;
import org.java_websocket.WebSocketAdapter;
import org.java_websocket.WebSocketImpl;
import org.java_websocket.drafts.Draft;

/**
 * One client's connection.
 *
 * <p>Takes any received data as proof that a connection is alive. The library accepts only a pong,
 * which a client that is sending a large message cannot send until it is done.
 */
class ServerConnection extends WebSocketImpl {
  ServerConnection(final WebSocketAdapter adapter, final List<Draft> drafts) {
    super(adapter, drafts);
  }

  @Override
  public void decode(final ByteBuffer received) {
    updateLastPong();
    super.decode(received);
  }
}
