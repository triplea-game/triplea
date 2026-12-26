# game-relay-server

A WebSocket relay that carries game traffic between a host and its clients, all
of which connect out to it. One relay can carry many games, told apart by game
id. It routes on message headers and never reads the game payload.

Used by the websocket transport in game-core
(`games.strategy.net.websocket.transport`), behind the
`ClientSetting.useWebsocketTransport` setting, which is off by default. The host
runs the relay in its own process, on the port it hosts on.

A relay can also run as a public server that unrelated games share. It then has
the lobby's public keys and admits only players with a pass from the lobby (see
"Joining"), and registers itself with the lobby (see "Relay server"). It needs no
database. The lobby window does not use passes yet.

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
- `RelayServerMain` — runs a relay as its own process, with `RelayServerSettings`
  from the environment (see README.md) and a `LobbyLink`. A player's in-process relay
  uses none of the three.
- `relay.GameRelayRouter` — the rules for joining and routing; no network code.
- `relay.JoinProof` — how a player proves to own a pass; for client and relay.
- `relay.GameRelayEnvelope` — the routing frame
  `{gameId, to, from, type, payload}`.
- `relay.RelayControl` — payloads of the messages the relay itself reads or
  writes.

## Protocol

| Type | Direction | Meaning |
|------|-----------|---------|
| `JOIN` | client → relay | Join a game, by game id and name or by pass |
| `CHALLENGE` | relay → joiner | Random text to sign. Only with passes |
| `PROOF` | joiner → relay | The signed challenge. Only with passes |
| `WELCOME` | relay → joiner | Its node id, whether it is host, and the members in join order (host first), with their passes |
| `MEMBER_JOINED`, `MEMBER_LEFT` | relay → others | Membership changes; a new member comes with its pass |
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

### Joining

Without lobby keys (direct and LAN games), anyone may join any game under any free
name, and the first to join a game is its host.

With lobby keys, a client sends a `JoinPass` (in `lobby-client-data`): game id,
player name, host or not, the player's public key and an expiry, signed by the
lobby. The relay takes all of these from the pass and ignores what the client
says. The client then signs a challenge with its private key, so a copied pass is
of no use.
- A pass works any number of times until it expires, so that a player who drops can
  rejoin. The new connection replaces an old one with the same name and key; a host who
  rejoins ends the old game and starts anew. Somebody with the name of a member, but
  another key, is refused: the lobby lets anyone use a name that has no account. So a
  player who rejoins from another computer has to wait until the relay notices that the
  old connection is lost, for two and a half minutes at most.
- A player who arrives before the host is refused.
- Members get each other's passes, so `SignedRelaySession` in game-core checks who the
  others are and who hosts, rather than trust the relay. A client leaves if a pass is
  missing, not signed by the lobby or for another game, or if there are two hosts.
  Use `verify`, not `verifyForJoining`: a member's pass may have expired since it
  joined.
- When the host removes or bans a guest, it takes nothing more from the guest, whether the
  relay disconnects the guest or not. It remembers the key of a banned guest.

### Bans

A host's ban applies to its game id and lasts until the relay stops.

A ban by the lobby applies to all games, for ten minutes. The lobby issues no pass to a
player it banned, so the relay's own ban only has to outlast the passes from before it,
which work for five minutes. The lobby does not tell when it lifts a ban, so a longer one
here could outlast the lobby's.

### Draining

After `GameRelayServer.startDraining`, the relay refuses to start a game, with or
without a pass. The games it carries go on, and players can still join them. A host
who drops can only come back until the relay notices the loss, because that ends the
game.

### Limits

`GameRelayServer` has the limits that apply to every relay: connections in total,
connections that have not joined yet, the time allowed for joining and the size of
messages before joining. With passes, the connections of one client are limited too, and
`GameRelayRouter` limits the members that one client can have in a game, the games that
one player (key) can be in, and what can wait for others from one guest. Without passes
there are none of these, because everybody at a LAN party can be behind one router.

A client is an IPv4 address or an IPv6 /64, for bans too. Behind a proxy, the relay has to
be told of it (`trustedProxies`), or the proxy counts as the client. See
`lib/websocket-server`, also for the limits on memory.

## Relay server

`LobbyLink` sends the lobby a `RelayKeepAlive` every five seconds; the lobby forgets a
relay after twenty without one. It also listens on the lobby's websocket for game
connections for `PlayerBannedMessage`. A ban that the lobby makes while that connection
is down is lost: the player gets no new pass, but stays in a game already joined.

Java ignores a second SIGTERM while it shuts down, so `RelayServerMain` handles signals
itself.

The game runs with this module on its classpath, so do not add a dependency that only the
relay server needs. For the same reason, the relay server's `logback.xml` is not in the
jar: the game has one of its own. `shadowJar` and the `Dockerfile` make the image, which
`build-headless-docker.yml` publishes.

## Not implemented

Handing a game to another host, and signed game messages. Until then, clients take the
relay's word for which member sent a message.
