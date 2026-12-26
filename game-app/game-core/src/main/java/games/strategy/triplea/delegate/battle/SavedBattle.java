package games.strategy.triplea.delegate.battle;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import java.util.UUID;

/** What it takes to restore a battle from a save, before {@link BattleSavers} fills in the rest. */
record SavedBattle(
    UUID id,
    Territory site,
    GamePlayer attacker,
    GamePlayer defender,
    BattleType type,
    BattleTracker tracker,
    GameData gameData) {}
