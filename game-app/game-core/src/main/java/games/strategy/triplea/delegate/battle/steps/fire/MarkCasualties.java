package games.strategy.triplea.delegate.battle.steps.fire;

import static games.strategy.triplea.delegate.battle.BattleStepStrings.CASUALTIES_SUFFIX;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.CASUALTIES_WITHOUT_SPACE_SUFFIX;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.NOTIFY_PREFIX;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.SELECT_CASUALTIES;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.SELECT_FIRST_STRIKE_CASUALTIES;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.SELECT_NAVAL_BOMBARDMENT_CASUALTIES;
import static games.strategy.triplea.delegate.battle.BattleStepStrings.UNITS;

import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.delegate.ExecutionStack;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.StepDescription;
import games.strategy.triplea.delegate.battle.BattleActions;
import games.strategy.triplea.delegate.battle.BattleState;
import games.strategy.triplea.delegate.battle.MustFightBattle;
import games.strategy.triplea.delegate.battle.steps.BattleStep;
import games.strategy.triplea.delegate.battle.steps.BattleStepKind;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.triplea.java.ChangeOnNextMajorRelease;
import org.triplea.java.Interruptibles;
import org.triplea.java.RemoveOnNextMajorRelease;
import org.triplea.java.collections.CollectionUtils;

/** Step where the casualties are moved from ALIVE to CASUALTY */
@RequiredArgsConstructor
public class MarkCasualties implements BattleStep {

  private static final long serialVersionUID = -3823676731273987167L;

  private final BattleState battleState;

  private final BattleActions battleActions;

  /** The side of the firing player */
  private final BattleState.Side side;

  private final FiringGroup firingGroup;

  private final FireRoundState fireRoundState;

  @RemoveOnNextMajorRelease("This is ReturnFire.ALL or null for everything except old saves")
  private final MustFightBattle.ReturnFire returnFire;

  /** Creates a step again, from the description that it gave of itself. */
  public static MarkCasualties create(
      final BattleState battleState,
      final BattleActions battleActions,
      final StepDescription description) {
    return new MarkCasualties(
        battleState,
        battleActions,
        BattleState.Side.valueOf(description.arguments().get(0)),
        description.getShared(FiringGroup.class),
        description.getShared(FireRoundState.class),
        MustFightBattle.ReturnFire.valueOf(description.arguments().get(1)));
  }

  @Override
  public StepDescription describe() {
    return new StepDescription(
        BattleStepKind.MARK_CASUALTIES,
        List.of(firingGroup, fireRoundState),
        side.name(),
        // null means the same as ALL
        Optional.ofNullable(returnFire).orElse(MustFightBattle.ReturnFire.ALL).name());
  }

  @Override
  public List<StepDetails> getAllStepDetails() {
    return List.of(new StepDetails(getName(), this));
  }

  private String getName() {
    return battleState.getPlayer(side.getOpposite()).getName()
        + NOTIFY_PREFIX
        // displaying UNITS makes the text feel redundant so hide it if that is the group name
        + (firingGroup.getDisplayName().equals(UNITS)
            ? CASUALTIES_WITHOUT_SPACE_SUFFIX
            : firingGroup.getDisplayName() + CASUALTIES_SUFFIX);
  }

  @Override
  public Order getOrder() {
    return Order.FIRE_ROUND_REMOVE_CASUALTIES;
  }

  @Override
  @ChangeOnNextMajorRelease("Remove the ReturnFire.SUBS and ReturnFire.NONE logic")
  public void execute(final ExecutionStack stack, final IDelegateBridge bridge) {
    if (!battleState.getStatus().isHeadless()) {
      notifyCasualties(bridge);
    }

    battleState.markCasualties(fireRoundState.getCasualties().getKilled(), side.getOpposite());

    if (returnFire == MustFightBattle.ReturnFire.SUBS) {
      battleActions.removeUnits(
          CollectionUtils.getMatches(
              fireRoundState.getCasualties().getKilled(), Matches.unitIsFirstStrike().negate()),
          bridge,
          battleState.getBattleSite(),
          side.getOpposite());
    } else if (returnFire == MustFightBattle.ReturnFire.NONE) {
      battleActions.removeUnits(
          fireRoundState.getCasualties().getKilled(),
          bridge,
          battleState.getBattleSite(),
          side.getOpposite());
    }

    if (firingGroup.isSuicideOnHit()) {
      removeSuicideOnHitUnits(bridge);
    }
  }

  private void notifyCasualties(final IDelegateBridge bridge) {
    final Map<Unit, Collection<Unit>> dependentUnits = new HashMap<>();
    for (final Unit unit : fireRoundState.getCasualties().getKilled()) {
      dependentUnits.put(unit, battleState.getDependentUnits(List.of(unit)));
    }
    for (final Unit unit : fireRoundState.getCasualties().getDamaged()) {
      dependentUnits.put(unit, battleState.getDependentUnits(List.of(unit)));
    }

    bridge
        .getDisplayChannelBroadcaster()
        .casualtyNotification(
            battleState.getBattleId(),
            getPossibleOldNameForNotifyingBattleDisplay(
                battleState, firingGroup, side, getName(), bridge),
            fireRoundState.getDice(),
            battleState.getPlayer(side.getOpposite()),
            new ArrayList<>(fireRoundState.getCasualties().getKilled()),
            new ArrayList<>(fireRoundState.getCasualties().getDamaged()),
            dependentUnits);

    // Allow players to confirm if the casualties were auto calculated
    // Always confirm casualties for AI to give them a chance to pause.
    if (fireRoundState.getCasualties().getAutoCalculated()
        || battleState.getPlayer(side.getOpposite()).isAi()) {
      battleActions
          .getRemotePlayer(battleState.getPlayer(side.getOpposite()), bridge)
          .confirmOwnCasualties(battleState.getBattleId(), "Press space to continue");
    }

    // execute in a separate thread to allow either player to click continue first.
    final Thread t =
        new Thread(
            () -> {
              try {
                battleActions
                    .getRemotePlayer(battleState.getPlayer(side), bridge)
                    .confirmEnemyCasualties(
                        battleState.getBattleId(),
                        "Press space to continue",
                        battleState.getPlayer(side.getOpposite()));
              } catch (final Exception e) {
                // ignore
              }
            },
            "click to continue waiter");
    t.start();
    bridge.leaveDelegateExecution();
    Interruptibles.join(t);
    bridge.enterDelegateExecution();
  }

  /**
   * Return a step name that is present in the UI's current step list. If the engine-generated name
   * is missing — typically because firing groups changed since the UI's step list was produced —
   * recompute the step list and rebroadcast it so the UI shows the steps that will actually run.
   *
   * <p>The legacy fallbacks below remain only for save games loaded from older versions where a
   * step name in the UI may differ from the current one; they should not be reachable for new
   * battles.
   */
  @RemoveOnNextMajorRelease
  static String getPossibleOldNameForNotifyingBattleDisplay(
      final BattleState battleState,
      final FiringGroup firingGroup,
      final BattleState.Side side,
      final String name,
      final IDelegateBridge bridge) {
    if (battleState.getStepStrings().contains(name)) {
      return name;
    }
    // Firing groups have changed since the UI's step list was generated. Refresh and rebroadcast
    // so the UI's step list matches what will actually execute.
    battleState.refreshStepStringsAndNotifyDisplay(bridge);
    if (battleState.getStepStrings().contains(name)) {
      return name;
    }

    // Legacy save-game fallback: try to find the original step name for these firing units at the
    // time the step names shown in the UI were produced.
    Optional<String> stepName =
        battleState.findStepNameForFiringUnits(firingGroup.getFiringUnits());
    if (stepName.isPresent()) {
      return stepName.get();
    }

    // this is from a save game and so must use the old step name
    if (firingGroup.getFiringUnits().stream().anyMatch(Matches.unitIsFirstStrike())) {
      return battleState.getPlayer(side.getOpposite()).getName() + SELECT_FIRST_STRIKE_CASUALTIES;
    } else if (firingGroup.getFiringUnits().stream().anyMatch(Matches.unitIsSea())
        && !battleState.getBattleSite().isWater()) {
      return SELECT_NAVAL_BOMBARDMENT_CASUALTIES;
    } else {
      return battleState.getPlayer(side.getOpposite()).getName() + SELECT_CASUALTIES;
    }
  }

  /**
   * Remove all suicideOnHit units that had a hit
   *
   * <p>All units in a suicideOnHit firing group are expected to be of the same unit type (see
   * {@link FiringGroup#groupBySuicideOnHit}), so just remove units equal to the number of hits.
   *
   * @param bridge the bridge
   */
  private void removeSuicideOnHitUnits(final IDelegateBridge bridge) {
    final List<Unit> suicidedUnits =
        firingGroup.getFiringUnits().stream()
            .limit(fireRoundState.getDice().getHits())
            .collect(Collectors.toList());
    final Map<Unit, Collection<Unit>> dependentUnits = new HashMap<>();
    for (final Unit unit : suicidedUnits) {
      dependentUnits.put(unit, battleState.getDependentUnits(List.of(unit)));
    }

    bridge
        .getDisplayChannelBroadcaster()
        .deadUnitNotification(
            battleState.getBattleId(), battleState.getPlayer(side), suicidedUnits, dependentUnits);

    battleActions.removeUnits(suicidedUnits, bridge, battleState.getBattleSite(), side);
  }
}
