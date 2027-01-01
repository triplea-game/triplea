package games.strategy.triplea.delegate;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.delegate.battle.BattleTracker;
import games.strategy.triplea.delegate.data.MoveValidationResult;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import javax.annotation.Nullable;
import org.triplea.java.collections.CollectionUtils;
import org.triplea.java.collections.IntegerMap;

/** An abstraction of MoveDelegate in order to allow other delegates to extend this. */
public abstract class AbstractMoveDelegate extends BaseTripleADelegate implements IMoveDelegate {
  // A collection of UndoableMoves
  protected List<UndoableMove> movesToUndo = new ArrayList<>();
  // if we are in the process of doing a move. this instance will allow us to resume the move
  protected MovePerformer tempMovePerformer;
  private @Nullable CombatMoveRepair repairs;

  /** The type of move. */
  public enum MoveType {
    DEFAULT,
    SPECIAL
  }

  @Override
  public void start() {
    super.start();
    if (tempMovePerformer != null) {
      tempMovePerformer.initialize(this);
      tempMovePerformer.resume();
      tempMovePerformer = null;
    }
  }

  @Override
  public void end() {
    super.end();
    movesToUndo.clear();
    repairs = null;
  }

  @Override
  public Serializable saveState() {
    final AbstractMoveExtendedDelegateState state = new AbstractMoveExtendedDelegateState();
    state.superState = super.saveState();
    // add other variables to state here:
    state.movesToUndo = movesToUndo;
    state.tempMovePerformer = tempMovePerformer;
    state.repairs = repairs;
    return state;
  }

  @Override
  public void loadState(final Serializable state) {
    final AbstractMoveExtendedDelegateState s = (AbstractMoveExtendedDelegateState) state;
    super.loadState(s.superState);
    // if the undo state wasn't saved, then don't load it. prevents overwriting undo state when we
    // restore from an undo move
    if (s.movesToUndo != null) {
      movesToUndo = s.movesToUndo;
    }
    tempMovePerformer = s.tempMovePerformer;
    repairs = s.repairs;
  }

  @Override
  public List<UndoableMove> getMovesMade() {
    return new ArrayList<>(movesToUndo);
  }

  @Override
  public @Nullable String undoMove(final int moveIndex) {
    if (movesToUndo.isEmpty()) {
      return I18n.text("rules.AbstractMoveDelegate.noMovesToUndo");
    }
    if (moveIndex >= movesToUndo.size()) {
      return I18n.text("rules.AbstractMoveDelegate.undoIndexOutOfRange");
    }
    final UndoableMove moveToUndo = movesToUndo.get(moveIndex);
    if (!moveToUndo.getCanUndo()) {
      return moveToUndo.getReasonCantUndo();
    }
    moveToUndo.undo(bridge);
    movesToUndo.remove(moveIndex);
    updateUndoableMoveIndexes();
    if (repairs != null) {
      repairs = CombatMoveRepair.afterUndo(bridge, player, repairs, movesToUndo);
    }
    return null;
  }

  /** Returns the text to append to the error that is shown when there are more, or "". */
  protected static String getErrorsNotShownText(final MoveValidationResult result) {
    final int numProblems = result.getTotalWarningCount() - (result.hasError() ? 0 : 1);
    if (numProblems <= 0) {
      return "";
    }
    return numProblems == 1
        ? I18n.text("rules.AbstractMoveDelegate.errorsNotShown.one", numProblems)
        : I18n.text("rules.AbstractMoveDelegate.errorsNotShown.many", numProblems);
  }

  @Override
  public @Nullable String setRepairsDuringCombatMove(
      final Map<Unit, IntegerMap<RepairRule>> repairRules) {
    final CombatMoveRepair.Result result =
        CombatMoveRepair.change(bridge, player, repairs, repairRules, movesToUndo);
    if (result.error() == null) {
      repairs = result.repair();
    }
    return result.error();
  }

  @Override
  public @Nullable String setPurchaseDuringCombatMove(final IntegerMap<ProductionRule> purchase) {
    return CombatMovePlan.setPlan(getData(), player, purchase, movesToUndo);
  }

  @Override
  public @Nullable CombatMoveRepair getRepairsDuringCombatMove() {
    return repairs;
  }

  private void updateUndoableMoveIndexes() {
    IntStream.range(0, movesToUndo.size()) //
        .forEach(i -> movesToUndo.get(i).setIndex(i));
  }

  protected void updateUndoableMoves(final UndoableMove currentMove) {
    currentMove.initializeDependencies(movesToUndo);
    movesToUndo.add(currentMove);
    updateUndoableMoveIndexes();
  }

  protected GamePlayer getUnitsOwner(final Collection<Unit> units) {
    // if we are not in edit mode, return player. if we are in edit mode, we use whoever's units
    // these are.
    return (units.isEmpty() || !EditDelegate.getEditMode(getData().getProperties()))
        ? player
        : CollectionUtils.getAny(units).getOwner();
  }

  public Optional<String> move(final Collection<Unit> units, final Route route) {
    return performMove(new MoveDescription(units, route));
  }

  @Override
  public Collection<Territory> getTerritoriesWhereAirCantLand(final GamePlayer player) {
    return new AirThatCantLandUtil(bridge).getTerritoriesWhereAirCantLand(player);
  }

  @Override
  public Collection<Territory> getTerritoriesWhereAirCantLand() {
    return new AirThatCantLandUtil(bridge).getTerritoriesWhereAirCantLand(player);
  }

  @Override
  public Collection<Territory> getTerritoriesWhereUnitsCantFight() {
    return new UnitsThatCantFightUtil(getData()).getTerritoriesWhereUnitsCantFight(player);
  }

  /**
   * Returns the route that a unit used to move into the given territory.
   *
   * @param unit referring unit.
   * @param end target territory
   */
  public Optional<Route> getRouteUsedToMoveInto(final Unit unit, final Territory end) {
    return AbstractMoveDelegate.getRouteUsedToMoveInto(movesToUndo, unit, end);
  }

  /**
   * This method is static so it can be called from the client side.
   *
   * @param undoableMoves list of moves that have been done
   * @param unit referring unit
   * @param end target territory
   * @return the route that a unit used to move into the given territory.
   */
  public static Optional<Route> getRouteUsedToMoveInto(
      final List<UndoableMove> undoableMoves, final Unit unit, final Territory end) {
    final ListIterator<UndoableMove> iter = undoableMoves.listIterator(undoableMoves.size());
    while (iter.hasPrevious()) {
      final UndoableMove move = iter.previous();
      if (!move.getUnits().contains(unit)) {
        continue;
      }
      if (move.getRoute().getEnd().equals(end)) {
        return Optional.of(move.getRoute());
      }
    }
    return Optional.empty();
  }

  public static BattleTracker getBattleTracker(final GameData data) {
    return data.getBattleDelegate().getBattleTracker();
  }

  @Override
  public void setHasPostedTurnSummary(final boolean hasPostedTurnSummary) {
    // nothing for now
  }

  @Override
  public boolean getHasPostedTurnSummary() {
    return false;
  }

  @Override
  public void recordTurnSummary(final List<String> events) {
    events.forEach(bridge.getHistoryWriter()::startEvent);
  }

  /** Returns the number of PUs that have been lost by bombing, rockets, etc. */
  public abstract int pusAlreadyLost(Territory t);

  /** Add more PUs lost to a territory due to bombing, rockets, etc. */
  public abstract void pusLost(Territory t, int amt);

  @Override
  public Class<IMoveDelegate> getRemoteType() {
    return IMoveDelegate.class;
  }
}
