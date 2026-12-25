package games.strategy.net.websocket.transport;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Constants the host and its clients must agree on to meet on the relay. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class WebsocketTransport {

  /** Every host runs its own relay, which carries one game, so all games can share an id. */
  public static final String GAME_ID = "triplea-game";
}
