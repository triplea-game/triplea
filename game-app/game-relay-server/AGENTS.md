# game-relay-server

A WebSocket relay that carries game traffic between a host and its clients, all
of which connect out to it. One relay can carry many games, told apart by game
id. It routes on message headers and never reads the game payload.

Used by the websocket transport in game-core
(`games.strategy.net.websocket.transport`), behind the
`ClientSetting.useWebsocketTransport` setting, which is off by default. The host
runs the relay in its own process, on the port it hosts on.

## Architecture

```
GameRelayServer
  └── StandaloneWebsocketServer (extends org.java_websocket.server.WebSocketServer)
      └── GenericWebSocket
          └── WebSocketMessagingBus
              └── GameRelayRouter (membership, routing, boot and ban)
```

Main classes (`org.triplea.game.server`):
- `GameRelayServer` — `start()` waits until the relay is listening and throws if
  the port is taken; port 0 picks a free one (`getPort()`).
- `RelayServerMain` — runs a relay as its own process.
- `relay.GameRelayRouter` — the routing rules; no network code.
- `relay.GameRelayEnvelope` — the routing frame
  `{gameId, to, from, type, payload}`.
- `relay.RelayControl` — payloads of the messages the relay itself reads or
  writes.

## Protocol

| Type | Direction | Meaning |
|------|-----------|---------|
| `JOIN` | client → relay | Join a game. The first to join is its host |
| `WELCOME` | relay → joiner | Its node id, whether it is host, and the members in join order (host first) |
| `MEMBER_JOINED`, `MEMBER_LEFT` | relay → others | Membership changes |
| `GAME` | client → relay → members | Game traffic: to one member, or to all others if `to` is absent |
| `BOOT` | host → relay | Disconnect a member, optionally banning its IP from this game |

- Messages from one sender arrive in the order it sent them. Game state depends
  on this, so the router must not send through `WebSocketMessagingBus`, which
  starts a thread per message.
- Clients are untrusted. The relay sets `gameId` and `from` itself, forwards only
  `GAME`, and makes player names unique within a game.
- A message gets no longer when it is passed on, or a client could have the relay send,
  and others receive, many times what it sent. JSON has short and long ways to write a
  character, and Gson uses long ones for `<` and the like unless it is told not to. The
  relay disconnects a client whose message would still grow.
- When the host leaves, the relay disconnects the game's other members.
- A client that is refused or removed gets the reason in the close frame, which holds
  at most 123 bytes. Players see it, so write it for them.

### Bans

A host's ban applies to its game id and lasts until the relay stops.

### Limits

`GameRelayServer` has the limits: connections in total, connections that have not joined
yet, the time allowed for joining and the size of messages before joining. The number of
players from one address has no limit, because everybody at a LAN party can be behind one
router. See `lib/websocket-server` for how the limits work.

Not implemented: join authentication (anyone who can reach the relay can join), and
handing a game to another host.
