package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.wire.ErrorResponse;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.data.BattleListing;

/** Sends the calls of a player to the battle delegate as messages. */
class BattleDelegateMessages extends DelegateMessages implements IBattleDelegate {
  BattleDelegateMessages(
      final RemoteName delegate, final Messengers messengers, final GameData gameData) {
    super(delegate, messengers, gameData);
  }

  @Override
  public BattleListing getBattleListing() {
    return ask(new GetBattleListingRequest(), GetBattleListingResponse.TYPE)
        .getBattleListing(getGameData());
  }

  @Override
  public String fightBattle(final Territory where, final boolean bombing, final BattleType type) {
    return ask(new FightBattleRequest(where, type), ErrorResponse.TYPE).getError();
  }
}
