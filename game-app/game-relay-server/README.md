# Game-Relay-Server

Passes network game traffic between a game's host and its clients, which all
connect to the relay as websocket clients. Messages reach only the members of
the same game.

With the websocket transport setting turned on, the host of a direct or LAN game launches
the relay. It can also run standalone (`RelayServerMain`), as a server that many games
from the lobby share.

## Relay server

Without any settings, anyone can host and join games on the relay. With the lobby's
settings below, it registers itself with the lobby, which then places games on it, and
admits only players whom the lobby let in.

Environment variable | Default | Content
--- | --- | ---
`TRIPLEA_RELAY_LOBBY_URI` | | The lobby, eg: `https://prod.triplea-game.org`
`TRIPLEA_RELAY_PUBLIC_URI` | | The websocket address at which players reach this relay, eg: `wss://relay1.example.org/relay`. Any path will do
`TRIPLEA_RELAY_SECRET` | | The lobby's `RELAY_SECRET`
`TRIPLEA_RELAY_LOBBY_PUBLIC_KEYS` | | The lobby's `RELAY_PASS_PUBLIC_KEYS`: one or more Ed25519 public keys, separated by commas
`TRIPLEA_RELAY_CAPACITY` | 100 | How many games the lobby may place here
`TRIPLEA_RELAY_TRUSTED_PROXIES` | none | IP addresses of the reverse proxies in front of the relay, separated by commas
`TRIPLEA_RELAY_DRAIN_MINUTES` | 240 | How long to wait for games to end before stopping
`TRIPLEA_RELAY_PORT` | 6000 |
`TRIPLEA_RELAY_BIND_ADDRESS` | all |

The first four go together: the relay does not start with only some of them, except that
the public keys work alone. Trusted proxies need the public keys too.

To make the lobby's key pair:

```
openssl genpkey -algorithm ed25519 -out lobby-key.pem
openssl pkey -in lobby-key.pem -pubout -outform DER | base64 -w0
```

### Build and run

Each merge to main publishes the image `ghcr.io/triplea-game/relay:latest`. To build it yourself:

```
./gradlew :game-relay-server:shadowJar
docker build game-app/game-relay-server --tag relay
docker run --network host --env ... relay
```

### Behind nginx

TLS ends at nginx. It has to pass on the player's address, and the relay has to trust
nginx (`TRIPLEA_RELAY_TRUSTED_PROXIES`). Otherwise all players share the limits for one
address, and a ban of one bans them all. Without `--network host`, nginx reaches the
container from the address of Docker's gateway, not from `127.0.0.1`.

```
location /relay {
  proxy_pass          http://127.0.0.1:6000;
  proxy_http_version  1.1;
  proxy_set_header    Upgrade $http_upgrade;
  proxy_set_header    Connection "upgrade";
  proxy_set_header    X-Forwarded-For $remote_addr;
  # Longer than the 30 seconds between the pings of a player's client
  proxy_read_timeout  90;
}
```

### Memory

Give the relay a heap of 768 MB, which is sized for 1,000 connections and for all that they
can do to it (`JAVA_TOOL_OPTIONS=-Xmx768m`), and its container 1 GB. Run it with
`-XX:+ExitOnOutOfMemoryError`, as the image does. The option ends the process when memory
runs out. Without it, the process would stay, but might no longer carry games. Have Docker
or systemd restart it.

A third of the heap is for messages that wait for slow players, or are still arriving. With
768 MB, that is 256 MB, or 21 players who wait for a saved game of 12 MB at the same moment.
If it is not enough, the client that takes up the most is disconnected, and told why; the
relay and the other games go on. A smaller heap means only that this happens sooner, but
under about 128 MB, one large message can be too much.

A twelfth of the heap, 64 MB, is for messages that a player has not confirmed yet. The relay
sends them again if the connection breaks. If they need more, some players can't go on after a
break, and have to join again.

### Stop

Stopping a relay ends its games. At the first SIGTERM (or Ctrl-C) it therefore takes no
new games, tells the lobby so, and stops when its last game is over or after
`TRIPLEA_RELAY_DRAIN_MINUTES`. A second signal stops it at once.

`docker stop` kills the relay ten seconds after the SIGTERM, and systemd after 90. Either
give both more time than the relay needs (`docker run --stop-timeout`,
`TimeoutStopSec`), or only send the signal, with `docker kill --signal TERM`, and let
systemd start the new version once the relay has stopped.
