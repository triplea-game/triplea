# lib/websocket-server

WebSocket server library providing message routing, session management, and
broadcast support. Used by `game-relay-server`.

## Architecture

All classes are in `org.triplea.web.socket`. The layering is:

```
StandaloneWebsocketServer (extends org.java_websocket.server.WebSocketServer)
  ├── ConnectionAcceptor        — limits on connections, trusted proxies
  │     └── ServerConnection    — one client: LimitedDraft reads, PacedSender sends
  ├── MemoryBudget              — what all connections together keep in memory
  └── GenericWebSocket          — lifecycle dispatch + bad-message protection
        └── WebSocketMessagingBus — listener registry, send/broadcast API
              ├── MessageBroadcaster — fan-out to all sessions (parallelStream)
              ├── MessageSender      — async single-session send (new thread per message)
              └── SessionSet         — concurrent session tracking, IP-based lookup/close
```

## Key Classes

### StandaloneWebsocketServer
Thin adapter over `org.java_websocket.server.WebSocketServer`. Delegates all
lifecycle events (`onOpen`, `onClose`, `onMessage`, `onError`) to a
`GenericWebSocket`. `startAndAwaitBind()` starts it and throws if the port cannot
be opened; plain `start()` returns before that is known. Call `shutdown()` to stop
the server (handles `InterruptedException`).

A connection that sends a message over 16 MiB is closed. That is the most our
OkHttp client can send, so do not lower it.

A connection is a stranger until the application calls `WebSocketSession.admit()`: it
may send small messages only, and is closed if it is not admitted in time.
`ConnectionLimits` has the numbers. One client can have a number of connections, and a
smaller number of strangers; one more is closed without a reason, before it can become a
websocket. The numbers of all connections and of all strangers are limited too, but
there the oldest stranger is closed to make room for the new one, so that strangers
from many addresses cannot keep others out.

A client is one IPv4 address or one IPv6 /64 (`ClientNetwork`), as in the limits of
our nginx servers. Use that for every new limit or ban.

With trusted proxies, connections from those count as coming from the last address
in `X-Forwarded-For`, for limits, bans and logs alike; the header is ignored from
anyone else. The client is known only after the handshake, so the limits for one
client apply then, and not to the proxy itself. The limits for all, and the time and
the size allowed for a handshake, apply as without a proxy. A trusted proxy that sends
no address is refused, with a warning in the log.

What a client sends must not cause a log message at `warn` or above: a player who
hosts sees each of those as an error dialog. Log it with `LimitedLog`, which limits the
number and the length of lines. The library itself logs bad frames as errors, so
`game-headed`'s `logback.xml` turns two of its loggers off.

Connections survive transfers that take longer than the keep-alive timeouts. Both
ends expect a pong in time, but a pong waits behind data that is already queued,
so `PacedSender` sends in fragments, the socket's send buffer is capped, and any
received data counts as proof that a client is alive.

#### Memory

Clients must not be able to use up the server's memory, so nothing that they cause
may grow without a limit:

- `LimitedDraft` takes memory for a message as it arrives. The library would take the
  announced size up front.
- Up to 33 MiB wait for one client, which is room for two messages of the largest size.
  Beyond that, `PacedSender` disconnects the client. It also does so if the client takes
  nothing for a minute.
- `MemoryBudget` lets all connections together keep a third of Java's heap, arriving and
  waiting messages added up. Beyond that, the client that holds the most loses its
  largest connection. It gets the reason; nobody else notices.
- Handling a message takes many times its size until it is passed on. Messages over 256 KiB
  therefore wait for each other, and another third of the heap covers one of them.
- Replies to pings are left out if the client does not read them.

#### Closing

A close ends within some five seconds, whatever the client does. Messages from before it
have two seconds to leave; then the reason is sent, also in the middle of a message, and
after three more seconds the connection is cut. `ServerConnection.closeIfOverdue` does
the latter for every close, and also ends connections that send no handshake or are not
admitted in time.

### GenericWebSocket
Central lifecycle handler. Two modes of construction:

1. **Direct** — `new GenericWebSocket(messagingBus)` for use with
   `StandaloneWebsocketServer`.
2. **Static registry** — `GenericWebSocket.init(class, bus, banCheck)` +
   `getInstance(class)` to map a websocket endpoint class to its handler.
   Currently unused externally but the registry exists for JSR 356 endpoint
   support.

Handles incoming JSON with Gson, in strict mode. Malformed messages, and payloads that are
malformed or missing, increment a bad message counter per session (Caffeine cache, 30 s
TTL). When the bad message count **exceeds** `MAX_BAD_MESSAGES` (2) — i.e., after 3 bad
messages on a connection — all subsequent messages on that connection are silently dropped.
It is not counted per IP, because players behind one router share theirs.

Supports an optional `Predicate<InetAddress>` ban check; banned sessions are
disconnected on open with a `NORMAL_CLOSURE` close reason.

### WebSocketMessagingBus
The core message routing hub. Provides:

- **Typed listeners** — `addMessageListener(MessageType<T>, Consumer<WebSocketMessageContext<T>>)`
  dispatches only matching message types by comparing `messageTypeId` strings.
- **Catch-all listeners** — `addMessageListener(Consumer<MessageEnvelope>)` receives
  every inbound envelope.
- **Disconnect listeners** — `addSessionDisconnectListener(BiConsumer<..>)` fires
  when a session closes.
- **Send API** — `sendResponse(session, message)` for unicast,
  `broadcastMessage(message)` for fan-out to all tracked sessions.
- **Error handling** — `onError` logs with a UUID error-id and sends a
  `ServerErrorMessage` back to the client.

### WebSocketSession / WebSocketSessionAdapter
`WebSocketSession` is the internal session interface (`isOpen`,
`getRemoteAddress`, `close`, `sendText`, `send`, `getId`, `admit`).
`WebSocketSessionAdapter` provides two factory methods:

- `fromWebSocket(WebSocket)` — for `org.java_websocket` (standalone server).
  Generates a random UUID as the session ID. The session is cached as the
  connection's attachment, so open/message/close events share one instance.
  `sendText` and `send` queue the message on the connection's `PacedSender`; do not
  send on the `WebSocket` directly, or the message lands between another one's
  fragments. Use `send` with one `OutgoingMessage` for several sessions, which then
  share the memory.
- `fromSession(Session)` — for `javax.websocket` (JSR 356 / container-managed).
  Uses `InetExtractor` to parse the IP from session user properties.

### SessionSet
Thread-safe session store backed by `ConcurrentHashMap.newKeySet()`. Supports:
- `put` / `remove` for lifecycle tracking
- `values()` — returns only open sessions (filters closed ones)
- `getSessionsByIp` / `closeSessionsByIp` — IP-based operations for ban
  enforcement on existing connections

### MessageBroadcaster / MessageSender
`MessageBroadcaster` fans out a `MessageEnvelope` to a collection of sessions
using `parallelStream`. Requires a concurrent-safe collection to avoid
`ConcurrentModificationException`.

`MessageSender` sends to a single session by serializing the envelope to JSON
with Gson and calling `session.sendText()`. Each send runs on a **new thread**
(fire-and-forget).

### InetExtractor
Utility to parse an `InetAddress` from a JSR 356 session's user properties map.
Handles the `/127.0.0.1:port` format the websocket library produces.

## Editing Guidelines

- Messages use the envelope system in `lib/websocket-client`. See that
  module's AGENTS.md for `MessageEnvelope` / `MessageType` details.
- `MessageSender` spawns a new thread per send, so messages can overtake each
  other. Where order matters, call `WebSocketSession.sendText()` directly, as
  `GameRelayRouter` does.
- `SessionSet` relies on `ConcurrentHashMap.newKeySet()` — do not replace with
  a non-concurrent collection.
- The bad-message cache in `GenericWebSocket` is a `static` field shared across
  all instances. Its keys are session IDs, which are unique, so endpoints do not
  affect each other.
