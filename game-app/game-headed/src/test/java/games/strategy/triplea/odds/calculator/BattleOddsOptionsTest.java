package games.strategy.triplea.odds.calculator;

import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.LossOrder;
import games.strategy.triplea.odds.calculator.BattleOddsOptions.Option;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class BattleOddsOptionsTest extends AbstractClientSettingTestCase {
  private static final BattleOddsOptions EVERY_OPTION =
      new BattleOddsOptions(true, 2, 3, true, LossOrder.AIR_LAST, LossOrder.DEFAULT);

  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final Territory karelia = gameData.getMap().getTerritoryOrNull("Karelia S.S.R.");

  @Test
  void planesLastNamesEveryOtherTypeCheapestFirst() {
    final List<Unit> attacking = new ArrayList<>(fighter(gameData).create(1, germans(gameData)));
    attacking.addAll(armour(gameData).create(1, germans(gameData)));
    attacking.addAll(infantry(gameData).create(2, germans(gameData)));

    assertThat(
            EVERY_OPTION
                .toggled(Option.KEEP_ONE_ATTACKING_LAND_UNIT)
                .attackerOrderOfLosses(battle(attacking, false), gameData))
        .hasValue("*^infantry;*^armour");
  }

  @Test
  void planesLastStillKeepsOneLandUnitWhenThatIsTicked() {
    final List<Unit> attacking = new ArrayList<>(fighter(gameData).create(2, germans(gameData)));
    attacking.addAll(armour(gameData).create(1, germans(gameData)));
    attacking.addAll(infantry(gameData).create(1, germans(gameData)));

    // the strongest land unit goes down after the planes
    assertThat(EVERY_OPTION.attackerOrderOfLosses(battle(attacking, false), gameData))
        .hasValue("*^infantry;*^armour;*^fighter;1^armour");
  }

  @Test
  void eachBattleShowsOnlyTheOptionsThatChangeHowItIsFought() {
    assertThat(
            BattleOddsOptions.optionsFor(
                battle(infantry(gameData).create(1, germans(gameData)), false)))
        .containsExactlyInAnyOrder(Option.values());
    assertThat(
            BattleOddsOptions.optionsFor(
                battle(infantry(gameData).create(1, germans(gameData)), true)))
        .containsExactlyInAnyOrder(
            Option.ATTACKER_LOSS_ORDER,
            Option.DEFENDER_LOSS_ORDER,
            Option.KEEP_ONE_ATTACKING_LAND_UNIT);
    assertThat(
            BattleOddsOptions.optionsFor(
                battle(fighter(gameData).create(2, germans(gameData)), false)))
        .containsExactlyInAnyOrder(
            Option.ATTACKER_LOSS_ORDER,
            Option.DEFENDER_LOSS_ORDER,
            Option.RETREAT_AFTER_ROUND,
            Option.RETREAT_WHEN_UNITS_LEFT);
  }

  @Test
  void tanksLastNamesEveryOtherTypeCheapestFirstPlanesIncluded() {
    final List<Unit> attacking = new ArrayList<>(fighter(gameData).create(1, germans(gameData)));
    attacking.addAll(armour(gameData).create(1, germans(gameData)));
    attacking.addAll(infantry(gameData).create(2, germans(gameData)));

    assertThat(
            EVERY_OPTION
                .withAttackerLossOrder(LossOrder.TANKS_LAST)
                .attackerOrderOfLosses(battle(attacking, false), gameData))
        .hasValue("*^infantry;*^fighter");
  }

  @Test
  void anArmyOfOnlyTanksHasNothingToLoseFirst() {
    assertThat(
            EVERY_OPTION
                .withAttackerLossOrder(LossOrder.TANKS_LAST)
                .attackerOrderOfLosses(
                    battle(armour(gameData).create(2, germans(gameData)), false), gameData))
        .isEmpty();
  }

  @Test
  void cardsStartFromTheSavedHabitsAndNeverRetreat() {
    ClientSetting.popupKeepOneAttackingLandUnit.setValue(true);
    ClientSetting.popupAttackerLossOrder.setValue("TANKS_LAST");

    assertThat(BattleOddsOptions.defaults())
        .isEqualTo(
            new BattleOddsOptions(
                false,
                BattleOddsOptions.NEVER,
                BattleOddsOptions.NEVER,
                true,
                LossOrder.TANKS_LAST,
                LossOrder.DEFAULT));
  }

  @Test
  void anUnknownSavedOrderMeansTheDefaultOrder() {
    ClientSetting.popupAttackerLossOrder.setValue("SOMETHING_OLD");

    assertThat(BattleOddsOptions.defaults().attackerLossOrder()).isEqualTo(LossOrder.DEFAULT);
  }

  @Test
  void theDefenderHasItsOwnOrderOfLosses() {
    final List<Unit> defending = new ArrayList<>(fighter(gameData).create(1, russians(gameData)));
    defending.addAll(infantry(gameData).create(2, russians(gameData)));
    final PendingBattleSetup battle =
        new PendingBattleSetup(
            karelia,
            germans(gameData),
            russians(gameData),
            infantry(gameData).create(1, germans(gameData)),
            defending,
            List.of(),
            List.of(),
            false);

    assertThat(
            EVERY_OPTION
                .withDefenderLossOrder(LossOrder.AIR_LAST)
                .defenderOrderOfLosses(battle, gameData))
        .hasValue("*^infantry");
    assertThat(EVERY_OPTION.defenderOrderOfLosses(battle, gameData)).isEmpty();
  }

  @Test
  void theDefaultOrderOfLossesLeavesItToTheCalculator() {
    assertThat(
            BattleOddsOptions.defaults()
                .attackerOrderOfLosses(
                    battle(infantry(gameData).create(1, germans(gameData)), false), gameData))
        .isEmpty();
  }

  @Test
  void troopsThatLandedFromTheSeaFightWithoutRetreating() {
    final BattleOddsOptions fought =
        EVERY_OPTION.forBattle(battle(infantry(gameData).create(2, germans(gameData)), true));

    assertThat(fought)
        .isEqualTo(
            new BattleOddsOptions(
                false,
                BattleOddsOptions.NEVER,
                BattleOddsOptions.NEVER,
                true,
                LossOrder.AIR_LAST,
                LossOrder.DEFAULT));
  }

  @Test
  void planesOnTheirOwnDoNotRetreatBecauseOnlyAirIsLeft() {
    final BattleOddsOptions fought =
        EVERY_OPTION.forBattle(battle(fighter(gameData).create(2, germans(gameData)), false));

    assertThat(fought.retreatWhenOnlyAirLeft()).isFalse();
    assertThat(fought.retreatAfterRound()).isEqualTo(2);
  }

  @Test
  void landAndAirKeepEveryOption() {
    final List<Unit> attacking = new ArrayList<>(fighter(gameData).create(1, germans(gameData)));
    attacking.addAll(infantry(gameData).create(1, germans(gameData)));

    assertThat(EVERY_OPTION.forBattle(battle(attacking, false))).isEqualTo(EVERY_OPTION);
  }

  private PendingBattleSetup battle(final List<Unit> attacking, final boolean amphibious) {
    return new PendingBattleSetup(
        karelia,
        germans(gameData),
        russians(gameData),
        attacking,
        infantry(gameData).create(2, russians(gameData)),
        List.of(),
        List.of(),
        amphibious);
  }

  @Test
  void savedOptionsAreReadBack() {
    assertThat(BattleOddsOptions.fromText(EVERY_OPTION.toText())).hasValue(EVERY_OPTION);
    assertThat(BattleOddsOptions.fromText("something old")).isEmpty();
    assertThat(BattleOddsOptions.fromText("true,x,3,true,DEFAULT,DEFAULT")).isEmpty();
  }
}
