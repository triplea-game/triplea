package games.strategy.engine.player;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkNotNull;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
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
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.delegate.data.CasualtyList;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.triplea.java.collections.IntegerMap;
import org.triplea.util.Tuple;

/**
 * A question reaches the player as it was asked, and the answer comes back as it was given. The
 * player only answers the question it expects.
 */
class PlayerQuestionsTest {
  private final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
  private final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
  private final Player player = bridge.getRemotePlayer();
  private final Territory germany = territory("Germany", gameData);
  private final Territory poland = territory("Poland", gameData);
  private final List<Unit> units = List.copyOf(germany.getUnits());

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
        PlayerQuestions.selectCasualties(
            bridge,
            germans(gameData),
            units.subList(0, 3),
            Map.of(units.get(0), List.of(units.get(4))),
            3,
            "Germans select casualties",
            newDice(),
            units.subList(0, 5),
            units.subList(5, 7),
            defaultCasualties,
            battleId,
            poland,
            true,
            chosen -> {});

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

    assertThat(
            PlayerQuestions.retreatQuery(
                bridge,
                germans(gameData),
                battleId,
                true,
                poland,
                List.of(germany, poland),
                "Retreat?"))
        .contains(germany);
  }

  @Test
  void noRetreat() {
    when(player.retreatQuery(null, false, poland, List.of(germany), "Retreat?"))
        .thenReturn(Optional.empty());

    assertThat(
            PlayerQuestions.retreatQuery(
                bridge, germans(gameData), null, false, poland, List.of(germany), "Retreat?"))
        .isEmpty();
  }

  @Test
  void scrambleUnits() {
    final Map<Territory, Tuple<Collection<Unit>, Collection<Unit>>> possibleScramblers =
        Map.of(germany, Tuple.of(units.subList(0, 1), units.subList(1, 4)));
    when(player.scrambleUnitsQuery(poland, possibleScramblers))
        .thenReturn(Map.of(germany, units.subList(2, 4)));

    assertThat(
            PlayerQuestions.scrambleUnitsQuery(
                bridge, germans(gameData), poland, possibleScramblers, scrambled -> {}))
        .isEqualTo(Map.of(germany, units.subList(2, 4)));
  }

  @Test
  void noScramble() {
    when(player.scrambleUnitsQuery(any(), any())).thenReturn(null);

    assertThat(
            PlayerQuestions.scrambleUnitsQuery(
                bridge, germans(gameData), poland, Map.of(), scrambled -> {}))
        .isNull();
  }

  @Test
  void kamikazeSuicideAttacks() {
    final Resource pus = gameData.getResourceList().getResourceOrThrow("PUs");
    final Resource techTokens = gameData.getResourceList().getResourceOrThrow("techTokens");
    final IntegerMap<Resource> twoResources = new IntegerMap<>();
    twoResources.add(pus, 1);
    twoResources.add(techTokens, 2);
    final Map<Territory, Map<Unit, IntegerMap<Resource>>> attacks =
        Map.of(
            germany,
            Map.of(units.get(0), twoResources, units.get(1), new IntegerMap<>(Map.of(pus, 4))));
    when(player.selectKamikazeSuicideAttacks(Map.of(germany, units.subList(0, 3))))
        .thenReturn(attacks);

    assertThat(
            PlayerQuestions.selectKamikazeSuicideAttacks(
                bridge,
                germans(gameData),
                Map.of(germany, units.subList(0, 3)),
                new IntegerMap<>(Map.of(pus, 5, techTokens, 2))))
        .isEqualTo(attacks);
  }

  @Test
  void pickTerritoryAndUnits() {
    when(player.pickTerritoryAndUnits(List.of(germany, poland), units, 2))
        .thenReturn(Tuple.of(poland, Set.copyOf(units.subList(0, 2))));

    assertThat(
            PlayerQuestions.pickTerritoryAndUnits(
                bridge, germans(gameData), List.of(germany, poland), units, 2))
        .isEqualTo(Tuple.of(poland, Set.copyOf(units.subList(0, 2))));
  }

  @Test
  void answerOfNullForUnitsMeansNone() {
    when(player.selectUnitsQuery(any(), any(), any())).thenReturn(null);

    assertThat(
            PlayerQuestions.selectUnitsQuery(
                bridge, germans(gameData), germany, units, 3, "Which units?"))
        .isEmpty();
  }

  /** What a player can't choose. The game goes on with a default, and the history says so. */
  @Nested
  class ImpossibleAnswer {
    private final List<String> history = new ArrayList<>();

    @BeforeEach
    void recordHistory() {
      final IDelegateHistoryWriter historyWriter = mock(IDelegateHistoryWriter.class);
      doAnswer(invocation -> history.add(invocation.getArgument(0)))
          .when(historyWriter)
          .startEvent(anyString());
      doAnswer(invocation -> history.add(invocation.getArgument(0)))
          .when(historyWriter)
          .addChildToEvent(anyString());
      when(bridge.getHistoryWriter()).thenReturn(historyWriter);
    }

    private void assertHistorySaysThatTheDefaultWasTaken() {
      assertThat(history)
          .singleElement()
          .asString()
          .startsWith("Germans gave no possible answer about ")
          .endsWith(", so the default was taken");
    }

    @Test
    void playerIsToldWhyAndAskedOnceMore() {
      when(player.whereShouldRocketsAttack(any(), any())).thenReturn(germany, poland);

      assertThat(askWhereRocketsAttack(List.of(poland))).isEqualTo(poland);

      verify(player)
          .reportError(
              "Your answer about the target of rockets isn't possible: "
                  + "Germany is not among the choices");
      assertThat(history).isEmpty();
    }

    @Test
    void rocketsDoNotAttack() {
      when(player.whereShouldRocketsAttack(any(), any())).thenReturn(germany);

      assertThat(askWhereRocketsAttack(List.of(poland))).isNull();

      verify(player, times(2)).whereShouldRocketsAttack(any(), any());
      assertHistorySaysThatTheDefaultWasTaken();
    }

    private Territory askWhereRocketsAttack(final List<Territory> candidates) {
      return PlayerQuestions.whereShouldRocketsAttack(bridge, germans(gameData), candidates, null);
    }

    @Test
    void unitThatTheGameDoesNotHaveDoesNotScramble() {
      final Unit unknown =
          new Unit(UUID.randomUUID(), units.get(0).getType(), british(gameData), gameData);

      assertThat(askWhatScrambles(Map.of(germany, List.of(unknown)))).isNull();
      assertHistorySaysThatTheDefaultWasTaken();
    }

    @Test
    void unitThatWasNotOfferedDoesNotScramble() {
      assertThat(askWhatScrambles(Map.of(germany, List.of(units.get(4))))).isNull();
      assertHistorySaysThatTheDefaultWasTaken();
    }

    @Test
    void unitDoesNotScrambleFromATerritoryThatWasNotOffered() {
      assertThat(askWhatScrambles(Map.of(poland, List.of(units.get(1))))).isNull();
      assertHistorySaysThatTheDefaultWasTaken();
    }

    @Test
    void tooManyUnitsDoNotScramble() {
      assertThat(askWhatScrambles(Map.of(germany, units.subList(1, 4)))).isNull();
      assertHistorySaysThatTheDefaultWasTaken();
    }

    /** Units 1 to 3 can scramble, but no more than two of them. */
    private Map<Territory, Collection<Unit>> askWhatScrambles(
        final Map<Territory, Collection<Unit>> answer) {
      when(player.scrambleUnitsQuery(any(), any())).thenReturn(answer);
      return PlayerQuestions.scrambleUnitsQuery(
          bridge,
          germans(gameData),
          poland,
          Map.of(germany, Tuple.of(units.subList(0, 1), units.subList(1, 4))),
          scrambled -> checkArgument(scrambled.get(germany).size() <= 2, "too many"));
    }

    @Test
    void negativeNumberOfAttacksIsNoAnswer() {
      assertThat(askForSuicideAttacks(Map.of(units.get(0), 7, units.get(1), -2))).isNull();
      assertHistorySaysThatTheDefaultWasTaken();
    }

    @Test
    void attacksDoNotCostMoreThanThePlayerHas() {
      assertThat(askForSuicideAttacks(Map.of(units.get(0), 3, units.get(1), 3))).isNull();
      assertHistorySaysThatTheDefaultWasTaken();
    }

    @Test
    void noAttackOnAUnitThatWasNotOffered() {
      assertThat(askForSuicideAttacks(Map.of(units.get(2), 1))).isNull();
      assertHistorySaysThatTheDefaultWasTaken();
    }

    /** Units 0 and 1 can be attacked, with 5 PUs. */
    private Map<Territory, Map<Unit, IntegerMap<Resource>>> askForSuicideAttacks(
        final Map<Unit, Integer> attacks) {
      final Resource pus = gameData.getResourceList().getResourceOrThrow("PUs");
      final Map<Unit, IntegerMap<Resource>> answer = new HashMap<>();
      attacks.forEach((unit, count) -> answer.put(unit, new IntegerMap<>(Map.of(pus, count))));
      when(player.selectKamikazeSuicideAttacks(any())).thenReturn(Map.of(germany, answer));
      return PlayerQuestions.selectKamikazeSuicideAttacks(
          bridge,
          germans(gameData),
          Map.of(germany, units.subList(0, 2)),
          new IntegerMap<>(Map.of(pus, 5)));
    }

    @Test
    void airUnitStaysWhereItIsIfItCan() {
      when(player.selectTerritoryForAirToLand(any(), any(), any()))
          .thenReturn(territory("France", gameData));

      assertThat(askWhereToLand(List.of(germany, poland))).isEqualTo(poland);
      assertHistorySaysThatTheDefaultWasTaken();
    }

    @Test
    void airUnitLandsInTheFirstTerritoryIfItCannotStay() {
      when(player.selectTerritoryForAirToLand(any(), any(), any())).thenReturn(poland);

      assertThat(askWhereToLand(List.of(germany, territory("France", gameData))))
          .isEqualTo(germany);
      assertHistorySaysThatTheDefaultWasTaken();
    }

    private Territory askWhereToLand(final List<Territory> candidates) {
      return PlayerQuestions.selectTerritoryForAirToLand(
          bridge, germans(gameData), candidates, poland, "Where?");
    }

    @Test
    void bombersBombTheFirstTarget() {
      when(player.whatShouldBomberBomb(any(), any(), any())).thenReturn(units.get(5));

      assertThat(
              PlayerQuestions.whatShouldBomberBomb(
                  bridge, germans(gameData), germany, units.subList(0, 2), List.of()))
          .isEqualTo(units.get(0));
      assertHistorySaysThatTheDefaultWasTaken();
    }

    @Test
    void bombersThatNeedATargetBombTheFirstOneIfThePlayerChoosesNone() {
      when(player.whatShouldBomberBomb(any(), any(), any())).thenReturn(null);

      assertThat(
              PlayerQuestions.whatShouldBomberBomb(
                  bridge, germans(gameData), germany, units.subList(0, 2), List.of()))
          .isNull();
      assertThat(history).isEmpty();
      assertThat(
              PlayerQuestions.whatMustBomberBomb(
                  bridge, germans(gameData), germany, units.subList(0, 2), List.of()))
          .isEqualTo(units.get(0));
      assertHistorySaysThatTheDefaultWasTaken();
    }

    @Test
    void noBombardmentOfATerritoryThatWasNotOffered() {
      when(player.selectBombardingTerritory(any(), any(), any(), anyBoolean())).thenReturn(poland);

      assertThat(
              PlayerQuestions.selectBombardingTerritory(
                  bridge, germans(gameData), units.get(0), germany, List.of(germany), true))
          .isNull();
      assertHistorySaysThatTheDefaultWasTaken();
    }

    @Test
    void fighterThatWasNotOfferedDoesNotMoveToANewCarrier() {
      when(player.getNumberOfFightersToMoveToNewCarrier(any(), any()))
          .thenReturn(List.of(units.get(4)));

      assertThat(
              PlayerQuestions.getNumberOfFightersToMoveToNewCarrier(
                  bridge, germans(gameData), units.subList(0, 2), germany))
          .isEmpty();
      assertHistorySaysThatTheDefaultWasTaken();
    }

    @Test
    void unitThatIsNamedTwiceDoesNotIntercept() {
      when(player.selectUnitsQuery(any(), any(), any()))
          .thenReturn(List.of(units.get(0), units.get(0)));

      assertThat(askWhatIntercepts()).isEmpty();
      assertHistorySaysThatTheDefaultWasTaken();
    }

    @Test
    void tooManyUnitsDoNotIntercept() {
      when(player.selectUnitsQuery(any(), any(), any())).thenReturn(units.subList(0, 3));

      assertThat(askWhatIntercepts()).isEmpty();
      assertHistorySaysThatTheDefaultWasTaken();
    }

    private Collection<Unit> askWhatIntercepts() {
      return PlayerQuestions.selectUnitsQuery(
          bridge, germans(gameData), germany, units, 2, "Which units?");
    }

    @Test
    void noRetreatToATerritoryThatWasNotOffered() {
      when(player.retreatQuery(any(), anyBoolean(), any(), any(), any()))
          .thenReturn(Optional.of(poland));

      assertThat(
              PlayerQuestions.retreatQuery(
                  bridge, germans(gameData), null, false, poland, List.of(germany), "Retreat?"))
          .isEmpty();
      assertHistorySaysThatTheDefaultWasTaken();
    }

    @Test
    void firstTerritoryAndUnitsArePicked() {
      when(player.pickTerritoryAndUnits(any(), any(), anyInt()))
          .thenReturn(Tuple.of(poland, Set.copyOf(units.subList(0, 3))));

      assertThat(
              PlayerQuestions.pickTerritoryAndUnits(
                  bridge, germans(gameData), List.of(germany, poland), units, 2))
          .isEqualTo(Tuple.of(germany, Set.copyOf(units.subList(0, 2))));
      assertHistorySaysThatTheDefaultWasTaken();
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1,3", "0,6", "3", "3,3,3"})
    void diceAreRolled(final String answer) {
      final int[] chosen = Arrays.stream(answer.split(",")).mapToInt(Integer::parseInt).toArray();
      when(player.selectFixedDice(anyInt(), anyInt(), any(), anyInt())).thenReturn(chosen);

      assertThat(
              PlayerQuestions.selectFixedDice(
                  bridge, germans(gameData), 2, 6, "Dice", 6, () -> new int[] {4, 2}))
          .containsExactly(4, 2);
      assertHistorySaysThatTheDefaultWasTaken();
    }

    @Test
    void casualtiesAreThoseThatWereSuggested() {
      when(player.selectCasualties(
              any(),
              any(),
              anyInt(),
              any(),
              any(),
              any(),
              any(),
              any(),
              anyBoolean(),
              any(),
              any(),
              any(),
              any(),
              anyBoolean()))
          .thenReturn(null);

      final CasualtyDetails casualties =
          PlayerQuestions.selectCasualties(
              bridge,
              germans(gameData),
              units,
              Map.of(),
              1,
              "Germans select casualties",
              newDice(),
              units,
              List.of(),
              new CasualtyList(List.of(units.get(3)), List.of()),
              null,
              poland,
              true,
              chosen -> checkNotNull(chosen, "nothing chosen"));

      assertThat(casualties.getKilled()).containsExactly(units.get(3));
      assertHistorySaysThatTheDefaultWasTaken();
    }
  }
}
