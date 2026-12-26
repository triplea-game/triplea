package games.strategy.triplea.delegate.battle.steps;

import static games.strategy.triplea.delegate.GameDataTestUtil.italians;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.submarine;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.battle.BattleState.Side.DEFENSE;
import static games.strategy.triplea.delegate.battle.BattleState.Side.OFFENSE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.StepDescription;
import games.strategy.triplea.delegate.battle.BattleTracker;
import games.strategy.triplea.delegate.battle.MustFightBattle;
import games.strategy.triplea.delegate.battle.MustFightBattle.ReturnFire;
import games.strategy.triplea.delegate.battle.steps.fire.FireRoundState;
import games.strategy.triplea.delegate.battle.steps.fire.FiringGroup;
import games.strategy.triplea.delegate.battle.steps.fire.MainDiceRoller;
import games.strategy.triplea.delegate.battle.steps.fire.MarkCasualties;
import games.strategy.triplea.delegate.battle.steps.fire.NavalBombardment.BombardmentCasualtySelector;
import games.strategy.triplea.delegate.battle.steps.fire.NavalBombardment.BombardmentDiceRoller;
import games.strategy.triplea.delegate.battle.steps.fire.RollDiceStep;
import games.strategy.triplea.delegate.battle.steps.fire.SelectCasualties;
import games.strategy.triplea.delegate.battle.steps.fire.SelectMainBattleCasualties;
import games.strategy.triplea.delegate.battle.steps.fire.aa.AaFireAndCasualtyStep.AaDiceRoller;
import games.strategy.triplea.delegate.battle.steps.fire.aa.AaFireAndCasualtyStep.SelectAaCasualties;
import games.strategy.triplea.delegate.battle.steps.fire.air.AirAttackVsNonSubsStep;
import games.strategy.triplea.delegate.battle.steps.fire.firststrike.ClearFirstStrikeCasualties;
import games.strategy.triplea.delegate.battle.steps.fire.firststrike.DefensiveFirstStrike;
import games.strategy.triplea.delegate.battle.steps.fire.firststrike.OffensiveFirstStrike;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.function.BiFunction;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

class BattleStepKindTest extends AbstractClientSettingTestCase {
  private final GameData gameData = TestMapGameData.MINIMAP.getGameData();
  private final MustFightBattle battle =
      new MustFightBattle(
          territory("sea zone 1", gameData), russians(gameData), gameData, new BattleTracker());
  private final List<Unit> russianSub = submarine(gameData).create(1, russians(gameData));
  private final List<Unit> italianSub = submarine(gameData).create(1, italians(gameData));
  private final FiringGroup firingGroup =
      FiringGroup.groupBySuicideOnHit("units", russianSub, italianSub).get(0);
  private final FireRoundState fireRoundState = new FireRoundState();

  private BattleStep createAgain(final BattleStep step) {
    final StepDescription description = step.describe();
    return BattleStepKind.valueOf(description.name()).create(battle, battle, description);
  }

  @Test
  void everyStepOfARoundIsCreatedAgainFromItsDescription() {
    assertThat(BattleStep.getAll(battle, battle))
        .allSatisfy(
            step -> {
              final BattleStep created = createAgain(step);
              assertThat(created).hasSameClassAs(step);
              assertThat(created.describe()).isEqualTo(step.describe());
            });
  }

  @Test
  void firstStrikeStepsKeepTheirStateWhenTheUnitsThatDecidedItAreDead() {
    battle.setUnits(italianSub, russianSub, List.of(), italians(gameData), List.of());
    final BattleStep offensive = new OffensiveFirstStrike(battle, battle);
    final BattleStep defensive = new DefensiveFirstStrike(battle, battle);
    final BattleStep clear = new ClearFirstStrikeCasualties(battle, battle);

    battle.setUnits(List.of(), List.of(), List.of(), italians(gameData), List.of());

    assertThat(createAgain(offensive).describe().arguments()).containsExactly("FIRST_STRIKE");
    assertThat(createAgain(defensive).describe().arguments()).containsExactly("FIRST_STRIKE");
    assertThat(createAgain(clear).describe().arguments())
        .containsExactly("SNEAK_ATTACK", "SNEAK_ATTACK");
  }

  static Stream<Arguments> diceRollers() {
    return Stream.of(
        arguments("MAIN", new MainDiceRoller()),
        arguments("MAIN_WITH_OWN_SAME_LUCK_DIE", MainDiceRoller.withOwnSameLuckDie()),
        arguments("AA", new AaDiceRoller()),
        arguments("BOMBARDMENT", new BombardmentDiceRoller()));
  }

  @ParameterizedTest
  @MethodSource("diceRollers")
  void rollIsCreatedAgainWithItsDiceRollerAndFiringGroup(
      final String name, final BiFunction<IDelegateBridge, RollDiceStep, DiceRoll> diceRoller) {
    final RollDiceStep created =
        (RollDiceStep)
            createAgain(new RollDiceStep(battle, DEFENSE, firingGroup, fireRoundState, diceRoller));

    assertThat(created.describe().arguments()).containsExactly("DEFENSE", name);
    assertThat(created.getFiringGroup()).isSameAs(firingGroup);
  }

  static Stream<Arguments> casualtySelectors() {
    return Stream.of(
        arguments("MAIN", new SelectMainBattleCasualties()),
        arguments("AA", new SelectAaCasualties()),
        arguments("BOMBARDMENT", new BombardmentCasualtySelector()));
  }

  @ParameterizedTest
  @MethodSource("casualtySelectors")
  void selectionIsCreatedAgainWithItsSelectorAndWhatItShares(
      final String name,
      final BiFunction<IDelegateBridge, SelectCasualties, CasualtyDetails> casualtySelector) {
    final SelectCasualties created =
        (SelectCasualties)
            createAgain(
                new SelectCasualties(
                    battle, DEFENSE, firingGroup, fireRoundState, casualtySelector));

    assertThat(created.describe().arguments()).containsExactly("DEFENSE", name);
    assertThat(created.getFiringGroup()).isSameAs(firingGroup);
    assertThat(created.getFireRoundState()).isSameAs(fireRoundState);
  }

  @ParameterizedTest
  @CsvSource({"ALL, ALL", "SUBS, SUBS", "NONE, NONE", ", ALL"})
  void markingIsCreatedAgainWithItsReturnFire(final ReturnFire returnFire, final String name) {
    final BattleStep created =
        createAgain(
            new MarkCasualties(battle, battle, OFFENSE, firingGroup, fireRoundState, returnFire));

    assertThat(created.describe().arguments()).containsExactly("OFFENSE", name);
  }

  @Test
  void stepThatOnlyOldSavesHoldHasNoDescription() {
    final BattleStep step = new AirAttackVsNonSubsStep(battle);

    assertThatThrownBy(step::describe).isInstanceOf(IllegalStateException.class);
  }
}
