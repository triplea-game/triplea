package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.Territory;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.data.BattleListing;
import org.triplea.java.RemoveOnNextMajorRelease;

/** Logic for querying and fighting pending battles. */
public interface IBattleDelegate extends IRemote {
  /** Returns the battles currently waiting to be fought. */
  @RemoteActionCode(3)
  BattleListing getBattleListing();

  /**
   * Fight the battle in the given country.
   *
   * @param where - where to fight
   * @param bombing - fight a bombing raid
   * @return an error string if the battle could not be fought or an error occurred, null otherwise
   */
  @RemoveOnNextMajorRelease("Remove 'boolean bombing' parameter")
  @RemoteActionCode(2)
  String fightBattle(Territory where, boolean bombing, BattleType type);
}
