package games.strategy.triplea.delegate.battle.steps.fire;

import static games.strategy.triplea.delegate.battle.BattleState.UnitBattleFilter.ACTIVE;

import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.Properties;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.dice.RollDiceFactory;
import games.strategy.triplea.delegate.dice.calculator.RandomDiceGenerator;
import games.strategy.triplea.delegate.dice.calculator.SameLuckDiceGenerator;
import games.strategy.triplea.delegate.power.calculator.CombatValue;
import games.strategy.triplea.delegate.power.calculator.CombatValueBuilder;
import java.io.Serializable;
import java.util.function.BiFunction;
import lombok.AccessLevel;
import lombok.Getter;

/** Rolls dice for normal (basically, anything that isn't AA) dice requests */
public class MainDiceRoller
    implements BiFunction<IDelegateBridge, RollDiceStep, DiceRoll>, Serializable {
  private static final long serialVersionUID = 11934707918127558L;

  // false in saves made before this field existed, which is how those battles rolled
  @Getter(AccessLevel.PACKAGE)
  private final boolean ownSameLuckDie;

  public MainDiceRoller() {
    this(false);
  }

  private MainDiceRoller(final boolean ownSameLuckDie) {
    this.ownSameLuckDie = ownSameLuckDie;
  }

  /** Rolls that stay out of the die shared under Same Luck, eg: for first strike. */
  public static MainDiceRoller withOwnSameLuckDie() {
    return new MainDiceRoller(true);
  }

  @Override
  public DiceRoll apply(final IDelegateBridge bridge, final RollDiceStep step) {
    return RollDiceFactory.rollBattleDice(
        step.getFiringGroup().getFiringUnits(),
        step.getBattleState().getPlayer(step.getSide()),
        bridge,
        getAnnotation(step),
        buildCombatValue(step),
        diceGenerator(bridge, step));
  }

  private static String getAnnotation(final RollDiceStep step) {
    // Nobody reads the text of a simulated battle's dice
    return step.getBattleState().getStatus().isHeadless()
        ? ""
        : DiceRoll.getAnnotation(
            step.getFiringGroup().getFiringUnits(),
            step.getBattleState().getPlayer(step.getSide()),
            step.getBattleState().getBattleSite(),
            step.getBattleState().getStatus().getRound());
  }

  private RandomDiceGenerator diceGenerator(final IDelegateBridge bridge, final RollDiceStep step) {
    if (!ownSameLuckDie
        && Properties.getSameLuck(step.getBattleState().getGameData().getProperties())) {
      // Share the round's single remainder die between attacker and defender fire.
      return new SameLuckDiceGenerator(
          bridge::getRandom, step.getBattleState().getSameLuckDiePool());
    }
    return bridge::getRandom;
  }

  private static CombatValue buildCombatValue(final RollDiceStep step) {
    return CombatValueBuilder.mainCombatValue()
        .enemyUnits(step.getBattleState().filterUnits(ACTIVE, step.getSide().getOpposite()))
        .friendlyUnits(step.getBattleState().filterUnits(ACTIVE, step.getSide()))
        .side(step.getSide())
        .gameSequence(step.getBattleState().getGameData().getSequence())
        .supportAttachments(step.getBattleState().getGameData().getUnitTypeList().getSupportRules())
        .lhtrHeavyBombers(
            Properties.getLhtrHeavyBombers(step.getBattleState().getGameData().getProperties()))
        .gameDiceSides(step.getBattleState().getGameData().getDiceSides())
        .territoryEffects(step.getBattleState().getTerritoryEffects())
        .build();
  }
}
