package games.strategy.triplea.delegate.battle.steps.fire;

import static games.strategy.triplea.delegate.battle.BattleState.UnitBattleFilter.ALIVE;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.FIRE_SUFFIX;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.UNITS;

import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.ExecutionStack;
import games.strategy.triplea.delegate.StepDescription;
import games.strategy.triplea.delegate.battle.BattleActions;
import games.strategy.triplea.delegate.battle.BattleState;
import games.strategy.triplea.delegate.battle.steps.BattleStep;
import games.strategy.triplea.delegate.battle.steps.BattleStepKind;
import games.strategy.triplea.delegate.battle.steps.fire.NavalBombardment.BombardmentDiceRoller;
import games.strategy.triplea.delegate.battle.steps.fire.aa.AaFireAndCasualtyStep.AaDiceRoller;
import java.util.List;
import java.util.function.BiFunction;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** Step where the dice are rolled for the firing units */
@RequiredArgsConstructor
public class RollDiceStep implements BattleStep {

  private static final long serialVersionUID = 3248059314449726590L;

  @Getter private final BattleState battleState;

  /** The side of the firing player */
  @Getter private final BattleState.Side side;

  @Getter private final FiringGroup firingGroup;

  private final FireRoundState fireRoundState;

  private final BiFunction<IDelegateBridge, RollDiceStep, DiceRoll> rollDice;

  /** The ways to roll the dice. A save can hold the names, so they never change. */
  @RequiredArgsConstructor
  private enum RollKind {
    MAIN(new MainDiceRoller()),
    MAIN_WITH_OWN_SAME_LUCK_DIE(MainDiceRoller.withOwnSameLuckDie()),
    AA(new AaDiceRoller()),
    BOMBARDMENT(new BombardmentDiceRoller());

    private final BiFunction<IDelegateBridge, RollDiceStep, DiceRoll> function;

    static RollKind of(final BiFunction<IDelegateBridge, RollDiceStep, DiceRoll> function) {
      return switch (function) {
        case MainDiceRoller main -> main.isOwnSameLuckDie() ? MAIN_WITH_OWN_SAME_LUCK_DIE : MAIN;
        case AaDiceRoller _ -> AA;
        case BombardmentDiceRoller _ -> BOMBARDMENT;
        default ->
            throw new IllegalStateException("Without a name: " + function.getClass().getName());
      };
    }
  }

  /** Creates a step again, from the description that it gave of itself. */
  public static RollDiceStep create(
      final BattleState battleState,
      final BattleActions battleActions,
      final StepDescription description) {
    return new RollDiceStep(
        battleState,
        BattleState.Side.valueOf(description.arguments().get(0)),
        description.getShared(FiringGroup.class),
        description.getShared(FireRoundState.class),
        RollKind.valueOf(description.arguments().get(1)).function);
  }

  @Override
  public StepDescription describe() {
    return new StepDescription(
        BattleStepKind.ROLL_DICE,
        List.of(firingGroup, fireRoundState),
        side.name(),
        RollKind.of(rollDice).name());
  }

  @Override
  public List<StepDetails> getAllStepDetails() {
    return List.of(new StepDetails(getName(), this));
  }

  private String getName() {
    return battleState.getPlayer(side).getName()
        // If the firing group's name is the default "UNITS", then the displayed string will be
        // "Germans units fire". In that case, it would be better to say "Germans fire".
        // If the firing group's name is something else, then the displayed string will be
        // something like "Germans submarines fire" which is ok.
        + (firingGroup.getDisplayName().equals(UNITS) ? "" : " " + firingGroup.getDisplayName())
        + FIRE_SUFFIX;
  }

  @Override
  public Order getOrder() {
    return Order.FIRE_ROUND_ROLL_DICE;
  }

  @Override
  public void execute(final ExecutionStack stack, final IDelegateBridge bridge) {

    // retain the targets that are still alive since the targets might have been shot
    // in an earlier firing round
    firingGroup.retainAliveTargets(battleState.filterUnits(ALIVE, side.getOpposite()));

    final DiceRoll dice = rollDice.apply(bridge, this);

    fireRoundState.setDice(dice);
  }
}
