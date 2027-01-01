package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.triplea.delegate.CombatMoveRepair;
import games.strategy.triplea.delegate.UndoableMove;
import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;
import org.triplea.java.collections.IntegerMap;

/** Remote interface for MoveDelegate. */
public interface IMoveDelegate
    extends IAbstractMoveDelegate<UndoableMove>, IAbstractForumPosterDelegate {
  /**
   * Performs the specified move.
   *
   * @param move - the move to perform.
   * @return an error message if the move can't be made, null otherwise
   */
  @RemoteActionCode(13)
  Optional<String> performMove(MoveDescription move);

  /**
   * Replaces the repairs made so far in this combat move of the merged turn with {@code repairs},
   * paid and done at once. Units that give movement are left to the purchase step before.
   *
   * @return an error message if the change is refused, null otherwise
   */
  @RemoteActionCode(21)
  @Nullable
  String setRepairsDuringCombatMove(Map<Unit, IntegerMap<RepairRule>> repairs);

  /** Sets the units planned during combat move. Returns an error, or null if accepted. */
  @RemoteActionCode(23)
  @Nullable
  String setPurchaseDuringCombatMove(IntegerMap<ProductionRule> purchase);

  /** The repairs made so far in this combat move, or null if there are none. */
  @RemoteActionCode(22)
  @Nullable
  CombatMoveRepair getRepairsDuringCombatMove();

  /**
   * Get what air units must move before the end of the players turn.
   *
   * @param player referring player ID
   * @return a list of territories with air units that must move of player ID
   */
  @RemoteActionCode(9)
  Collection<Territory> getTerritoriesWhereAirCantLand(GamePlayer player);

  @RemoteActionCode(8)
  Collection<Territory> getTerritoriesWhereAirCantLand();

  /**
   * Get what units must have combat ability.
   *
   * @return a list of Territories with units that can't fight
   */
  @RemoteActionCode(10)
  Collection<Territory> getTerritoriesWhereUnitsCantFight();

  @RemoteActionCode(17)
  @Override
  void setHasPostedTurnSummary(boolean hasPostedTurnSummary);

  @RemoteActionCode(20)
  @Override
  void recordTurnSummary(List<String> events);

  @RemoteActionCode(19)
  @Override
  @Nullable
  String undoMove(int moveIndex);

  @RemoteActionCode(5)
  @Override
  List<UndoableMove> getMovesMade();

  @RemoteActionCode(11)
  @Override
  void initialize(String name, String displayName);

  @RemoteActionCode(16)
  @Override
  void setDelegateBridgeAndPlayer(IDelegateBridge delegateBridge);

  @RemoteActionCode(18)
  @Override
  void start();

  @RemoteActionCode(1)
  @Override
  void end();

  @RemoteActionCode(6)
  @Override
  String getName();

  @RemoteActionCode(3)
  @Override
  String getDisplayName();

  @RemoteActionCode(2)
  @Override
  IDelegateBridge getBridge();

  @RemoteActionCode(15)
  @Override
  Serializable saveState();

  @RemoteActionCode(12)
  @Override
  void loadState(Serializable state);

  @RemoteActionCode(7)
  @Override
  Class<? extends IRemote> getRemoteType();

  @RemoteActionCode(0)
  @Override
  boolean delegateCurrentlyRequiresUserInput();
}
