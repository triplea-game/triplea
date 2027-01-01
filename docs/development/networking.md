# Messages between the nodes of a game

The host and the other players' computers (nodes) tell and ask each other things while a game is set
up and played: chat lines, moves, questions to a player, changes of the game.

A message is a small class that implements `GameMessage`. `IChatChannel` and `IChatController` hold
examples.

```java
@AllArgsConstructor
class SlapMessage implements GameMessage {
  public static final GameMessageType<SlapMessage> TYPE =
      GameMessageType.of("chat.slap", SenderRule.ANYONE, SlapMessage.class);

  private final UserName userName;
}
```

- **Label**: a short fixed name, `<area>.<message>`, that says which message it is. The class can be
  renamed and moved, the label can't. `WireMessageLabelsTest` checks that labels are unique.
- **Sender rule**: who may send it, see `SenderRule`. In a relay game, `SenderCheck` refuses a message
  from anyone else. A delegate then hears a player on another node only during the step of that player,
  so a window must wait for its last request before it ends the step. What a player sends is limited to
  a million characters, and to 10,000 if it goes to everyone.
- **Handler**: what the receiver does with it. The interface of the endpoint registers one for each of
  its messages, in `registerHandlers`. A request that has nothing to answer is registered with
  `registerAction`.
- **Sending**: `Messengers.sendChannelMessage` broadcasts, `invokeRemoteMessage` sends a request and
  waits for its reply, and `sendRemoteMessage` sends one without waiting. A player's computer asks the
  host only; the host names the node that it asks.

## How a message travels

All nodes of a game use the same kind of connection, and that decides in which form a message is sent.
`IMessenger.newGameMessenger` returns the `GameMessenger` for it:

- **Sockets**, `RemoteCallMessenger`: as the remote call that the message stands for, which players with
  older releases understand. The handler makes that call on the sender's node, with a proxy as the
  endpoint. So a node registers the handlers of what it sends, too.
- **Websocket relay**, `JsonMessenger`: as JSON, inside a frame that says where it goes, see
  `MessageFrames`. A whole game, eg: for an observer who joins, is a text save. So everyone needs the
  same version of the map, and a game that can't be saved as text can't be played over a relay. A bot
  hosts over sockets only, so the save and the game options that it exchanges with a player don't exist
  here. If players join with passes, `SignedRelaySession` signs that JSON as it is sent, and checks it
  before it is read, see "Signed messages" in the
  [relay's AGENTS.md](../../game-app/game-relay-server/AGENTS.md#signed-messages).

### What only sockets need

It can go in one step, once no game uses sockets any more:

- `RemoteCallMessenger` and what it alone uses: `UnifiedMessenger`, `UnifiedMessengerHub`,
  `InvocationInProgress`, `RemoteMessenger` and `ChannelMessenger` with their interfaces,
  `UnifiedInvocationHandler`, `RemoteInterfaceHelper`, and `RemoteActionCode` with its numbers and
  `required-op-codes.csv`.
- The classes that are sent as Java objects: `RemoteMethodCall`, `RemoteMethodCallResults`, `Invoke`,
  `InvocationResults` and the frames in `engine.message` and `engine.message.unifiedmessenger`. Those in
  `engine.message.json` have the same names and stay.
- `ServerMessenger` and `ClientMessenger` with the package `games.strategy.net.nio`, `MessageHeader`, and
  `IObjectStreamFactory` with its two implementations.

`EndPoint` and `TypedMessageRegistry` are for both. Older releases know the classes that are sent by
their names and packages, so these can't be moved before.

## What a message holds

Texts, numbers, flags, and lists, maps or small classes of those. `WirePlainDataTest` fails for anything
else, eg: a `Unit` or an enum. An enum goes by its name.

A text that a player wrote is cut to a sensible length when the receiver reads it, eg: `ChatMessage`.

## Adding a message

Each message has an example in `game-app/game-core/src/test/resources/wire-compatibility/`:

1. Add `fixtures/<Interface>-<Message>.json`, with the label as `type` and the JSON of the message as
   `payload`. Give every field a value, and fields of the same type different ones, or the tests can't
   tell them apart.
2. Unless it is a reply, add a line to `calls.txt`: the label, who may send it, and the call that the
   receiver makes for the example. `MessageHandlersTest` compares.
3. Run `./gradlew :game-core:test --tests "games.strategy.engine.message.*Test"`.

## Changing a message

Players with different releases play together over a relay, and a change must not break that. `WireCompatibilityFixtureTest` reads and writes each example and fails if anything of it is
lost.

- Add a field freely. An older node leaves it out and ignores it, so the code must cope with the default
  (`null`, `0`, `false`).
- Don't remove, rename or retype a field, or use it for something else, and don't change a label.
- If that isn't enough, add a new message with a label of its own, and keep the old one until no player
  can send it any more.
- If older releases can't play along even so, raise `MessageFrames.VERSION`. Their players then read that
  they must update, instead of joining a relay game.

Over sockets the remote calls must stay as they are, too: no other number in `@RemoteActionCode`, and no
other parameters. `RemoteActionCodeTest` compares the numbers.
