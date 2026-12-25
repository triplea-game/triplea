# Game-Relay-Server

Passes network game traffic between a game's host and its clients, which all
connect to the relay as websocket clients. Messages reach only the members of
the same game.

The relay is launched by the game host when hosting with the websocket transport
setting turned on. It can also be launched standalone (`RelayServerMain`).
