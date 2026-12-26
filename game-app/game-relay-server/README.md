# Game-Relay-Server

Passes network game traffic between a game's host and its clients, which all
connect to the relay as websocket clients. Messages reach only the members of
the same game.

The relay is launched by the game host when hosting with the websocket transport
setting turned on. It can also be launched standalone (`RelayServerMain`), as a
server that many games share. Set the environment variable
`TRIPLEA_RELAY_LOBBY_PUBLIC_KEYS` to admit only players whom the lobby let in. It
holds one or more Ed25519 public keys, separated by commas. To make a key pair:

```
openssl genpkey -algorithm ed25519 -out lobby-key.pem
openssl pkey -in lobby-key.pem -pubout -outform DER | base64 -w0
```
