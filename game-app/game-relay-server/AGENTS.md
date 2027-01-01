# game-relay-server

A WebSocket relay that carries game traffic between a host and its clients, all
of which connect out to it. One relay can carry many games, told apart by game
id. It routes on message headers and never reads the game payload.

Used by the websocket transport in game-core
(`games.strategy.net.websocket.transport`), behind the
`ClientSetting.useWebsocketTransport` setting, which is off by default. In a direct or
LAN game, the host runs the relay in its own process, on the port it hosts on.

A relay can also run as a public server that unrelated games share. It then has
the lobby's public keys and admits only players with a pass from the lobby (see
"Joining"), and registers itself with the lobby (see "Relay server"). It needs no
database. Games hosted from the lobby use such a server; see "Lobby games".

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
  `{gameId, to, from, type, payload, signature}`. The relay passes `signature` on
  without reading it; see "Signed messages".
- `relay.RelayControl` — payloads of the messages the relay itself reads or
  writes.

## Protocol

| Type | Direction | Meaning |
|------|-----------|---------|
| `JOIN` | client → relay | Join a game, by game id and name or by pass, with the version of its messages |
| `CHALLENGE` | relay → joiner | Random text to sign. Only with passes |
| `PROOF` | joiner → relay | The signed challenge. Only with passes |
| `WELCOME` | relay → joiner | Its node id, whether it is host, the members in join order (host first) with their passes, the version of the host's messages, and the `resumeToken` |
| `MEMBER_JOINED`, `MEMBER_LEFT` | relay → others | Membership changes; a new member comes with its pass |
| `GAME` | client → relay → members | Game traffic: to one member, or to all others if `to` is absent |
| `BOOT` | host → relay | Disconnect a member, optionally banning its IP from this game |
| `RECEIVED` | both ways | How many messages have arrived |
| `RESUME`, `RESUMED` | client → relay, and its answer | Go on over a new connection; see "Broken connections" |
| `MEMBER_AWAY`, `MEMBER_BACK` | relay → others | A member's connection is broken, or works again |

- Messages from one sender arrive in the order it sent them. Game state depends
  on this, so the router must not send through `WebSocketMessagingBus`, which
  starts a thread per message.
- Clients are untrusted. The relay sets `gameId` and `from` itself, forwards only
  `GAME`, and makes player names unique within a game.
- A message gets no longer when it is passed on, or a client could have the relay send,
  and others receive, many times what it sent. JSON has short and long ways to write a
  character, and Gson uses long ones for `<` and the like unless it is told not to. The
  relay disconnects a client whose message would still grow.
- A client whose messages have a lower version than those of the host is refused, with or without
  a pass. A client with a higher one sees that in the `WELCOME` and leaves. The relay only compares
  the versions, so it needs no update when they go up.
- When the host leaves, the relay disconnects the game's other members.
- A client that is refused or removed gets the reason in the close frame, which holds
  at most 123 bytes. Players see it, so write it for them.

### Broken connections

A member whose connection breaks keeps its place for a minute, the host too. `RelayLink` in
game-core connects again meanwhile, and nothing is lost or repeated.

- Broken means that neither end closed it, eg: the network failed, or the player's program
  crashed. If either end closes the connection, the member has left at once. So a client must close
  its connection when the player quits, or the others wait a minute for nothing.
- Both ends count the messages that arrive, tell the other end the count every 64 KB (`RECEIVED`), and
  keep what they have sent until then. The messages about joining and about the connection itself
  don't count, see `GameRelayEnvelope.isKept`.
- To go on, the client sends `RESUME` with its secret `resumeToken` and its count on a new connection.
  The relay answers `RESUMED` with its own count, and both send what the other end has missed. The old
  connection may still look open to the relay, which then closes it.
- The others hear of it after five seconds only (`MEMBER_AWAY`), as most breaks are shorter. The game
  shows that in the chat, and does nothing else: messages are late, but still come.
- `SignedRelaySession` doesn't notice either, as its messages still arrive once and in order. It
  relies on nothing here: a relay that left one out would be caught as before.
- The relay keeps 4 MB for each member and a twelfth of its heap for all. A member who has missed more
  can't resume, and has left the game.
- A relay that restarts knows nobody any more, so its games are over.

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
  old connection is lost and has given up its place, for three and a half minutes at most.
- A player who arrives before the host is refused.
- Members get each other's passes, so `SignedRelaySession` in game-core checks who the
  others are and who hosts, rather than trust the relay. A client leaves if a pass is
  missing, not signed by the lobby or for another game, or if there are two hosts.
  Use `verify`, not `verifyForJoining`: a member's pass may have expired since it
  joined.
- When the host removes or bans a guest, it takes nothing more from the guest, whether the
  relay disconnects the guest or not. It remembers the key of a banned guest.

### Lobby games

The lobby window (`LobbyGameLauncher` in game-headed) gets the player a pass and hands it
to the game's process. The classes for that are in game-core's
`games.strategy.engine.framework.relay`.

- `RelayPassRequester` asks the lobby for the pass: `relay-games/reserve` to host,
  `relay-games/join` to join. Nothing else does. A `PlayerKeyProof` shows the lobby that the
  player owns the key; otherwise anyone could get a pass with another player's key.
- `PlayerKeyFile` keeps the player's key pair in the user's TripleA folder, where only the
  user can read it. It is the same for all games, so that a player who comes back can be
  recognised by it; anybody can use the name of a player without a lobby account.
- `RelayGame` holds the pass, the keys and what the host needs to list the game. The game's
  process gets it on its standard input. It must not be on the command line, which other
  users of the computer can read. The player's lobby login stays in the lobby window.

What follows from it:
- The host's process joins the relay, then lists the game with `relay-games/post` and the
  key that came with the reservation (`GameToLobbyConnection.forRelayGame`). It delists
  the game when it loses the relay.
- A player who dropped out joins again from the lobby window, which gets a new pass.
- When the host is gone for good, the game goes on as a new one, without any part of the
  relay or the lobby. Each player's process works out the same next host
  (`ClientGame.findNextHost`), saves its copy of the game, tells the lobby window who it is
  (`NextHost`) and ends. The next host's lobby window hosts the copy; the others' wait until
  that game is listed, and join it with the password of the old one. Everybody takes their
  countries again. Games without a lobby window (LAN, direct) end, as before.
- The lobby checks the game's password, and takes it only with the reservation. So the
  host can't change it later, and the menus don't offer to.
- If no relay has room, the game is hosted with sockets, as with the setting off. So a
  lobby game is on a relay server or uses sockets, whatever the setting of the player who
  joins: `LobbyGame.relayed` tells which.
- With the setting off, a player sees relay games in the lobby but can't join them, and
  is told which setting it takes.

### Signed messages

With passes, clients trust the relay to deliver messages and for nothing else.
`SignedRelaySession` in game-core does this; the relay has no part in it and needs no
update when it changes. Without passes, nothing is signed.

- A message is signed with the key from the sender's pass, over that pass, the message's
  purpose, the game id, the recipient (key and connection, or "everyone"), the sender's
  connection, two counts and the payload. The pass is covered because the lobby gives
  passes with one key to several names. A connection id is a UUID that the client makes
  up when it joins, so messages from before a rejoin are not valid after it.
- `signature` is `<purpose>.<connection>.<sent to all>.<sent to recipient>.<Ed25519
  signature>`. The counts include the message itself. A message to one member states
  both, so it reveals anything before it that is missing, repeated or out of place. A
  message to everyone reveals only that about messages to everyone.
- Three purposes, all sent as type `GAME`: `hello`, to everyone on joining;
  `checkpoint`, to one member, without a payload; and `game-message`. Members answer a
  hello with a checkpoint, and get one back. Until then they take no messages from each
  other: a checkpoint is signed for the recipient's new connection, which proves that
  it is not an old one. Later checkpoints, every 30 seconds, reveal a loss that no
  further message follows.
- If neither a checkpoint nor another message to one member has come from a member for ten
  minutes, the relay is taken to hold them back. Messages to everyone do not count as a
  sign of life, because they do not tell whether the others arrive.
- A message that is not valid, or not the next one, is dropped unread, and so is
  everything after it from that sender. A guest leaves the game if the sender is the
  host. The host removes a guest (`BOOT`), as if the guest had dropped out. Guests
  among themselves only stop listening. They must not leave, because the sender may be
  at fault, and any player could then drive the others out.
- Players are identified (`INode`) by key and connection, not by the relay's node ids,
  which it could give out differently to each member.

What this does not cover: the relay can still disconnect anyone, delay messages for up
to 10 minutes, and choose the order in which messages of different senders arrive. The
host passes on what guests tell each other, such as chat, and signs it as its own. A guest
whom the host removed can still reach the other guests if the relay lets it.

### Bans

A host's ban applies to its game id and lasts until the relay stops.

A ban by the lobby applies to all games, for ten minutes. The lobby issues no pass to a
player it banned, so the relay's own ban only has to outlast the passes from before it,
which work for five minutes. The lobby does not tell when it lifts a ban, so a longer one
here could outlast the lobby's.

### Draining

After `GameRelayServer.startDraining`, the relay refuses to start a game, with or
without a pass. The games it carries go on, and players can still join them. A host
who drops has a minute to resume, like anyone; after that the game is over.

### Limits

`GameRelayServer` has the limits that apply to every relay: connections in total,
connections that have not joined yet, the time allowed for joining and the size of
messages before joining. With passes, the connections of one client are limited too, and
`GameRelayRouter` limits the members that one client can have in a game, the games that
one player (key) can be in, and what can wait for others from the guests at one address. Without passes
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
