package games.strategy.triplea.ui;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.ui.panels.map.BattleCard.LargestRoll;
import games.strategy.triplea.ui.panels.map.BattleQuestion;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LargestRollsTest {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final GamePlayer germans = germans(gameData);
  private final GamePlayer russians = russians(gameData);

  @Test
  void theDiceAlsoHaveRoomForUnitsThatLoseTheirSupport() {
    final List<Unit> attackers = units(germans, "infantry", 3);
    attackers.addAll(units(germans, "artillery", 3));

    final LargestRoll attack =
        largestRolls("Karelia S.S.R.", attackers, units(russians, "infantry", 2), Set.of()).get(1);

    assertThat(attack.side()).isEqualTo(Side.OFFENSE);
    assertThat(attack.diceByPower()).isEqualTo(Map.of(1, 3, 2, 6));
  }

  @Test
  void aUnitDoesNotNeedRoomForDiceWithAndWithoutSupportAtOnce() {
    final List<Unit> attackers = units(germans, "infantry", 1);
    attackers.addAll(units(germans, "artillery", 1));

    final LargestRoll attack =
        largestRolls("Karelia S.S.R.", attackers, units(russians, "infantry", 2), Set.of()).get(1);

    assertThat(attack.diceByPower()).isEqualTo(Map.of(2, 2));
  }

  @Test
  void onlySidesThatThePlayerDecidesForNeedRoomForQuestions() {
    final List<Unit> attackers = units(germans, "infantry", 3);
    final List<Unit> defenders = units(russians, "infantry", 2);

    assertThat(largestRolls("Karelia S.S.R.", attackers, defenders, Set.of()))
        .allSatisfy(roll -> assertThat(roll.questions()).isEmpty());

    final List<LargestRoll> asDefender =
        largestRolls("Karelia S.S.R.", attackers, defenders, Set.of(Side.DEFENSE));
    assertThat(asDefender.get(1).questions())
        .extracting(BattleQuestion::getSide)
        .containsExactly(Side.DEFENSE);
  }

  @Test
  void cargoAndFactoriesTakeNoPartInTheBattle() {
    final List<Unit> attackers = units(germans, "transport", 1);
    attackers.addAll(units(germans, "infantry", 2));
    assertThat(largestRolls("5 Sea Zone", attackers, List.of(), Set.of()).get(0).targets())
        .containsExactly(attackers.get(0));

    final List<Unit> defenders = units(russians, "infantry", 1);
    defenders.addAll(units(russians, "factory", 1));
    assertThat(largestRolls("Karelia S.S.R.", List.of(), defenders, Set.of()).get(1).targets())
        .containsExactly(defenders.get(0));
  }

  @Test
  void subsCanBeAskedToDiveAfterAnyRoll() {
    final List<Unit> attackers = units(germans, "submarine", 1);
    final List<Unit> defenders = units(russians, "transport", 1);

    assertThat(largestRolls("5 Sea Zone", attackers, defenders, Set.of(Side.OFFENSE)))
        .allSatisfy(
            roll ->
                assertThat(roll.questions())
                    .anyMatch(
                        question ->
                            question.getSide() == null && question.getAnswers().size() == 2));
    assertThat(largestRolls("5 Sea Zone", attackers, defenders, Set.of(Side.DEFENSE)))
        .allSatisfy(roll -> assertThat(roll.questions()).allMatch(q -> q.getAnswers().size() < 3));
  }

  @Test
  void theDefenderOfAnAirBattleCanBeAskedToRetreat() {
    final List<LargestRoll> rolls =
        newLargestRolls(BattleType.AIR_BATTLE, "Karelia S.S.R.", Set.of(Side.DEFENSE))
            .of(germans, units(germans, "fighter", 1), russians, units(russians, "fighter", 1));

    assertThat(rolls)
        .allSatisfy(
            roll -> assertThat(roll.questions()).anyMatch(q -> !q.getDestinations().isEmpty()));
  }

  private List<LargestRoll> largestRolls(
      final String territory,
      final List<Unit> attackers,
      final List<Unit> defenders,
      final Set<Side> askedSides) {
    return newLargestRolls(BattleType.NORMAL, territory, askedSides)
        .of(germans, attackers, russians, defenders);
  }

  private LargestRolls newLargestRolls(
      final BattleType battleType, final String territoryName, final Set<Side> askedSides) {
    final Territory territory = territory(territoryName, gameData);
    return new LargestRolls(
        gameData,
        battleType,
        territory,
        askedSides,
        new BattleStrengths(gameData, battleType, territory));
  }

  private List<Unit> units(final GamePlayer owner, final String type, final int count) {
    return new ArrayList<>(
        gameData.getUnitTypeList().getUnitTypeOrThrow(type).create(count, owner));
  }
}
