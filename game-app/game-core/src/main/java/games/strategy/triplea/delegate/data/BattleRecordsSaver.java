package games.strategy.triplea.delegate.data;

import com.google.gson.JsonObject;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.SaveFields;
import games.strategy.engine.data.serializer.TextSaver;
import games.strategy.triplea.delegate.battle.BattleResults;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.battle.IBattle.WhoWon;
import games.strategy.triplea.delegate.data.BattleRecord.BattleResultDescription;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Text serializer for {@link BattleRecords}: a list of players, each with its battles. A battle
 * that is not over yet has no defender, result or results.
 */
public final class BattleRecordsSaver implements TextSaver<BattleRecords> {

  @Override
  public Class<BattleRecords> type() {
    return BattleRecords.class;
  }

  /** Without its only field, the records of all battles would be gone. */
  @Override
  public boolean hasDefault(final String field) {
    return false;
  }

  @Override
  public JsonObject write(final BattleRecords records, final GameRefResolver refs) {
    final SaveFields out = new SaveFields(refs);
    out.putObjects(
        "players",
        records.getRecords().entrySet(),
        (player, playerOut) -> {
          playerOut.putEntity("player", player.getKey());
          playerOut.putObjects(
              "battles",
              player.getValue().entrySet(),
              (battle, battleOut) -> {
                battleOut.put("id", battle.getKey().toString());
                writeBattle(battle.getValue(), battleOut);
              });
        });
    return out.json();
  }

  @Override
  public BattleRecords read(final JsonObject json, final GameRefResolver refs) {
    final Map<GamePlayer, Map<UUID, BattleRecord>> records = new LinkedHashMap<>();
    new SaveFields(json, refs)
        .forEach(
            "players",
            player -> {
              final Map<UUID, BattleRecord> battlesById = new LinkedHashMap<>();
              player.forEach(
                  "battles", battle -> battlesById.put(battle.id("id"), readBattle(battle)));
              records.put(player.entity("player", GamePlayer.class), battlesById);
            });
    return new BattleRecords(records);
  }

  private static void writeBattle(final BattleRecord battle, final SaveFields out) {
    out.put("type", battle.getBattleType());
    out.putEntity("site", battle.getBattleSite());
    out.putEntity("attacker", battle.getAttacker());
    out.putEntity("defender", battle.getDefender());
    out.put("attackerLostTuv", battle.getAttackerLostTuv());
    out.put("defenderLostTuv", battle.getDefenderLostTuv());
    out.put("result", battle.getBattleResultDescription());
    out.putObject(
        "results",
        battle.getBattleResults(),
        (results, resultsOut) -> {
          resultsOut.put("rounds", results.getBattleRoundsFought());
          resultsOut.put("whoWon", results.getWhoWon());
          resultsOut.putEntities("attackers", results.getRemainingAttackingUnits());
          resultsOut.putEntities("defenders", results.getRemainingDefendingUnits());
        });
  }

  private static BattleRecord readBattle(final SaveFields in) {
    return new BattleRecord(
        in.entity("site", Territory.class),
        in.orNull("attacker", field -> in.entity(field, GamePlayer.class)),
        in.orNull("defender", field -> in.entity(field, GamePlayer.class)),
        in.number("attackerLostTuv"),
        in.number("defenderLostTuv"),
        in.orNull("result", field -> in.constant(field, BattleResultDescription.class)),
        in.constant("type", BattleType.class),
        in.orNull("results", field -> readResults(in.fields(field))));
  }

  private static BattleResults readResults(final SaveFields in) {
    return new BattleResults(
        in.number("rounds"),
        in.entities("attackers", Unit.class),
        in.entities("defenders", Unit.class),
        in.constant("whoWon", WhoWon.class),
        in.refs().getData());
  }
}
