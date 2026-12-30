package games.strategy.triplea.ui.panels.map;

import static games.strategy.triplea.delegate.GameDataTestUtil.aaGun;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.Die;
import games.strategy.triplea.delegate.Die.DieType;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.panels.map.BattleCard.DiceRow;
import games.strategy.triplea.ui.panels.map.BattleCard.Phase;
import games.strategy.triplea.ui.panels.map.BattleCard.Roll;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class BattleCardTest extends AbstractClientSettingTestCase {
  private static final String ATTACKER_FIRES = "Russians select casualties";
  private static final String DEFENDER_FIRES = "Germans select casualties";

  private final Unit tank = mock(Unit.class);
  private final Unit infantry = mock(Unit.class);
  private final Unit defendingInfantry = mock(Unit.class);
  private final BattleCard card = newCard(false);

  BattleCardTest() {
    card.setSteps(List.of(ATTACKER_FIRES, DEFENDER_FIRES));
  }

  private BattleCard newCard(final boolean bombingRaid) {
    return new BattleCard(
        mock(Territory.class),
        "Germans",
        "Russians",
        List.of(tank, infantry),
        List.of(defendingInfantry),
        Map.of(tank, 0, infantry, 0, defendingInfantry, 0),
        bombingRaid,
        (side, units) -> 3 * units.size());
  }

  @Test
  void aRollGetsARowForEachPowerThatFired() {
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(3, true), die(1, false), die(3, false)), 0);

    final Roll roll = card.shownRoll().orElseThrow();
    assertThat(roll.rows()).extracting(DiceRow::rolledAt).containsExactly(1, 3);
    assertThat(roll.rows()).extracting(row -> row.dice().size()).containsExactly(1, 2);
    assertThat(roll.hits()).isEqualTo(1);
  }

  @Test
  void unitsWithoutPowerGetNoDice() {
    card.roll(
        Side.DEFENSE,
        null,
        new DiceRoll(
            List.of(new Die(0, 0, DieType.MISS), new Die(0, 2, DieType.HIT)), 1, 1, "Russians"),
        0);

    assertThat(card.shownRoll().orElseThrow().rows())
        .extracting(BattleCard.DiceRow::rolledAt)
        .containsExactly(2);
  }

  @Test
  void upToTwentyDiceAreShownAndMoreAreCounted() {
    card.roll(
        Side.OFFENSE,
        ATTACKER_FIRES,
        roll(
            Stream.concat(
                    Collections.nCopies(20, die(1, false)).stream(),
                    Stream.concat(
                        Collections.nCopies(7, die(3, true)).stream(),
                        Collections.nCopies(14, die(3, false)).stream()))
                .toArray(Die[]::new)),
        0);

    final List<DiceRow> rows = card.shownRoll().orElseThrow().rows();
    assertThat(rows).extracting(DiceRow::isCounted).containsExactly(false, true);
    assertThat(rows.getLast().hits()).isEqualTo(7);
  }

  @Test
  void lowLuckHitsWithoutADieCount() {
    card.roll(
        Side.OFFENSE, ATTACKER_FIRES, new DiceRoll(List.of(die(2, true)), 4, 4, "Germans"), 0);

    assertThat(card.shownRoll().orElseThrow().hits()).isEqualTo(4);
  }

  @Test
  void lossesWaitForTheDiceToLand() {
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(3, true)), 0);
    card.lose(Side.DEFENSE, List.of(defendingInfantry), 10);

    card.advance(BattleCard.DICE_LAND_MS - 1);
    assertThat(card.unitsLost(Side.DEFENSE)).isZero();
    assertThat(card.attackerTuvSwing()).isZero();

    card.advance(BattleCard.DICE_LAND_MS);
    assertThat(card.unitsLost(Side.DEFENSE)).isEqualTo(1);
    assertThat(card.unitsLeft(Side.DEFENSE)).isZero();
    assertThat(card.attackerTuvSwing()).isEqualTo(3);
  }

  @Test
  void theResultOfDiceThatDoNotSpinShowsAtOnce() {
    ClientSetting.spinBattleDice.setValue(false);

    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(3, true)), 10);
    card.lose(Side.DEFENSE, List.of(defendingInfantry), 10);

    assertThat(card.isSpinning(10)).isFalse();
    assertThat(card.unitsLost(Side.DEFENSE)).isEqualTo(1);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void sureHitsWithoutADieLandWhenTheyAreReported(final boolean spin) {
    ClientSetting.spinBattleDice.setValue(spin);

    card.roll(Side.OFFENSE, ATTACKER_FIRES, new DiceRoll(List.of(), 2, 2, "Germans"), 1000);

    assertThat(card.getLandsAt()).isEqualTo(1000);
  }

  @Test
  void theTuvOfEachSideFollowsItsUnits() {
    card.lose(Side.OFFENSE, List.of(tank), 0);
    card.lose(Side.OFFENSE, List.of(tank), 1);

    assertThat(card.unitsLost(Side.OFFENSE)).as("reported twice, lost once").isEqualTo(1);
    assertThat(card.tuvLost(Side.OFFENSE)).isEqualTo(3);
    assertThat(card.tuvLost(Side.DEFENSE)).isZero();
    assertThat(card.attackerTuvSwing()).isEqualTo(-3);
  }

  @Test
  void theNextRollDoesNotWaitForTheOneBefore() {
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(3, true)), 0);
    card.lose(Side.DEFENSE, List.of(defendingInfantry), 1);
    card.roll(Side.DEFENSE, DEFENDER_FIRES, roll(die(2, false)), 2);

    assertThat(card.unitsLost(Side.DEFENSE)).isEqualTo(1);
    assertThat(card.shownRoll()).map(Roll::side).contains(Side.DEFENSE);
  }

  @Test
  void aStepThatComesAgainStartsANewRound() {
    fightTwoRounds();

    assertThat(card.latestRound()).isEqualTo(2);
  }

  @Test
  void backHoldsAnEarlierRollWithItsLossesAndTotals() {
    fightTwoRounds();
    card.lose(Side.DEFENSE, List.of(defendingInfantry), 5000);

    card.goBack(5000);
    card.roll(Side.DEFENSE, DEFENDER_FIRES, roll(die(2, false)), 6000);

    assertThat(card.shownRound()).as("the battle went on").isEqualTo(1);
    assertThat(card.shownRoll()).map(Roll::side).contains(Side.DEFENSE);
    assertThat(card.lostToShownRoll()).containsExactly(infantry);
    assertThat(card.attackerTuvSwing()).isEqualTo(-3);
    assertThat(card.unitsLost(Side.DEFENSE)).isZero();
    assertThat(card.unitsLeft(Side.DEFENSE)).isEqualTo(1);

    card.goBack(6000);
    assertThat(card.shownRoll()).map(Roll::side).contains(Side.OFFENSE);
    assertThat(card.attackerTuvSwing()).isZero();
  }

  @Test
  void forwardToTheLatestRollFollowsTheBattleAgain() {
    fightTwoRounds();
    card.goBack(5000);

    card.goForward(5000);
    card.roll(Side.DEFENSE, DEFENDER_FIRES, roll(die(2, false)), 6000);

    assertThat(card.isHeld()).isFalse();
    assertThat(card.shownRoll()).map(Roll::side).contains(Side.DEFENSE);
  }

  @Test
  void backAfterTheBattleStartsWithItsLastRoll() {
    fightTwoRounds();
    card.end("Germans win", 5000);
    card.advance(5000);
    assertThat(card.shownRoll()).isEmpty();

    card.goBack(5000);
    assertThat(card.shownRound()).isEqualTo(2);
    card.goBack(5000);
    assertThat(card.shownRound()).isEqualTo(1);

    card.goForward(5000);
    assertThat(card.isHeld()).isTrue();
    card.goForward(5000);
    assertThat(card.isHeld()).isFalse();
  }

  @Test
  void theStepBeforeTheFirstRollHasAllUnits() {
    fightTwoRounds();
    card.end("Germans win", 5000);
    card.advance(5000);
    assertThat(card.unitsLeft(Side.OFFENSE)).isEqualTo(1);

    for (int i = 0; i < 4; i++) {
      card.goBack(5000);
    }

    assertThat(card.isAtOpening()).isTrue();
    assertThat(card.canGoBack()).isFalse();
    assertThat(card.unitsLeft(Side.OFFENSE)).isEqualTo(2);
    assertThat(card.getEarlierUnitsOnMap().orElseThrow()).containsKey(infantry);
  }

  @Test
  void aBattleWithoutARollCanBeSeenAsItBegan() {
    card.end("Germans win", 0);
    card.advance(0);
    assertThat(card.isAtOpening()).isFalse();

    card.goBack(0);
    assertThat(card.isAtOpening()).isTrue();
    card.goForward(0);
    assertThat(card.isHeld()).isFalse();
  }

  @Test
  void aRoundAtATimeGoesToItsFirstRoll() {
    fightTwoRounds();
    card.roll(Side.DEFENSE, DEFENDER_FIRES, roll(die(2, false)), 5000);

    card.goBackRound(6000);
    assertThat(card.shownRound()).isEqualTo(1);
    assertThat(card.shownRoll()).isPresent();
    card.goBackRound(6000);
    assertThat(card.isAtOpening()).isTrue();
    assertThat(card.canGoBack()).isFalse();

    card.goForwardRound(6000);
    assertThat(card.shownRound()).isEqualTo(1);
    card.goForwardRound(6000);
    assertThat(card.shownRound()).isEqualTo(2);
    assertThat(card.shownRoll()).map(Roll::side).contains(Side.OFFENSE);
    card.goForwardRound(6000);
    assertThat(card.isHeld()).isFalse();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "Russians select casualties | GENERAL",
        "Russians select units fighter casualties | GENERAL",
        "Russians select air vs non subs casualties | GENERAL",
        "Attackers Fire | GENERAL",
        "Russians select first strike units casualties | FIRST_STRIKE",
        "Russians select naval bombardment casualties | BOMBARDMENT",
        "Germans select AA casualties | AA",
      })
  void theStepTellsWhatTheRollIsFor(final String step, final Phase.Kind kind) {
    assertThat(Phase.of(step).kind()).isEqualTo(kind);
  }

  @Test
  void gunsKeepTheNameTheMapGivesThem() {
    assertThat(Phase.of(" select Flak casualties").aaType()).isEqualTo("Flak");
  }

  private void fightTwoRounds() {
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(3, false)), 0);
    card.roll(Side.DEFENSE, DEFENDER_FIRES, roll(die(2, true)), 1000);
    card.lose(Side.OFFENSE, List.of(infantry), 2000);
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(3, false)), 3000);
  }

  @Test
  void theCardFadesByItselfAfterTheBattle() {
    card.end("Germans win", 0);

    assertThat(card.opacity(BattleCard.STAY_MS)).isEqualTo(1);
    assertThat(card.opacity(BattleCard.STAY_MS + BattleCard.FADE_MS / 2)).isBetween(0.4, 0.6);
    assertThat(card.isGone(BattleCard.STAY_MS + BattleCard.FADE_MS)).isTrue();
  }

  @Test
  void aKeptCardBecomesABadgeUntilTheBattlePhaseEnds() {
    fightTwoRounds();
    card.keep();
    card.end("Germans win", 4000);
    card.advance(4000 + BattleCard.STAY_MS);

    assertThat(card.isBadge()).isTrue();
    assertThat(card.opacity(900_000)).isEqualTo(1);
    assertThat(card.isGone(900_000)).isFalse();

    card.release(900_000);
    assertThat(card.isGone(900_000)).isTrue();
  }

  @Test
  void aBadgeOpensAtTheLastRollAndCanBeClosedAgain() {
    fightTwoRounds();
    card.keep();
    card.end("Germans win", 4000);
    card.advance(4000 + BattleCard.STAY_MS);

    card.openAgain();
    card.advance(900_000);
    assertThat(card.isBadge()).isFalse();
    assertThat(card.isHeld()).isTrue();
    assertThat(card.isGone(900_000)).isFalse();
    assertThat(card.canGoBack()).isTrue();

    card.close();
    assertThat(card.isBadge()).isTrue();
    assertThat(card.isHeld()).isFalse();
  }

  @Test
  void laterChangesInTheGameDoNotChangeABattleThatIsOver() {
    final GamePlayer russians = mock(GamePlayer.class);
    when(defendingInfantry.getOwner()).thenReturn(russians);
    final BattleCard card = newCard(false);
    card.keep();
    final AtomicInteger strengthNow = new AtomicInteger(1);
    card.setStrengths(
        (side, units, enemies, supported) ->
            units.stream()
                .collect(
                    Collectors.toMap(
                        unit -> unit,
                        unit ->
                            new BattleCard.UnitStrength(
                                strengthNow.get(), 1, strengthNow.get(), Map.of(), Map.of()))));
    card.roll(Side.DEFENSE, DEFENDER_FIRES, roll(die(2, true)), 0);
    card.lose(Side.OFFENSE, List.of(tank), 1000);
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(1, true)), 1000);
    card.lose(Side.DEFENSE, List.of(defendingInfantry), 2000);
    card.end("Germans win", 3000);
    card.advance(60_000);

    strengthNow.set(5);
    when(defendingInfantry.getOwner()).thenReturn(mock(GamePlayer.class));
    card.openAgainAtOpening();
    assertThat(card.powerLeft(Side.OFFENSE)).isEqualTo(2);
    card.goForward(60_000);

    assertThat(card.startingPower(Side.OFFENSE)).isEqualTo(2);
    assertThat(card.powerLeft(Side.OFFENSE)).isEqualTo(1);
    assertThat(card.powerLeft(Side.DEFENSE)).isEqualTo(1);
    assertThat(card.ownerOf(defendingInfantry).getOwner()).isEqualTo(russians);
  }

  @Test
  void whatIsLeftFollowsTheShownRollAndThePickedLosses() {
    card.setStrengths(
        (side, units, enemies, supported) ->
            units.stream()
                .collect(
                    Collectors.toMap(
                        unit -> unit,
                        unit ->
                            new BattleCard.UnitStrength(
                                unit == tank ? 3 : 1,
                                1,
                                unit == tank ? 3 : 1,
                                Map.of(),
                                Map.of()))));
    assertThat(card.powerLeft(Side.OFFENSE)).isEqualTo(4);
    final int startingTuv = card.tuvLeft(Side.OFFENSE);

    card.roll(Side.DEFENSE, DEFENDER_FIRES, roll(die(2, true)), 0);
    card.lose(Side.OFFENSE, List.of(tank), 1000);
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(1, true)), 1000);
    card.lose(Side.DEFENSE, List.of(defendingInfantry), 2000);
    assertThat(card.powerLeft(Side.OFFENSE)).isEqualTo(1);
    assertThat(card.powerLeft(Side.DEFENSE)).isZero();
    assertThat(card.tuvLeft(Side.OFFENSE))
        .isEqualTo(startingTuv - card.tuvLost(Side.OFFENSE))
        .isPositive();

    card.goBack(3000);
    assertThat(card.powerLeft(Side.DEFENSE)).isEqualTo(1);
  }

  @Test
  void aCostlyWinHasANegativeSwingAlsoWhileLookingBack() {
    card.roll(Side.OFFENSE, null, roll(die(1, true)), 0);
    card.lose(Side.DEFENSE, List.of(defendingInfantry), 0);
    card.roll(Side.DEFENSE, null, roll(die(1, true)), 10_000);
    card.lose(Side.OFFENSE, List.of(tank, infantry), 10_000);
    card.end("Germans win", 20_000);
    assertThat(card.finalTuvSwing(Side.OFFENSE)).isEqualTo(-3);
    assertThat(card.finalTuvSwing(Side.DEFENSE)).isEqualTo(3);

    card.goBack(30_000);
    card.goBack(30_000);
    assertThat(card.attackerTuvSwing()).isEqualTo(3);
    assertThat(card.finalTuvSwing(Side.OFFENSE)).isEqualTo(-3);
  }

  @Test
  void theWinnerIsTheOneTheGameNames() {
    card.lose(Side.OFFENSE, List.of(tank, infantry), 0);
    card.lose(Side.DEFENSE, List.of(defendingInfantry), 0);
    card.end("Russians win", 0);
    assertThat(card.getWinner()).as("both wiped out").contains(Side.DEFENSE);
  }

  @Test
  void aSideThatRetreatedLoses() {
    // the units are only named when some stay to fight
    card.say("Germans retreats all units to Poland", 0);
    card.end("Russians win", 0);
    assertThat(card.getWinner()).contains(Side.DEFENSE);
  }

  @Test
  void aSideThatRetreatedFromAnAirBattleLoses() {
    card.say("Russians retreats all units to Karelia", 0);
    card.end("Air Battle over", 0);
    assertThat(card.getWinner()).contains(Side.OFFENSE);
  }

  @Test
  void anAirBattleIsWonByTheSideThatHasFightersLeft() {
    final GameData data = TestMapGameData.REVISED.getGameData();
    final List<Unit> attackers = infantry(data).create(1, germans(data));
    final List<Unit> defenders = infantry(data).create(1, russians(data));
    final List<Unit> guns = aaGun(data).create(1, russians(data));
    final BattleCard battle =
        new BattleCard(
            mock(Territory.class),
            "Germans",
            "Russians",
            attackers,
            Stream.concat(defenders.stream(), guns.stream()).toList(),
            Map.of(),
            false,
            (side, units) -> 0);
    battle.end("Air Battle over", 0);
    assertThat(battle.getWinner()).isEmpty();

    battle.lose(Side.DEFENSE, defenders, 0);

    assertThat(guns).allMatch(Matches.unitIsInfrastructure());
    assertThat(battle.getWinner()).contains(Side.OFFENSE);
  }

  @Test
  void aCardOpenedAgainStaysAfterTheBattlePhaseUntilItIsClosed() {
    fightTwoRounds();
    card.keep();
    card.end("Germans win", 4000);
    card.advance(4000 + BattleCard.STAY_MS);
    card.openAgain();

    card.release(50_000);
    card.release(55_000);
    card.advance(500_000);
    assertThat(card.isGone(500_000)).isFalse();

    card.close();
    assertThat(card.isGone(500_000)).isTrue();
  }

  @Test
  void aCardHeldAtTheEndOfTheBattlePhaseStaysUntilItIsClosed() {
    fightTwoRounds();
    card.keep();
    card.goBack(4000);
    card.end("Germans win", 4000);

    card.release(4000);
    card.advance(500_000);
    assertThat(card.isGone(500_000)).isFalse();

    card.close();
    assertThat(card.isGone(500_000)).isTrue();
  }

  @Test
  void theCardStaysWhileTheMouseIsOnIt() {
    card.end("Germans win", 0);
    card.setHovered(true, 0);

    card.advance(60_000);

    assertThat(card.opacity(60_000)).isEqualTo(1);
    assertThat(card.isGone(60_000 + BattleCard.STAY_MS + BattleCard.FADE_MS)).isTrue();
  }

  @Test
  void aCardAtRestIsNotDrawnAgain() {
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(3, true)), 0);
    assertThat(card.advance(100)).isTrue();

    assertThat(card.advance(1000)).as("the landed dice").isTrue();
    assertThat(card.advance(1100)).isFalse();
  }

  @Test
  void aRaidOnSeveralUnitsRollsItsDiceOnceAndAddsUpTheDamage() {
    final BattleCard raid = newCard(true);
    final List<Die> dice = List.of(new Die(3), new Die(1));

    raid.bomb(dice, 4, 0);
    raid.bomb(dice, 2, 1);
    raid.advance(2000);

    assertThat(raid.shownRoll()).isPresent();
    assertThat(raid.getBombingDamage()).isEqualTo(6);
    assertThat(raid.sides()).containsExactly(Side.OFFENSE);
    raid.goBack(2000);
    assertThat(raid.isAtOpening()).as("all dice were one roll").isTrue();
  }

  private static Die die(final int rolledAt, final boolean hit) {
    return new Die(hit ? 0 : 5, rolledAt, hit ? DieType.HIT : DieType.MISS);
  }

  @Test
  void unitsThatTheSameHitsDestroyAreNotDamaged() {
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(3, true)), 0);
    card.damage(Side.DEFENSE, List.of(defendingInfantry), 1000);
    card.advance(1000);
    assertThat(card.damagedInShownRoll()).containsExactly(defendingInfantry);

    card.lose(Side.DEFENSE, List.of(defendingInfantry), 1000);
    card.advance(1000);
    assertThat(card.damagedInShownRoll()).isEmpty();
  }

  @Test
  void lookingBackShowsTheUnitsOfThatMoment() {
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(3, true)), 0);
    card.damage(Side.DEFENSE, List.of(defendingInfantry), 1000);
    card.roll(Side.DEFENSE, DEFENDER_FIRES, roll(die(2, true)), 1000);
    card.lose(Side.OFFENSE, List.of(tank), 2000);
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(1, true)), 2000);
    card.lose(Side.DEFENSE, List.of(defendingInfantry), 3000);
    assertThat(card.getEarlierUnitsOnMap()).as("the map is right").isEmpty();

    card.goBack(3000);
    assertThat(card.getEarlierUnitsOnMap()).contains(Map.of(infantry, 0, defendingInfantry, 1));
    card.goBack(3000);
    assertThat(card.getEarlierUnitsOnMap())
        .contains(Map.of(tank, 0, infantry, 0, defendingInfantry, 1));
    card.goForward(3000);
    card.goForward(3000);
    assertThat(card.getEarlierUnitsOnMap()).isEmpty();
  }

  @Test
  void lostUnitsLeaveTheMapWhenTheDiceLandAndNotWhenTheRoundEnds() {
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(3, true)), 0);
    card.lose(Side.DEFENSE, List.of(defendingInfantry), 0);
    assertThat(card.getLostUnitsOnMap()).as("the dice still spin").isEmpty();
    card.advance(1000);
    assertThat(card.getLostUnitsOnMap()).containsExactly(defendingInfantry);

    card.roll(Side.DEFENSE, DEFENDER_FIRES, roll(die(2, true)), 1000);
    card.lose(Side.OFFENSE, List.of(tank), 2000);
    assertThat(card.getLostUnitsOnMap()).containsExactlyInAnyOrder(defendingInfantry, tank);
    card.goBack(3000);
    assertThat(card.getLostUnitsOnMap()).as("the earlier units are drawn instead").isEmpty();
    card.goForward(3000);

    card.end("Germans win", 3000);
    assertThat(card.getLostUnitsOnMap()).as("the game took them off the map").isEmpty();
  }

  @Test
  void unitsThatLeaveTheBattleStayOnTheMap() {
    final Unit damagedTank = mock(Unit.class);
    when(damagedTank.getHits()).thenReturn(1, 2);
    card.change(Side.DEFENSE, List.of(defendingInfantry), List.of(), 0);
    card.change(Side.OFFENSE, List.of(tank), List.of(damagedTank), 0);
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(3, false)), 0);
    card.roll(Side.DEFENSE, DEFENDER_FIRES, roll(die(2, false)), 1000);
    card.goBack(2000);

    assertThat(card.unitsLeft(Side.DEFENSE)).isZero();
    assertThat(card.getEarlierUnitsOnMap())
        .contains(Map.of(damagedTank, 1, infantry, 0, defendingInfantry, 0));
  }

  @Test
  void unitsThatRetreatToAnotherTerritoryLeaveTheMapToo() {
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(3, false)), 0);
    card.retreat(List.of(tank), List.of(defendingInfantry), 1000);
    card.roll(Side.DEFENSE, DEFENDER_FIRES, roll(die(2, false)), 1000);
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(3, false)), 2000);
    card.goBack(3000);

    assertThat(card.unitsLeft(Side.OFFENSE)).isEqualTo(1);
    assertThat(card.unitsLeft(Side.DEFENSE)).isZero();
    assertThat(card.unitsLost(Side.OFFENSE)).isZero();
    assertThat(card.getEarlierUnitsOnMap()).contains(Map.of(tank, 0, infantry, 0));
  }

  @Test
  void unitsThatChangedLaterCountForTheEarlierRoll() {
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(3, false)), 0);
    card.roll(Side.DEFENSE, DEFENDER_FIRES, roll(die(2, false)), 1000);
    card.change(Side.DEFENSE, List.of(defendingInfantry), List.of(), 2000);
    assertThat(card.unitsLeft(Side.DEFENSE)).isZero();

    card.goBack(2000);

    assertThat(card.unitsLeft(Side.DEFENSE)).isEqualTo(1);
  }

  @Test
  void aQuestionIsHiddenWhileLookingBackAndGoneWhenTheBattleEnds() {
    card.roll(Side.OFFENSE, ATTACKER_FIRES, roll(die(3, false)), 0);
    card.roll(Side.DEFENSE, DEFENDER_FIRES, roll(die(2, false)), 1000);
    card.ask(BattleQuestion.builder().side(Side.OFFENSE).text("Germans retreat?").build(), 2000);
    assertThat(card.getShownQuestion()).isPresent();

    card.goBack(2000);
    assertThat(card.getShownQuestion()).isEmpty();
    assertThat(card.getOpenQuestion()).isPresent();

    card.end("Germans win", 2000);
    assertThat(card.getOpenQuestion()).isEmpty();
  }

  private static DiceRoll roll(final Die... dice) {
    final int hits = (int) Stream.of(dice).filter(die -> die.getType() == DieType.HIT).count();
    return new DiceRoll(List.of(dice), hits, hits, "Germans");
  }
}
