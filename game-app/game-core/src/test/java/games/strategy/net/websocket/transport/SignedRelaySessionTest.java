package games.strategy.net.websocket.transport;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.net.websocket.transport.FakeRelay.Player;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.triplea.game.server.relay.GameRelayEnvelope;
import org.triplea.game.server.relay.RelayControl.MemberInfo;
import org.triplea.game.server.relay.RelayControl.MemberLeftPayload;
import org.triplea.game.server.relay.RelayControl.WelcomePayload;

/**
 * What members of a game accept from a relay, honest or not. Without a network, so that a test can
 * hand a member exactly what it wants to.
 */
class SignedRelaySessionTest {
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

  /** Passes work for five minutes, and a game goes on for hours. */
  @Test
  @DisplayName("A guest can join when the host's pass has expired")
  void expiredPassOfMember() {
    relay.join(lobby.expiredHostPass("game", "host"));

    final Player ann = relay.join(lobby.guestPass("game", "ann"));

    assertThat(ann.leftBecause).isNull();
    assertThat(ann.otherNames()).containsExactly("host");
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

  @Test
  @DisplayName("A member who left is removed, and may be told so twice")
  void memberLeft() {
    final Player host = relay.join(lobby.hostPass("game", "host"));
    final Player ann = relay.join(lobby.guestPass("game", "ann"));

    relay.leave(ann);
    host.receive(
        FakeRelay.control(GameRelayEnvelope.TYPE_MEMBER_LEFT, new MemberLeftPayload(ann.nodeId)));

    assertThat(host.others).isEmpty();
    assertThat(host.leftBecause).isNull();
  }

  private static GameRelayEnvelope welcome(
      final String nodeId, final boolean host, final MemberInfo... members) {
    return FakeRelay.control(
        GameRelayEnvelope.TYPE_WELCOME, new WelcomePayload(nodeId, host, List.of(members)));
  }

  private static GameRelayEnvelope memberJoined(
      final String nodeId, final String name, final String pass) {
    return FakeRelay.control(
        GameRelayEnvelope.TYPE_MEMBER_JOINED, new MemberInfo(nodeId, name, pass));
  }
}
