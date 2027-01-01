package games.strategy.triplea.delegate.battle.steps;

import games.strategy.triplea.delegate.StepDescription;
import games.strategy.triplea.delegate.battle.BattleActions;
import games.strategy.triplea.delegate.battle.BattleState;
import games.strategy.triplea.delegate.battle.steps.change.CheckGeneralBattleEnd;
import games.strategy.triplea.delegate.battle.steps.change.CheckStalemateBattleEnd;
import games.strategy.triplea.delegate.battle.steps.change.ClearAaCasualties;
import games.strategy.triplea.delegate.battle.steps.change.ClearBombardmentCasualties;
import games.strategy.triplea.delegate.battle.steps.change.ClearGeneralCasualties;
import games.strategy.triplea.delegate.battle.steps.change.LandParatroopers;
import games.strategy.triplea.delegate.battle.steps.change.MarkNoMovementLeft;
import games.strategy.triplea.delegate.battle.steps.change.RemoveNonCombatants;
import games.strategy.triplea.delegate.battle.steps.change.RemoveUnprotectedUnits;
import games.strategy.triplea.delegate.battle.steps.change.RemoveUnprotectedUnitsGeneral;
import games.strategy.triplea.delegate.battle.steps.change.suicide.RemoveFirstStrikeSuicide;
import games.strategy.triplea.delegate.battle.steps.change.suicide.RemoveGeneralSuicide;
import games.strategy.triplea.delegate.battle.steps.fire.MarkCasualties;
import games.strategy.triplea.delegate.battle.steps.fire.NavalBombardment;
import games.strategy.triplea.delegate.battle.steps.fire.RollDiceStep;
import games.strategy.triplea.delegate.battle.steps.fire.SelectCasualties;
import games.strategy.triplea.delegate.battle.steps.fire.aa.DefensiveAaFire;
import games.strategy.triplea.delegate.battle.steps.fire.aa.OffensiveAaFire;
import games.strategy.triplea.delegate.battle.steps.fire.firststrike.ClearFirstStrikeCasualties;
import games.strategy.triplea.delegate.battle.steps.fire.firststrike.DefensiveFirstStrike;
import games.strategy.triplea.delegate.battle.steps.fire.firststrike.OffensiveFirstStrike;
import games.strategy.triplea.delegate.battle.steps.fire.general.DefensiveGeneral;
import games.strategy.triplea.delegate.battle.steps.fire.general.OffensiveGeneral;
import games.strategy.triplea.delegate.battle.steps.retreat.DefensiveSubsRetreat;
import games.strategy.triplea.delegate.battle.steps.retreat.OffensiveGeneralRetreat;
import games.strategy.triplea.delegate.battle.steps.retreat.OffensiveSubsRetreat;
import games.strategy.triplea.delegate.battle.steps.retreat.sub.SubmergeSubsVsOnlyAirStep;
import java.util.Arrays;
import java.util.function.BiFunction;
import lombok.AllArgsConstructor;

/**
 * The kinds of {@link BattleStep} a battle puts on its stack. A save can hold the names, so they
 * never change.
 */
@AllArgsConstructor
public enum BattleStepKind {
  OFFENSIVE_AA_FIRE(OffensiveAaFire.class, OffensiveAaFire::new),
  DEFENSIVE_AA_FIRE(DefensiveAaFire.class, DefensiveAaFire::new),
  CLEAR_AA_CASUALTIES(ClearAaCasualties.class, ClearAaCasualties::new),
  NAVAL_BOMBARDMENT(NavalBombardment.class, NavalBombardment::new),
  CLEAR_BOMBARDMENT_CASUALTIES(ClearBombardmentCasualties.class, ClearBombardmentCasualties::new),
  REMOVE_NON_COMBATANTS(RemoveNonCombatants.class, RemoveNonCombatants::new),
  LAND_PARATROOPERS(LandParatroopers.class, LandParatroopers::new),
  MARK_NO_MOVEMENT_LEFT(MarkNoMovementLeft.class, MarkNoMovementLeft::new),
  OFFENSIVE_SUBS_RETREAT(OffensiveSubsRetreat.class, OffensiveSubsRetreat::new),
  DEFENSIVE_SUBS_RETREAT(DefensiveSubsRetreat.class, DefensiveSubsRetreat::new),
  REMOVE_UNPROTECTED_UNITS(RemoveUnprotectedUnits.class, RemoveUnprotectedUnits::new),
  SUBMERGE_SUBS_VS_ONLY_AIR(SubmergeSubsVsOnlyAirStep.class, SubmergeSubsVsOnlyAirStep::new),
  OFFENSIVE_FIRST_STRIKE(OffensiveFirstStrike.class, OffensiveFirstStrike::create),
  DEFENSIVE_FIRST_STRIKE(DefensiveFirstStrike.class, DefensiveFirstStrike::create),
  CLEAR_FIRST_STRIKE_CASUALTIES(
      ClearFirstStrikeCasualties.class, ClearFirstStrikeCasualties::create),
  REMOVE_FIRST_STRIKE_SUICIDE(RemoveFirstStrikeSuicide.class, RemoveFirstStrikeSuicide::new),
  OFFENSIVE_GENERAL(OffensiveGeneral.class, OffensiveGeneral::new),
  DEFENSIVE_GENERAL(DefensiveGeneral.class, DefensiveGeneral::new),
  CLEAR_GENERAL_CASUALTIES(ClearGeneralCasualties.class, ClearGeneralCasualties::new),
  REMOVE_GENERAL_SUICIDE(RemoveGeneralSuicide.class, RemoveGeneralSuicide::new),
  REMOVE_UNPROTECTED_UNITS_GENERAL(
      RemoveUnprotectedUnitsGeneral.class, RemoveUnprotectedUnitsGeneral::new),
  CHECK_GENERAL_BATTLE_END(CheckGeneralBattleEnd.class, CheckGeneralBattleEnd::new),
  OFFENSIVE_GENERAL_RETREAT(OffensiveGeneralRetreat.class, OffensiveGeneralRetreat::new),
  CHECK_STALEMATE_BATTLE_END(CheckStalemateBattleEnd.class, CheckStalemateBattleEnd::new),
  ROLL_DICE(RollDiceStep.class, RollDiceStep::create),
  SELECT_CASUALTIES(SelectCasualties.class, SelectCasualties::create),
  MARK_CASUALTIES(MarkCasualties.class, MarkCasualties::create);

  private final Class<? extends BattleStep> stepClass;
  private final StepFactory stepFactory;

  BattleStepKind(
      final Class<? extends BattleStep> stepClass,
      final BiFunction<BattleState, BattleActions, BattleStep> constructor) {
    this(
        stepClass,
        (battleState, battleActions, description) -> constructor.apply(battleState, battleActions));
  }

  /** Returns the kind of this step. */
  static BattleStepKind of(final BattleStep step) {
    return Arrays.stream(values())
        .filter(kind -> kind.stepClass == step.getClass())
        .findAny()
        .orElseThrow(
            () -> new IllegalStateException("Step without a name: " + step.getClass().getName()));
  }

  /** Creates a step of this kind again, from the description that it gave of itself. */
  public BattleStep create(
      final BattleState battleState,
      final BattleActions battleActions,
      final StepDescription description) {
    return stepFactory.create(battleState, battleActions, description);
  }

  private interface StepFactory {
    BattleStep create(
        BattleState battleState, BattleActions battleActions, StepDescription description);
  }
}
