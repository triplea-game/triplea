package games.strategy.engine.player;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.italians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.history.IDelegateHistoryWriter;
import games.strategy.engine.message.ConnectionLostException;
import games.strategy.engine.message.JsonReceiver;
import games.strategy.engine.message.RemoteFailureException;
import games.strategy.net.INode;
import games.strategy.net.IServerMessenger;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.delegate.data.CasualtyList;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;
import org.triplea.util.Tuple;

/**
 * A question reaches the player on another node as it was asked, and the answer comes back as it
 * was given. The player only answers the question that it expects.
 */
class PlayerMessagesTest {
  private final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
  private final Territory germany = territory("Germany", gameData);
  private final Territory poland = territory("Poland", gameData);
  private final List<Unit> units = List.copyOf(germany.getUnits());
  private final Player player = mock(Player.class);
  private final Messengers messengers = mock(Messengers.class);
  private final INode node = mock(INode.class);
  private final Player remotePlayer = new PlayerMessages(messengers, node, germans(gameData));

  @BeforeEach
  void connect() {
    final JsonReceiver playersNode = new JsonReceiver();
    Player.registerHandlers(playersNode.getMessengers(), gameData);
    when(messengers.invokeRemoteMessage(eq(node), any(), any(), any()))
        .thenAnswer(invocation -> playersNode.handle(invocation.getArgument(2), player));
  }

  @Test
  void selectCasualties() {
    final UUID battleId = UUID.randomUUID();
    final CasualtyList defaultCasualties =
        new CasualtyList(List.of(units.get(0)), List.of(units.get(1), units.get(1)));
    when(player.selectCasualties(
            eq(units.subList(0, 3)),
            eq(Map.of(units.get(0), List.of(units.get(4)))),
            eq(3),
            eq("Germans select casualties"),
            any(DiceRoll.class),
            eq(germans(gameData)),
            eq(units.subList(0, 5)),
            eq(units.subList(5, 7)),
            eq(false),
            eq(List.of()),
            any(CasualtyList.class),
            eq(battleId),
            eq(poland),
            eq(true)))
        .thenAnswer(
            invocation -> {
              final DiceRoll dice = invocation.getArgument(4);
              final CasualtyList defaults = invocation.getArgument(10);
              assertThat(dice).usingRecursiveComparison().isEqualTo(newDice());
              assertThat(defaults.getKilled()).isEqualTo(defaultCasualties.getKilled());
              assertThat(defaults.getDamaged()).isEqualTo(defaultCasualties.getDamaged());
              return new CasualtyDetails(
                  List.of(units.get(2)), List.of(units.get(0), units.get(0)), true);
            });

    final CasualtyDetails casualties =
        remotePlayer.selectCasualties(
            units.subList(0, 3),
            Map.of(units.get(0), List.of(units.get(4))),
            3,
            "Germans select casualties",
            newDice(),
            germans(gameData),
            units.subList(0, 5),
            units.subList(5, 7),
            false,
            List.of(),
            defaultCasualties,
            battleId,
            poland,
            true);

    assertThat(casualties.getKilled()).containsExactly(units.get(2));
    assertThat(casualties.getDamaged()).containsExactly(units.get(0), units.get(0));
    assertThat(casualties.getAutoCalculated()).isTrue();
  }

  private static DiceRoll newDice() {
    return new DiceRoll(new int[] {0, 3, 5}, 2, 3, false, "British");
  }

  @Test
  void retreat() {
    final UUID battleId = UUID.randomUUID();
    when(player.retreatQuery(battleId, true, poland, List.of(germany, poland), "Retreat?"))
        .thenReturn(Optional.of(germany));
    when(player.retreatQuery(null, false, poland, List.of(germany), "Retreat?"))
        .thenReturn(Optional.empty());

    assertThat(
            remotePlayer.retreatQuery(battleId, true, poland, List.of(germany, poland), "Retreat?"))
        .contains(germany);
    assertThat(remotePlayer.retreatQuery(null, false, poland, List.of(germany), "Retreat?"))
        .isEmpty();
  }

  @Test
  void scrambleUnits() {
    final Map<Territory, Tuple<Collection<Unit>, Collection<Unit>>> possibleScramblers =
        Map.of(germany, Tuple.of(units.subList(0, 1), units.subList(1, 4)));
    when(player.scrambleUnitsQuery(poland, possibleScramblers))
        .thenReturn(Map.of(germany, units.subList(2, 4)));
    when(player.scrambleUnitsQuery(poland, Map.of())).thenReturn(null);

    assertThat(remotePlayer.scrambleUnitsQuery(poland, possibleScramblers))
        .isEqualTo(Map.of(germany, units.subList(2, 4)));
    assertThat(remotePlayer.scrambleUnitsQuery(poland, Map.of())).isNull();
  }

  @Test
  void kamikazeSuicideAttacks() {
    final Resource pus = gameData.getResourceList().getResourceOrThrow("PUs");
    final Resource techTokens = gameData.getResourceList().getResourceOrThrow("techTokens");
    final Map<Territory, Map<Unit, IntegerMap<Resource>>> attacks =
        Map.of(
            germany,
            Map.of(
                units.get(0),
                new IntegerMap<>(Map.of(pus, 1, techTokens, 2)),
                units.get(1),
                new IntegerMap<>(Map.of(pus, 4))));
    when(player.selectKamikazeSuicideAttacks(Map.of(germany, units.subList(0, 3))))
        .thenReturn(attacks);
    when(player.selectKamikazeSuicideAttacks(Map.of())).thenReturn(null);

    assertThat(remotePlayer.selectKamikazeSuicideAttacks(Map.of(germany, units.subList(0, 3))))
        .isEqualTo(attacks);
    assertThat(remotePlayer.selectKamikazeSuicideAttacks(Map.of())).isNull();
  }

  @Test
  void pickTerritoryAndUnits() {
    when(player.pickTerritoryAndUnits(List.of(germany, poland), units, 2))
        .thenReturn(Tuple.of(poland, Set.copyOf(units.subList(0, 2))));

    assertThat(remotePlayer.pickTerritoryAndUnits(List.of(germany, poland), units, 2))
        .isEqualTo(Tuple.of(poland, Set.copyOf(units.subList(0, 2))));
  }

  @Test
  void oneUnitOrTerritory() {
    when(player.whatShouldBomberBomb(germany, units.subList(0, 2), units.subList(2, 3)))
        .thenReturn(units.get(1));
    when(player.whereShouldRocketsAttack(List.of(germany, poland), null)).thenReturn(poland);
    when(player.selectTerritoryForAirToLand(List.of(germany, poland), poland, "Where?"))
        .thenReturn(germany);
    when(player.selectBombardingTerritory(units.get(0), germany, List.of(poland), true))
        .thenReturn(poland);

    assertThat(remotePlayer.whatShouldBomberBomb(germany, units.subList(0, 2), units.subList(2, 3)))
        .isEqualTo(units.get(1));
    assertThat(remotePlayer.whatShouldBomberBomb(poland, units, units)).isNull();
    assertThat(remotePlayer.whereShouldRocketsAttack(List.of(germany, poland), null))
        .isEqualTo(poland);
    assertThat(remotePlayer.selectTerritoryForAirToLand(List.of(germany, poland), poland, "Where?"))
        .isEqualTo(germany);
    assertThat(remotePlayer.selectBombardingTerritory(units.get(0), germany, List.of(poland), true))
        .isEqualTo(poland);
  }

  @Test
  void severalUnits() {
    when(player.getNumberOfFightersToMoveToNewCarrier(units.subList(0, 3), germany))
        .thenReturn(units.subList(1, 3));
    when(player.selectUnitsQuery(germany, units, "Which units?")).thenReturn(units.subList(0, 1));
    when(player.selectUnitsQuery(poland, units, "Which units?")).thenReturn(null);

    assertThat(remotePlayer.getNumberOfFightersToMoveToNewCarrier(units.subList(0, 3), germany))
        .isEqualTo(units.subList(1, 3));
    assertThat(remotePlayer.selectUnitsQuery(germany, units, "Which units?"))
        .isEqualTo(units.subList(0, 1));
    assertThat(remotePlayer.selectUnitsQuery(poland, units, "Which units?")).isEmpty();
  }

  @Test
  void yesOrNo() {
    when(player.acceptAction(italians(gameData), "Peace?", true)).thenReturn(true);
    when(player.selectAttackSubs(germany)).thenReturn(true);
    when(player.selectAttackTransports(poland)).thenReturn(true);
    when(player.selectAttackUnits(germany)).thenReturn(true);
    when(player.selectShoreBombard(poland)).thenReturn(true);
    when(player.shouldBomberBomb(germany)).thenReturn(true);
    when(player.confirmMoveInFaceOfAa(List.of(germany, poland))).thenReturn(true);
    when(player.confirmMoveKamikaze()).thenReturn(true);

    assertThat(remotePlayer.acceptAction(italians(gameData), "Peace?", true)).isTrue();
    assertThat(remotePlayer.acceptAction(italians(gameData), "Peace?", false)).isFalse();
    assertThat(remotePlayer.selectAttackSubs(germany)).isTrue();
    assertThat(remotePlayer.selectAttackTransports(poland)).isTrue();
    assertThat(remotePlayer.selectAttackUnits(germany)).isTrue();
    assertThat(remotePlayer.selectShoreBombard(poland)).isTrue();
    assertThat(remotePlayer.shouldBomberBomb(germany)).isTrue();
    assertThat(remotePlayer.confirmMoveInFaceOfAa(List.of(germany, poland))).isTrue();
    assertThat(remotePlayer.confirmMoveKamikaze()).isTrue();
  }

  @Test
  void dice() {
    when(player.selectFixedDice(2, 1, "Choose", 6)).thenReturn(new int[] {0, 5});

    assertThat(remotePlayer.selectFixedDice(2, 1, "Choose", 6)).containsExactly(0, 5);
  }

  @Test
  void whatThePlayerIsTold() {
    final UUID battleId = UUID.randomUUID();

    remotePlayer.reportError("An error");
    remotePlayer.reportMessage("A message", "A title");
    remotePlayer.confirmEnemyCasualties(battleId, "Look", italians(gameData));
    remotePlayer.confirmOwnCasualties(null, "Oh no");

    verify(player).reportError("An error");
    verify(player).reportMessage("A message", "A title");
    verify(player).confirmEnemyCasualties(battleId, "Look", italians(gameData));
    verify(player).confirmOwnCasualties(null, "Oh no");
  }

  @Test
  void answerThatNamesAnUnknownUnitLeadsToASecondQuestionAndTheDefault() {
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    final IDelegateHistoryWriter history = mock(IDelegateHistoryWriter.class);
    when(bridge.getHistoryWriter()).thenReturn(history);
    when(bridge.getRemotePlayer(germans(gameData))).thenReturn(remotePlayer);
    final Unit unknown =
        new Unit(UUID.randomUUID(), units.get(0).getType(), germans(gameData), gameData);
    when(player.scrambleUnitsQuery(any(), any())).thenReturn(Map.of(germany, List.of(unknown)));

    assertThat(
            PlayerQuestions.scrambleUnitsQuery(
                bridge,
                germans(gameData),
                poland,
                Map.of(germany, Tuple.of(units.subList(0, 1), units.subList(1, 4))),
                scrambled -> {}))
        .isNull();

    verify(player, times(2)).scrambleUnitsQuery(any(), any());
    verify(history).startEvent(endsWith(", so the default was taken"));
  }

  /** A lost connection is another matter. */
  @Test
  void gameGoesOnIfThePlayersProgramCannotShowSomething() {
    when(messengers.getServerMessenger()).thenReturn(mock(IServerMessenger.class));
    doThrow(failure(new RemoteFailureException("No window")))
        .doThrow(failure(new ConnectionLostException("Gone")))
        .when(messengers)
        .invokeRemoteMessage(eq(node), any(), any(), any());

    remotePlayer.reportMessage("A message", "A title");

    assertThatThrownBy(() -> remotePlayer.reportMessage("A message", "A title"))
        .hasCauseInstanceOf(ConnectionLostException.class);
  }

  private static RuntimeException failure(final Throwable cause) {
    return new RuntimeException("Exception on remote", cause);
  }
}
