package games.strategy.net.websocket.transport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Named.named;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.google.common.base.Strings;
import games.strategy.engine.message.json.MessageFrames;
import games.strategy.net.websocket.transport.FakeRelay.Player;
import games.strategy.net.websocket.transport.MessageSignature.Purpose;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.triplea.game.server.relay.GameRelayEnvelope;
import org.triplea.game.server.relay.RelayControl.MemberInfo;
import org.triplea.game.server.relay.RelayControl.MemberPayload;
import org.triplea.game.server.relay.RelayControl.WelcomePayload;

/**
 * What members of a game accept from a relay, honest or not. Without a network, so that a test can
 * hand a member exactly what it wants to.
 */
class SignedRelaySessionTest {
  private static final String HOST_BROKEN =
      "The connection to the host is broken: a message was lost or changed on its way";
  private static final String UNTRUSTED = "The game server cannot be trusted: ";
  private static final String NO_PASS =
      UNTRUSTED + "it let in a player without a pass from the lobby for this game";

  private final FakeLobby lobby = new FakeLobby();
  private final FakeRelay relay = new FakeRelay();

  @Test
  @DisplayName("Messages to one member and to everyone arrive, in order and with their sender")
  void messagesArrive() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));
    final Player bob = relay.join(lobby.guestPass("game", "bob"));

    host.send(ann, "one");
    host.sendToAll("two");
    bob.send(ann, "three");
    host.send(ann, "four");
    ann.sendToAll("five");

    assertThat(ann.received).containsExactly("host: one", "host: two", "bob: three", "host: four");
    assertThat(bob.received).containsExactly("host: two", "ann: five");
    assertThat(host.received).containsExactly("ann: five");
  }

  @Test
  @DisplayName("Everyone finds the other members and the host, and they are the same for all")
  void membersMeet() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));
    final Player bob = relay.join(lobby.guestPass("game", "bob"));

    assertThat(host.others.values()).containsExactly(ann.localNode, bob.localNode);
    assertThat(ann.others.values()).containsExactly(host.localNode, bob.localNode);
    assertThat(bob.others.values()).containsExactly(host.localNode, ann.localNode);
    assertThat(host.host).isEqualTo(host.localNode);
    assertThat(ann.host).isEqualTo(host.localNode);
    assertThat(bob.host).isEqualTo(host.localNode);
  }

  @Test
  @DisplayName("The host is the one the lobby named, whatever the relay says")
  void relayDoesNotDecideWhoHosts() {
    final RelayCredentials hostPass = lobby.hostPass("game", "host");
    final RelayCredentials annPass = lobby.guestPass("game", "ann");
    final Player host = relay.join(hostPass);
    final Player ann = relay.connect(annPass);

    // Ann is called the host, comes first, and has the host's name.
    host.receive(memberJoined(ann.nodeId, "host", annPass.getSignedPass()));
    ann.receive(
        welcome(
            ann.nodeId,
            true,
            new MemberInfo(ann.nodeId, "host", annPass.getSignedPass()),
            new MemberInfo(host.nodeId, "ann", hostPass.getSignedPass())));

    assertThat(ann.host).isEqualTo(host.localNode);
    assertThat(ann.otherNames()).containsExactly("host");
    assertThat(host.host).isEqualTo(host.localNode);
    assertThat(host.otherNames()).containsExactly("ann");
  }

  @Test
  @DisplayName("A guest leaves if the relay lists a member without a valid pass")
  void welcomeWithInvalidPass() {
    final RelayCredentials annPass = lobby.guestPass("game", "ann");
    final List<String> invalidPasses = new ArrayList<>();
    invalidPasses.add(null);
    invalidPasses.add("no pass");
    invalidPasses.add(new FakeLobby().hostPass("game", "host").getSignedPass());
    invalidPasses.add(lobby.hostPass("other game", "host").getSignedPass());

    for (final String invalidPass : invalidPasses) {
      final Player ann = relay.connect(annPass);
      ann.receive(
          welcome(
              ann.nodeId,
              false,
              new MemberInfo("host-id", "host", invalidPass),
              new MemberInfo(ann.nodeId, "ann", annPass.getSignedPass())));

      assertThat(ann.leftBecause).as("pass: %s", invalidPass).isEqualTo(NO_PASS);
      assertThat(ann.localNode).isNull();
    }
  }

  @Test
  @DisplayName("Host and guests leave if the relay lets in a member without a valid pass")
  void memberJoinsWithInvalidPass() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));
    final String foreignPass = new FakeLobby().guestPass("game", "eve").getSignedPass();

    host.receive(memberJoined("eve-id", "eve", foreignPass));
    ann.receive(memberJoined("eve-id", "eve", null));

    assertThat(host.leftBecause).isEqualTo(NO_PASS);
    assertThat(ann.leftBecause).isEqualTo(NO_PASS);
  }

  @Test
  @DisplayName("After leaving, a member takes no more messages")
  void nothingArrivesAfterLeaving() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));
    ann.receive(memberJoined("eve-id", "eve", "no pass"));

    host.send(ann, "one");

    assertThat(ann.received).isEmpty();
  }

  @Test
  @DisplayName("Members leave if the relay lets in a second host, or gives a name or an ID twice")
  void contradictingMembers() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));
    final Player bob = relay.join(lobby.guestPass("game", "bob"));
    final Player carl = relay.join(lobby.guestPass("game", "carl"));
    final Player dora = relay.join(lobby.guestPass("game", "dora"));

    host.receive(memberJoined("id", "eve", lobby.hostPass("game", "eve").getSignedPass()));
    ann.receive(memberJoined("id", "eve", lobby.hostPass("game", "eve").getSignedPass()));
    bob.receive(memberJoined("id", "ann", lobby.guestPass("game", "ann").getSignedPass()));
    carl.receive(memberJoined("id", "carl", lobby.guestPass("game", "carl").getSignedPass()));
    dora.receive(memberJoined(ann.nodeId, "eve", lobby.guestPass("game", "eve").getSignedPass()));

    assertThat(host.leftBecause).isEqualTo(UNTRUSTED + "it let in a second host");
    assertThat(ann.leftBecause).isEqualTo(UNTRUSTED + "it let in a second host");
    assertThat(bob.leftBecause).isEqualTo(UNTRUSTED + "it let in two players with the same name");
    assertThat(carl.leftBecause).isEqualTo(UNTRUSTED + "it let in two players with the same name");
    assertThat(dora.leftBecause).isEqualTo(UNTRUSTED + "it gave two players the same ID");
  }

  @Test
  @DisplayName("A member leaves if the relay changes its pass, or welcomes it twice")
  void contradictingWelcome() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.connect(lobby.guestPass("game", "ann"));
    ann.receive(
        welcome(
            ann.nodeId,
            false,
            new MemberInfo(host.nodeId, "host", host.credentials.getSignedPass()),
            new MemberInfo(ann.nodeId, "ann", lobby.guestPass("game", "ann").getSignedPass())));
    host.receive(welcome(host.nodeId, true));

    assertThat(ann.leftBecause).isEqualTo(UNTRUSTED + "it changed our pass");
    assertThat(host.leftBecause).isEqualTo(UNTRUSTED + "it let us in twice");
  }

  @Test
  @DisplayName("A guest leaves if there is no host, or if the host leaves")
  void withoutHost() {
    final Player early = relay.join(lobby.guestPass("game", "early"));
    relay.leave(early);
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));
    relay.leave(host);

    assertThat(early.leftBecause).isEqualTo(UNTRUSTED + "it let us in without a host");
    assertThat(ann.leftBecause).isEqualTo("The host left the game");
  }

  @Test
  @DisplayName("A relay message that cannot be read makes a member leave")
  void unreadableRelayMessage() {
    final Player host = relay.join(lobby.hostPass("game", "host"));

    host.receive(
        new GameRelayEnvelope("game", null, null, GameRelayEnvelope.TYPE_MEMBER_JOINED, "{"));

    assertThat(host.leftBecause).isEqualTo(UNTRUSTED + "it sent a message that cannot be read");
  }

  /** The relay has everyone's pass, but only its owner can answer a hello. */
  @Test
  @DisplayName("A member that the relay made up from a genuine pass never appears")
  void copiedPassIsNotAMember() {
    final Player host = relay.join(lobby.hostPass("game", "host"));

    host.receive(memberJoined("eve-id", "eve", lobby.guestPass("game", "eve").getSignedPass()));

    assertThat(host.others).isEmpty();
    assertThat(host.leftBecause).isNull();
  }

  /**
   * The host has sent ann "one" and "two", then "three" to everyone, then "four" to ann. Each case
   * is what the relay makes of these, and what ann takes in before she notices.
   */
  @SuppressWarnings("unused")
  private static List<Arguments> dishonestDeliveries() {
    return List.of(
        delivery("one is missing", m -> List.of(m.get(1), m.get(2), m.get(3))),
        // Messages to everyone do not say what went to one member; the next one to ann does.
        delivery("two is missing", m -> List.of(m.get(0), m.get(2), m.get(3)), "one", "three"),
        delivery("three is missing", m -> List.of(m.get(0), m.get(1), m.get(3)), "one", "two"),
        delivery("one is repeated", m -> List.of(m.get(0), m.get(0)), "one"),
        delivery(
            "three is repeated",
            m -> List.of(m.get(0), m.get(1), m.get(2), m.get(2)),
            "one",
            "two",
            "three"),
        delivery("one and two are swapped", m -> List.of(m.get(1), m.get(0))),
        delivery(
            "two and three are swapped",
            m -> List.of(m.get(0), m.get(2), m.get(1)),
            "one",
            "three"),
        delivery("one is changed", m -> List.of(withPayload(m.get(0), "won"))),
        delivery("one has no payload", m -> List.of(withPayload(m.get(0), null))),
        delivery("one has the signature of two", m -> List.of(withSignature(m.get(0), m.get(1)))),
        delivery("one is not signed", m -> List.of(unsigned(m.get(0)))),
        delivery("one is passed off as to everyone", m -> List.of(withTo(m.get(0), null))),
        delivery(
            "three is passed off as to ann alone",
            m -> List.of(m.get(0), m.get(1), withTo(m.get(2), m.get(0).to())),
            "one",
            "two"),
        delivery(
            "one is passed off as the second",
            m -> List.of(m.get(0), withNumbers(m.get(0), "0.2")),
            "one"));
  }

  private static Arguments delivery(
      final String name,
      final UnaryOperator<List<GameRelayEnvelope>> change,
      final String... received) {
    return arguments(named(name, change), List.of(received));
  }

  @ParameterizedTest
  @MethodSource("dishonestDeliveries")
  @DisplayName("A guest takes nothing from the host once a message is not as it was sent")
  void dishonestRelay(
      final UnaryOperator<List<GameRelayEnvelope>> change, final List<String> received) {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));
    ann.held = new ArrayList<>();
    host.send(ann, "one");
    host.send(ann, "two");
    host.sendToAll("three");
    host.send(ann, "four");

    change.apply(ann.held).forEach(ann::receive);

    assertThat(ann.received).isEqualTo(received.stream().map(text -> "host: " + text).toList());
    assertThat(ann.leftBecause).isEqualTo(HOST_BROKEN);
  }

  @Test
  @DisplayName("A message cannot be redirected to another member")
  void redirectedMessage() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));
    final Player bob = relay.join(lobby.guestPass("game", "bob"));
    ann.held = new ArrayList<>();
    host.send(ann, "for ann");

    bob.receive(withTo(ann.held.get(0), bob.nodeId));

    assertThat(bob.received).isEmpty();
    assertThat(bob.leftBecause).isEqualTo(HOST_BROKEN);
  }

  @Test
  @DisplayName("A message cannot be passed off as another member's")
  void messageUnderAnotherName() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));
    final Player bob = relay.join(lobby.guestPass("game", "bob"));
    host.held = new ArrayList<>();
    ann.send(host, "from ann");
    final GameRelayEnvelope message = host.held.get(0);
    host.held = null;

    host.receive(
        new GameRelayEnvelope(
            "game",
            message.to(),
            bob.nodeId,
            message.type(),
            message.payload(),
            message.signature()));

    assertThat(host.received).isEmpty();
  }

  @Test
  @DisplayName("A checkpoint reveals that the last message is missing")
  void lastMessageIsMissing() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));
    final Player bob = relay.join(lobby.guestPass("game", "bob"));
    ann.held = new ArrayList<>();
    host.send(ann, "lost");
    ann.held = null;
    bob.held = new ArrayList<>();
    host.sendToAll("lost for bob");
    bob.held = null;

    host.sendCheckpoints();

    assertThat(ann.received).containsExactly("host: lost for bob");
    assertThat(ann.leftBecause).isEqualTo(HOST_BROKEN);
    assertThat(bob.leftBecause).isEqualTo(HOST_BROKEN);
  }

  @Test
  @DisplayName("A checkpoint or a hello is not accepted twice")
  void repeatedGreeting() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));
    final Player bob = relay.join(lobby.guestPass("game", "bob"));
    final GameRelayEnvelope checkpointFromHost = ann.delivered.get(0);
    final GameRelayEnvelope helloFromBob =
        host.delivered.stream()
            .filter(envelope -> bob.nodeId.equals(envelope.from()) && envelope.to() == null)
            .findAny()
            .orElseThrow();

    ann.receive(checkpointFromHost);
    host.receive(helloFromBob);

    assertThat(ann.leftBecause).isEqualTo(HOST_BROKEN);
    assertThat(host.otherNames()).doesNotContain("bob");
  }

  /** Messages that no player of ours would sign, and that the recipient has no use for. */
  @ParameterizedTest
  @CsvSource({
    "GAME_MESSAGE, false, 0, 1",
    "CHECKPOINT, true, 0, 1",
    "CHECKPOINT, true, 1, 0",
    "HELLO, false, 0, 1"
  })
  @DisplayName("A guest who does not start with a hello or a checkpoint is removed")
  void oddFirstMessage(
      final Purpose purpose,
      final boolean toAll,
      final long sentToAll,
      final long sentToRecipient) {
    final RelayCredentials evePass = lobby.guestPass("game", "eve");
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));
    final String hostConnection = connectionOf(ann.delivered.get(0));
    final Player eve = relay.connect(evePass);
    host.receive(memberJoined(eve.nodeId, "eve", evePass.getSignedPass()));
    final MessageSignature signature =
        MessageSignature.sign(
            evePass.getPlayerKeys().getPrivate(),
            evePass.getSignedPass(),
            purpose,
            "game",
            toAll
                ? MessageSignature.EVERYONE
                : host.credentials.getPass().playerPublicKey() + "/" + hostConnection,
            "00000000-0000-0001-0000-000000000002",
            sentToAll,
            sentToRecipient,
            MessageSignature.hash(""));

    host.receive(
        new GameRelayEnvelope(
            "game",
            toAll ? null : host.nodeId,
            eve.nodeId,
            GameRelayEnvelope.TYPE_GAME,
            "",
            signature.toText()));

    assertThat(host.received).isEmpty();
    assertThat(host.otherNames()).containsExactly("ann");
    assertThat(eve.delivered).as("Booted without an answer").isEmpty();
    assertThat(relay.isMember(eve)).isFalse();
  }

  @Test
  @DisplayName("Members with the same connection ID are told apart by their keys")
  void sameConnectionId() {
    final RelayCredentials bobPass = lobby.guestPass("game", "bob");
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));
    final Player bob = relay.connect(bobPass);
    bob.held = new ArrayList<>();
    host.receive(memberJoined(bob.nodeId, "bob", bobPass.getSignedPass()));
    bob.receive(
        welcome(
            bob.nodeId,
            false,
            new MemberInfo(host.nodeId, "host", host.credentials.getSignedPass()),
            new MemberInfo(ann.nodeId, "ann", ann.credentials.getSignedPass()),
            new MemberInfo(bob.nodeId, "bob", bobPass.getSignedPass())));
    final GameRelayEnvelope checkpointFromHost = bob.held.get(0);
    bob.held = null;
    final MessageSignature checkpointFromAnn =
        MessageSignature.sign(
            ann.credentials.getPlayerKeys().getPrivate(),
            ann.credentials.getSignedPass(),
            Purpose.CHECKPOINT,
            "game",
            bobPass.getPass().playerPublicKey() + "/" + connectionOf(bob.sent.get(0)),
            connectionOf(checkpointFromHost),
            0,
            1,
            MessageSignature.hash(""));

    bob.receive(
        new GameRelayEnvelope(
            "game",
            bob.nodeId,
            ann.nodeId,
            GameRelayEnvelope.TYPE_GAME,
            "",
            checkpointFromAnn.toText()));
    bob.receive(checkpointFromHost);
    host.sendToAll("one");

    assertThat(bob.leftBecause).isNull();
    assertThat(bob.otherNames()).containsExactly("ann", "host");
    assertThat(bob.host).isEqualTo(host.localNode);
    assertThat(bob.received).containsExactly("host: one");
  }

  @Test
  @DisplayName("Checkpoints change nothing if all messages have arrived")
  void checkpointsWithoutLoss() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));

    host.sendCheckpoints();
    host.send(ann, "one");
    host.sendToAll("two");
    host.sendCheckpoints();
    ann.sendCheckpoints();
    host.send(ann, "three");

    assertThat(ann.received).containsExactly("host: one", "host: two", "host: three");
    assertThat(ann.leftBecause).isNull();
    assertThat(host.others).hasSize(1);
  }

  @Test
  @DisplayName("A guest leaves when nothing at all arrives from the host any more")
  void silentHost() {
    relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));

    relay.letTimePass(Duration.ofMinutes(9));
    ann.session.dropSilentMembers(Duration.ofMinutes(10));
    assertThat(ann.leftBecause).isNull();

    relay.letTimePass(Duration.ofMinutes(2));
    ann.session.dropSilentMembers(Duration.ofMinutes(10));
    assertThat(ann.leftBecause)
        .isEqualTo("The connection to the host is broken: nothing has arrived for 10 minutes");
  }

  @Test
  @DisplayName("Checkpoints show for as long as a game lasts that the host is there")
  void checkpointsAreSignsOfLife() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));

    for (int i = 0; i < 5; i++) {
      relay.letTimePass(Duration.ofMinutes(9));
      host.sendCheckpoints();
      ann.session.dropSilentMembers(Duration.ofMinutes(10));
    }

    assertThat(ann.leftBecause).isNull();
  }

  /** A message to everyone says nothing about messages to one member. */
  @Test
  @DisplayName("Messages to everyone do not hide that nothing else arrives from the host")
  void messagesToAllAreNoSignOfLife() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));

    for (int i = 0; i < 3; i++) {
      relay.letTimePass(Duration.ofMinutes(4));
      host.sendToAll("chat");
      ann.session.dropSilentMembers(Duration.ofMinutes(10));
    }

    assertThat(ann.received).containsExactly("host: chat", "host: chat", "host: chat");
    assertThat(ann.leftBecause).startsWith("The connection to the host is broken: nothing has");
  }

  @Test
  @DisplayName("Checkpoints are sent again and again, without being asked for")
  void timerSendsCheckpoints() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    relay.checkpointInterval = Duration.ofMillis(20);
    final Player ann = relay.join(lobby.guestPass("game", "ann"));

    await().until(() -> countCheckpoints(ann) >= 4);

    ann.session.close();
    assertThat(ann.sent.getLast().to()).isEqualTo(host.nodeId);
  }

  private static long countCheckpoints(final Player player) {
    return player.sent.stream()
        .filter(
            envelope ->
                Strings.nullToEmpty(envelope.signature()).startsWith("triplea-relay-checkpoint."))
        .count();
  }

  @Test
  @DisplayName("Silence is noticed without anything else happening")
  void timerNoticesSilence() {
    relay.join(lobby.hostPass("game", "host"));
    relay.checkpointInterval = Duration.ofMillis(20);
    final Player ann = relay.join(lobby.guestPass("game", "ann"));

    relay.letTimePass(Duration.ofMinutes(11));

    await().until(() -> ann.leftBecause != null);
    assertThat(ann.leftBecause).startsWith("The connection to the host is broken: nothing has");
  }

  /** Passes work for five minutes, and a game goes on for hours. */
  @Test
  @DisplayName("A guest can join when the host's pass has expired")
  void expiredPassOfMember() {
    relay.join(lobby.expiredHostPass("game", "host"));

    final Player ann = relay.join(lobby.guestPass("game", "ann"));

    assertThat(ann.leftBecause).isNull();
    assertThat(ann.otherNames()).containsExactly("host");
  }

  /** The lobby gives anybody a pass for any key, so an accomplice can get one for ann's. */
  @Test
  @DisplayName("A member's messages cannot be shown under the name of another pass with its key")
  void messageUnderAnotherPass() {
    final RelayCredentials annPass = lobby.guestPass("game", "ann");
    final RelayCredentials evePass = lobby.guestPass("game", "eve", annPass.getPlayerKeys());
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.connect(annPass);
    host.receive(memberJoined(ann.nodeId, "eve", evePass.getSignedPass()));

    ann.receive(
        welcome(
            ann.nodeId,
            false,
            new MemberInfo(host.nodeId, "host", host.credentials.getSignedPass()),
            new MemberInfo(ann.nodeId, "ann", annPass.getSignedPass())));

    assertThat(host.others).isEmpty();
    assertThat(relay.isMember(ann)).as("The host has the relay remove her").isFalse();
  }

  @Test
  @DisplayName("A host takes nothing from a guest it removed, also if the relay keeps the guest")
  void removedGuest() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));
    final Player bob = relay.join(lobby.guestPass("game", "bob"));
    relay.ignoresBoot = true;

    host.session.remove(ann.nodeId, false);
    ann.send(host, "still here");
    ann.sendToAll("really");
    ann.sendCheckpoints();
    bob.send(host, "me too");

    assertThat(host.received).containsExactly("bob: me too");
    assertThat(host.otherNames()).containsExactly("bob");
    assertThat(host.leftBecause).isNull();
  }

  @Test
  @DisplayName("A guest whom the host removed, but did not ban, can come back")
  void removedGuestRejoins() {
    final RelayCredentials annPass = lobby.guestPass("game", "ann");
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(annPass);

    host.session.remove(ann.nodeId, false);
    assertThat(relay.isMember(ann)).isFalse();
    final Player annAgain = relay.join(annPass);
    annAgain.send(host, "back");

    assertThat(host.received).containsExactly("ann: back");
  }

  @Test
  @DisplayName("A host keeps out a guest it banned, also if the relay lets the guest in again")
  void bannedGuestRejoins() {
    final RelayCredentials annPass = lobby.guestPass("game", "ann");
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(annPass);
    relay.ignoresBoot = true;
    host.session.remove(ann.nodeId, true);
    relay.leave(ann);

    // With a new pass and another name, but the same key
    final Player annAgain =
        relay.join(lobby.guestPass("game", "someone else", annPass.getPlayerKeys()));
    annAgain.send(host, "back");

    assertThat(host.received).isEmpty();
    assertThat(host.others).isEmpty();
    assertThat(host.leftBecause).isNull();
    assertThat(host.sent.getLast().type()).isEqualTo(GameRelayEnvelope.TYPE_BOOT);
    assertThat(host.sent.getLast().payload()).contains(annAgain.nodeId);
  }

  /** Otherwise any player could end the game for all others. */
  @Test
  @DisplayName("A bad message from a guest makes the host remove the guest, and nobody leaves")
  void badMessageFromGuest() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));
    final Player bob = relay.join(lobby.guestPass("game", "bob"));
    final GameRelayEnvelope badMessage =
        new GameRelayEnvelope(
            "game", null, bob.nodeId, GameRelayEnvelope.TYPE_GAME, "bad", "not a signature");

    ann.receive(badMessage);
    assertThat(ann.otherNames()).containsExactly("host");
    assertThat(host.otherNames()).containsExactly("ann", "bob");
    host.receive(badMessage);
    assertThat(host.otherNames()).containsExactly("ann");

    assertThat(relay.isMember(bob)).isFalse();

    host.send(ann, "still here");
    assertThat(ann.received).containsExactly("host: still here");
    assertThat(ann.leftBecause).isNull();
    assertThat(host.leftBecause).isNull();
  }

  @Test
  @DisplayName("A guest who rejoins does not get what was sent to the lost connection")
  void replayToRejoinedGuest() {
    final RelayCredentials annPass = lobby.guestPass("game", "ann");
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(annPass);
    host.send(ann, "old");
    final List<GameRelayEnvelope> recording = List.copyOf(ann.delivered);
    host.held = new ArrayList<>();
    relay.leave(ann);
    final Player annAgain = relay.connect(annPass);
    annAgain.receive(
        welcome(
            annAgain.nodeId,
            false,
            new MemberInfo(host.nodeId, "host", host.credentials.getSignedPass()),
            new MemberInfo(annAgain.nodeId, "ann", annPass.getSignedPass())));

    recording.forEach(annAgain::receive);

    assertThat(annAgain.received).isEmpty();
    assertThat(annAgain.leftBecause).isEqualTo(HOST_BROKEN);
  }

  @Test
  @DisplayName("What a guest sent before rejoining is not accepted again")
  void replayFromLostConnection() {
    final RelayCredentials annPass = lobby.guestPass("game", "ann");
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player lostAnn = relay.join(annPass);
    lostAnn.send(host, "attack");
    final List<GameRelayEnvelope> recording = List.copyOf(host.delivered);
    relay.leave(lostAnn);

    host.receive(memberJoined(lostAnn.nodeId, "ann", annPass.getSignedPass()));
    recording.forEach(host::receive);

    assertThat(host.received).containsExactly("ann: attack");
    assertThat(host.others).isEmpty();
  }

  @Test
  @DisplayName("A guest does not get what was sent to everyone before it came")
  void replayToNewGuest() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));
    ann.held = new ArrayList<>();
    host.sendToAll("old");
    final Player bob = relay.join(lobby.guestPass("game", "bob"));
    host.sendToAll("new");

    bob.receive(ann.held.get(0));

    assertThat(bob.received).containsExactly("host: new");
    assertThat(bob.leftBecause).isEqualTo(HOST_BROKEN);
  }

  @Test
  @DisplayName("A guest gets what is sent to everyone from the moment it has met the sender")
  void messageToAllWhileJoining() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    host.held = new ArrayList<>();
    final Player ann = relay.join(lobby.guestPass("game", "ann"));

    host.sendToAll("early");
    final List<GameRelayEnvelope> waiting = host.held;
    host.held = null;
    waiting.forEach(host::receive);
    host.sendToAll("late");

    assertThat(ann.received).containsExactly("host: late");
    assertThat(ann.leftBecause).isNull();
  }

  @Test
  @DisplayName("A guest can rejoin, and messages then flow both ways")
  void rejoining() {
    final RelayCredentials annPass = lobby.guestPass("game", "ann");
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player lostAnn = relay.join(annPass);
    host.send(lostAnn, "one");
    host.sendToAll("two");
    relay.leave(lostAnn);

    final Player ann = relay.join(annPass);
    host.send(ann, "three");
    host.sendToAll("four");
    ann.send(host, "five");

    assertThat(ann.received).containsExactly("host: three", "host: four");
    assertThat(host.received).containsExactly("ann: five");
    assertThat(ann.localNode).isNotEqualTo(lostAnn.localNode);
  }

  @Test
  @DisplayName("A member who left is removed, and may be told so twice")
  void memberLeft() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));

    relay.leave(ann);
    host.receive(
        FakeRelay.control(GameRelayEnvelope.TYPE_MEMBER_LEFT, new MemberPayload(ann.nodeId)));

    assertThat(host.others).isEmpty();
    assertThat(host.leftBecause).isNull();
  }

  private static GameRelayEnvelope welcome(
      final String nodeId, final boolean host, final MemberInfo... members) {
    return FakeRelay.control(
        GameRelayEnvelope.TYPE_WELCOME,
        new WelcomePayload(nodeId, host, List.of(members), MessageFrames.VERSION, "token"));
  }

  private static GameRelayEnvelope memberJoined(
      final String nodeId, final String name, final String pass) {
    return FakeRelay.control(
        GameRelayEnvelope.TYPE_MEMBER_JOINED, new MemberInfo(nodeId, name, pass));
  }

  private static String connectionOf(final GameRelayEnvelope envelope) {
    return MessageSignature.parse(envelope.signature()).orElseThrow().connection();
  }

  private static GameRelayEnvelope withPayload(
      final GameRelayEnvelope envelope, final String payload) {
    return copy(envelope, envelope.to(), payload, envelope.signature());
  }

  private static GameRelayEnvelope withTo(final GameRelayEnvelope envelope, final String to) {
    return copy(envelope, to, envelope.payload(), envelope.signature());
  }

  private static GameRelayEnvelope withSignature(
      final GameRelayEnvelope envelope, final GameRelayEnvelope other) {
    return copy(envelope, envelope.to(), envelope.payload(), other.signature());
  }

  private static GameRelayEnvelope unsigned(final GameRelayEnvelope envelope) {
    return copy(envelope, envelope.to(), envelope.payload(), null);
  }

  private static GameRelayEnvelope withNumbers(
      final GameRelayEnvelope envelope, final String numbers) {
    final String[] parts = envelope.signature().split("\\.");
    return copy(
        envelope,
        envelope.to(),
        envelope.payload(),
        String.join(".", parts[0], parts[1], numbers, parts[4]));
  }

  private static GameRelayEnvelope copy(
      final GameRelayEnvelope envelope,
      final String to,
      final String payload,
      final String signature) {
    return new GameRelayEnvelope(
        envelope.gameId(), to, envelope.from(), envelope.type(), payload, signature);
  }
}
