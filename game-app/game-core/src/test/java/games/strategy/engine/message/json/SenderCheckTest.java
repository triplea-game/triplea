package games.strategy.engine.message.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Unit;
import games.strategy.engine.framework.GameRunner;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.net.IClientMessenger;
import games.strategy.net.INode;
import games.strategy.net.IServerMessenger;
import games.strategy.net.Node;
import games.strategy.triplea.delegate.GameDataTestUtil;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.xml.TestMapGameData;
import java.net.InetAddress;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SenderCheckTest {
  private static final RemoteName ENDPOINT = new RemoteName("endpoint", IRemote.class);

  private final INode host = new Node("host", InetAddress.getLoopbackAddress(), 1);
  private final INode player = new Node("player", InetAddress.getLoopbackAddress(), 2);

  private final INode observer = new Node("observer", InetAddress.getLoopbackAddress(), 4);

  private final IServerMessenger hostMessenger = mock(IServerMessenger.class);
  private final IClientMessenger clientMessenger = mock(IClientMessenger.class);
  private final SenderCheck onHost = new SenderCheck(hostMessenger);
  private final SenderCheck onClient = new SenderCheck(clientMessenger);

  @BeforeEach
  void connect() {
    when(hostMessenger.getServerNode()).thenReturn(host);
    when(hostMessenger.isModerator(host)).thenReturn(true);
    when(clientMessenger.getServerNode()).thenReturn(host);
  }

  @AfterEach
  void stopBeingABot() {
    System.clearProperty(GameRunner.TRIPLEA_HEADLESS);
  }

  @Test
  void onlyTheHostSpeaksForTheEngine() {
    assertAllowed(onClient, SenderRule.ENGINE, host);
    assertRefused(onClient, SenderRule.ENGINE, player);
    assertRefused(onHost, SenderRule.ENGINE, player);
  }

  @Test
  void theFormerHostNoLongerSpeaksForTheEngine() {
    final INode nextHost = new Node("next host", InetAddress.getLoopbackAddress(), 3);
    when(clientMessenger.getServerNode()).thenReturn(nextHost);

    assertAllowed(onClient, SenderRule.ENGINE, nextHost);
    assertRefused(onClient, SenderRule.ENGINE, host);
  }

  @Test
  void onlyTheModeratorMaySetUpAGame() {
    assertAllowed(onHost, SenderRule.MODERATOR, host);
    assertRefused(onHost, SenderRule.MODERATOR, player);
    assertRefused(onClient, SenderRule.MODERATOR, host);
  }

  @Test
  void everyPlayerMaySetUpTheGameOfABot() {
    System.setProperty(GameRunner.TRIPLEA_HEADLESS, "true");

    assertAllowed(onHost, SenderRule.MODERATOR, player);
  }

  @Test
  void onlyThePlayerOnTurnMayPlayTheStep() {
    assertRefused(onHost, SenderRule.ON_TURN, player);

    final OpenTurn turn = onHost.openTurn(player, List.of(ENDPOINT));
    assertAllowed(onHost, SenderRule.ON_TURN, player);
    assertRefused(onHost, SenderRule.ON_TURN, observer);

    turn.close();
    assertRefused(onHost, SenderRule.ON_TURN, player);
  }

  @Test
  void callOfThePlayerOnTurnRunsUntilItHasBeenHandled() {
    final OpenTurn turn = onHost.openTurn(player, List.of(ENDPOINT));
    final Runnable onHandled =
        onHost.admit(messageFor(SenderRule.ON_TURN), 1, player, ENDPOINT.getName());
    final AtomicInteger waits = new AtomicInteger();

    // gives up at the second look
    turn.awaitRunningCalls(() -> waits.incrementAndGet() == 2);
    assertThat(waits).as("waited for the call").hasValue(2);

    onHandled.run();
    turn.awaitRunningCalls(() -> waits.incrementAndGet() == 4);
    assertThat(waits).as("nothing to wait for").hasValue(2);
  }

  @Test
  void anyoneMayChat() {
    assertAllowed(onHost, SenderRule.ANYONE, player);
    assertAllowed(onClient, SenderRule.ANYONE, player);
  }

  @Test
  void nobodyMaySendAReplyAsAMessageOfItsOwn() {
    assertRefused(onHost, SenderRule.REPLY, player);
    assertRefused(onClient, SenderRule.REPLY, host);
  }

  @Test
  void onlyMessagesThatSetUpAGameMayBeLong() {
    final int tooLong = SenderCheck.MAX_LENGTH_FROM_PLAYER + 1;
    onHost.openTurn(player, List.of(ENDPOINT));

    for (final SenderRule rule : List.of(SenderRule.ANYONE, SenderRule.ON_TURN)) {
      assertThatThrownBy(() -> onHost.admit(messageFor(rule), tooLong, player, ENDPOINT.getName()))
          .isInstanceOf(MessageRefusedException.class)
          .hasMessage("Too long: " + tooLong);
    }
    assertThatCode(
            () -> onClient.admit(messageFor(SenderRule.ENGINE), tooLong, host, ENDPOINT.getName()))
        .doesNotThrowAnyException();
    assertThatCode(
            () -> onHost.admit(messageFor(SenderRule.MODERATOR), tooLong, host, ENDPOINT.getName()))
        .doesNotThrowAnyException();
  }

  @Test
  void moveOfVeryManyUnitsIsNotTooLong() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    final var infantry = GameDataTestUtil.infantry(gameData);
    final var transportType = GameDataTestUtil.transport(gameData);
    final GamePlayer germans = GameDataTestUtil.germans(gameData);
    final List<Unit> units = infantry.createTemp(3000, germans);
    final List<Unit> transports = transportType.createTemp(3000, germans);
    final Map<Unit, Unit> unitsToTransports = new HashMap<>();
    for (int i = 0; i < units.size(); i++) {
      unitsToTransports.put(units.get(i), transports.get(i));
    }
    final var route =
        new Route(
            GameDataTestUtil.territory("Germany", gameData),
            GameDataTestUtil.territory("5 Sea Zone", gameData));

    final var message =
        new IMoveDelegate.PerformMoveRequest(new MoveDescription(units, route, unitsToTransports));

    assertThat(message.toEnvelope().getLength()).isLessThan(SenderCheck.MAX_LENGTH_FROM_PLAYER);
  }

  private static void assertAllowed(
      final SenderCheck check, final SenderRule rule, final INode sender) {
    assertThatCode(() -> check.admit(messageFor(rule), 1, sender, ENDPOINT.getName()))
        .doesNotThrowAnyException();
  }

  private static void assertRefused(
      final SenderCheck check, final SenderRule rule, final INode sender) {
    assertThatThrownBy(() -> check.admit(messageFor(rule), 1, sender, ENDPOINT.getName()))
        .isInstanceOf(MessageRefusedException.class);
  }

  private static GameMessageType<?> messageFor(final SenderRule rule) {
    return GameMessageType.of("test.message", rule, VoidAck.class);
  }
}
