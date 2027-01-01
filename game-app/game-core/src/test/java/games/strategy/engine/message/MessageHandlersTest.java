package games.strategy.engine.message;

import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import games.strategy.engine.chat.IChatChannel;
import games.strategy.engine.chat.IChatController;
import games.strategy.engine.data.DefaultNamed;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.TechnologyFrontier;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.display.DisplayMessages;
import games.strategy.engine.display.IDisplay;
import games.strategy.engine.framework.AbstractGame;
import games.strategy.engine.framework.startup.mc.IObserverWaitingToJoin;
import games.strategy.engine.framework.startup.mc.ServerModel;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import games.strategy.net.Node;
import games.strategy.triplea.attachments.PoliticalActionAttachment;
import games.strategy.triplea.attachments.UserActionAttachment;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.Die;
import games.strategy.triplea.delegate.Die.DieType;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.remote.IAbstractForumPosterDelegate;
import games.strategy.triplea.delegate.remote.IEditDelegate;
import games.strategy.triplea.xml.TestMapGameData;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.triplea.http.client.web.socket.messages.MessageType;
import org.triplea.sound.ISound;
import org.triplea.sound.SoundMessages;

/**
 * What the receiver does with each message. {@code calls.txt} lists who may send it, and the call
 * that the message in its fixture leads to, with what the receiver found in its own game for the
 * names in the message.
 */
class MessageHandlersTest {
  private static final Pattern UNIT_REFERENCE =
      Pattern.compile("\"key\":\"([0-9a-f]{8}-[0-9a-f-]{27})\"");

  private static final Map<String, GameMessageType<?>> messageTypes =
      WireMessageTypes.findAll().stream()
          .collect(toMap(MessageType::getMessageTypeId, type -> type));
  private static final Map<String, JsonObject> payloads =
      WireCompatibilityFixtureTest.fixtureNames()
          .map(WireCompatibilityFixtureTest::readFixture)
          .collect(
              toMap(
                  fixture -> fixture.get("type").getAsString(),
                  fixture -> fixture.getAsJsonObject("payload"),
                  (first, second) -> first));

  private static final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
  private static final JsonReceiver receiver = new JsonReceiver();

  @BeforeAll
  static void prepareReceiver() {
    addWhatFixturesName();
    registerHandlers(receiver.getMessengers());
  }

  @BeforeEach
  void setSender() {
    MessageContext.setSenderNodeForThread(
        new Node("sender", InetAddress.getLoopbackAddress(), 3300));
  }

  @AfterEach
  void clearSender() {
    MessageContext.setSenderNodeForThread(null);
  }

  private static Stream<Arguments> calls() {
    return WireCompatibilityFixtureTest.readResourceLines("/wire-compatibility/calls.txt").stream()
        .map(line -> line.split(": | ", 3))
        .map(Arguments::of);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("calls")
  void messageLeadsToCall(final String label, final String rule, final String expectedCall) {
    final MessageType<?> type = messageTypes.get(label);
    final var message =
        (GameMessage) new Gson().fromJson(payloads.get(label), type.getPayloadType());

    assertThatThrownBy(() -> receiver.handle(message, newImplementor(type.getPayloadType())))
        .isInstanceOf(Called.class)
        .hasMessage(expectedCall);
  }

  /** The fixtures only show that a message is read right, not that it is written right. */
  @Test
  void whatADelegateShowsAndPlaysLeadsToTheCallsOfTheFixtures() {
    final List<String> actualCalls = new ArrayList<>();
    final Messengers host = mock(Messengers.class);
    doAnswer(
            invocation -> {
              final GameMessage message = invocation.getArgument(1);
              return actualCalls.add(
                  catchThrowable(() -> receiver.handle(message, newImplementor(message.getClass())))
                      .getMessage());
            })
        .when(host)
        .sendChannelMessage(any(), any());

    showAll(new DisplayMessages(host));
    playAll(new SoundMessages(host));

    assertThat(actualCalls)
        .containsExactlyInAnyOrderElementsOf(
            calls()
                .map(Arguments::get)
                .filter(call -> call[0].toString().matches("(display|sound)\\..*"))
                .map(call -> (String) call[2])
                .toList());
  }

  private static void showAll(final IDisplay display) {
    final UUID battle = UUID.fromString("00000000-0000-0000-0000-000000000001");
    final GamePlayer germans = gameData.getPlayerList().getPlayerId("Germans");
    final GamePlayer russians = gameData.getPlayerList().getPlayerId("Russians");
    final DiceRoll dice =
        new DiceRoll(
            List.of(new Die(0, 1, DieType.HIT), new Die(5, 3, DieType.MISS)), 1, 1.5, "Germans");
    display.battleEnd(battle, "Germans win");
    display.bombingResults(
        UUID.fromString("11111111-1111-1111-1111-111111111111"),
        List.of(new Die(2, 1, DieType.HIT)),
        5);
    display.reportMessageToAll("The battle has begun", "Battle", true, false, true);
    display.casualtyNotification(
        battle,
        "Germans Fire",
        dice,
        russians,
        List.of(unit(2)),
        List.of(unit(3)),
        Map.of(unit(2), List.of()));
    display.changedUnitsNotification(
        battle, germans, List.of(unit(5)), List.of(unit(6)), Map.of(unit(5), List.of()));
    display.deadUnitNotification(battle, germans, List.of(unit(4)), Map.of(unit(4), List.of()));
    display.gotoBattleStep(UUID.fromString("44444444-4444-4444-4444-444444444444"), "Germans Fire");
    display.listBattleSteps(battle, List.of("Germans Fire", "Russians Remove Casualties"));
    display.notifyDice(dice, "Germans Fire");
    display.notifyRetreat("Retreat", "Germans retreat", "Germans withdraw", germans);
    display.notifyRetreat(
        UUID.fromString("22222222-2222-2222-2222-222222222222"), List.of(unit(3)));
    display.reportMessageToPlayers(
        List.of(germans), List.of(russians), "A political notification", "Notification");
    display.showBattle(
        battle,
        gameData.getMap().getTerritoryOrThrow("Germany"),
        "Germans attack Russians in Germany",
        List.of(unit(1)),
        List.of(unit(2)),
        List.of(unit(4)),
        List.of(unit(5)),
        List.of(unit(6)),
        Map.of(unit(1), List.of(unit(3))),
        germans,
        russians,
        true,
        BattleType.NORMAL,
        List.of(unit(7)));
  }

  private static void playAll(final ISound sound) {
    final GamePlayer germans = gameData.getPlayerList().getPlayerId("Germans");
    final GamePlayer russians = gameData.getPlayerList().getPlayerId("Russians");
    sound.playSoundForAll("battle_aa_hit", germans);
    sound.playSoundToPlayers("triggered_victory", List.of(germans), List.of(russians), true);
  }

  /** The unit whose ID in the fixtures consists of the digit. */
  private static Unit unit(final int digit) {
    return gameData
        .getUnits()
        .get(UUID.fromString("11111111-1111-1111-1111-111111111111".replace("1", "" + digit)));
  }

  private static Stream<Arguments> messagesWithLongTexts() {
    final String text = "x".repeat(10_000);
    return Stream.of(
        arguments(new IChatChannel.ChatMessage(text), "chatOccurred(%s)", 200),
        arguments(new IChatController.SetChatStatusMessage(text), "setStatus(%s)", 200),
        arguments(new IEditDelegate.AddCommentRequest(text), "addComment(%s)", 2000),
        arguments(
            new IObserverWaitingToJoin.CannotJoinGameRequest(text), "cannotJoinGame(%s)", 1000));
  }

  @ParameterizedTest
  @MethodSource("messagesWithLongTexts")
  void longTextIsCut(final GameMessage message, final String call, final int maxLength) {
    final String text = "x".repeat(maxLength - 3) + "...";

    assertThatThrownBy(() -> receiver.handle(message, newImplementor(message.getClass())))
        .hasMessage(String.format(call, text));
  }

  @Test
  void longTurnSummaryIsCut() {
    final var message =
        new IAbstractForumPosterDelegate.RecordTurnSummaryRequest(
            Collections.nCopies(20, "x".repeat(10_000)));
    final String event = "x".repeat(1997) + "...";

    assertThatThrownBy(() -> receiver.handle(message, newImplementor(message.getClass())))
        .hasMessage("recordTurnSummary(" + Collections.nCopies(10, event) + ")");
  }

  /** Replies have no handler. */
  @Test
  void everyMessageButTheRepliesIsListedWithWhoMaySendIt() {
    assertThat(calls().map(call -> call.get()[0] + " " + call.get()[1]))
        .containsExactlyInAnyOrderElementsOf(
            messageTypes.values().stream()
                .filter(type -> type.getSenderRule() != SenderRule.REPLY)
                .map(type -> type.getMessageTypeId() + " " + type.getSenderRule())
                .toList());
  }

  @Test
  void onlyRepliesAreForTheNodeThatWasAsked() {
    assertThat(messageTypes.values())
        .allSatisfy(
            type ->
                assertThat(type.getSenderRule() == SenderRule.REPLY)
                    .as(type.getMessageTypeId())
                    .isEqualTo(
                        type.getMessageTypeId().endsWith("Response")
                            || type.getMessageTypeId().equals("reply.voidAck")));
  }

  /** Throws what it is called with. */
  private static Object newImplementor(final Class<?> messageType) {
    return mock(
        messageType.getEnclosingClass(),
        invocation -> {
          // Fails for a call that can't be sent, as a message still is one
          RemoteInterfaceHelper.getNumber(invocation.getMethod());
          throw new Called(invocation.getMethod().getName(), invocation.getArguments());
        });
  }

  private static void registerHandlers(final Messengers messengers) {
    IChatChannel.registerHandlers(messengers);
    IChatController.registerHandlers(messengers);
    ServerModel.registerMessageHandlers(messengers);
    AbstractGame.registerMessageHandlers(messengers, gameData);
  }

  private static void addWhatFixturesName() {
    final GamePlayer germans = gameData.getPlayerList().getPlayerId("Germans");
    UNIT_REFERENCE
        .matcher(payloads.toString())
        .results()
        .map(match -> UUID.fromString(match.group(1)))
        .forEach(
            id -> {
              final UnitType type = new UnitType("unit" + id.toString().charAt(35), gameData);
              gameData.getUnits().put(new Unit(id, type, germans, gameData));
            });
    gameData.getMap().addTerritory(new Territory("Karelia S.S.R.", gameData));
    gameData.getMap().addTerritory(new Territory("Eastern Europe", gameData));
    gameData
        .getRepairRules()
        .addRepairRule(new RepairRule("repairFactoryIndustrialTechnology", gameData));
    final String politicalAction = "politicalActionAttachment_Germans_War_Russians";
    germans.addAttachment(
        politicalAction, new PoliticalActionAttachment(politicalAction, germans, gameData));
    final String userAction = "userActionAttachmentFireV2s";
    germans.addAttachment(userAction, new UserActionAttachment(userAction, germans, gameData));
  }

  private static class Called extends RuntimeException {
    private static final long serialVersionUID = 1L;

    Called(final String method, final Object[] arguments) {
      super(method + Stream.of(arguments).map(Called::describe).collect(joining(", ", "(", ")")));
    }

    private static String describe(final Object value) {
      return switch (value) {
        case TechnologyFrontier frontier -> describe(frontier.getTechs());
        case DefaultNamed named -> named.getName();
        case INode node -> node.getName();
        case Collection<?> values ->
            values.stream().map(Called::describe).collect(joining(", ", "[", "]"));
        case Map<?, ?> values ->
            values.entrySet().stream()
                .map(entry -> describe(entry.getKey()) + "=" + describe(entry.getValue()))
                .sorted()
                .collect(joining(", ", "{", "}"));
        case byte[] bytes -> Arrays.toString(bytes);
        case null, default -> String.valueOf(value).strip().replace('\n', ' ');
      };
    }
  }
}
