package games.strategy.triplea.delegate.battle;

import com.google.gson.JsonObject;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.RelationshipType;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.SaveFields;
import games.strategy.engine.data.serializer.SaverSupport;
import games.strategy.engine.data.serializer.TextSaver;
import games.strategy.triplea.delegate.data.BattleRecords;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.triplea.util.Tuple;

/**
 * Text serializer for {@link BattleTracker} and all its battles. Each battle is written once, and
 * the rest refers to it by its id. Besides the pending battles, these are the ones that are over
 * but still in the dependencies: a new battle at the same place counts as equal to such a battle
 * and takes over its dependencies.
 *
 * <p>Sets and maps are written in the order in which they are iterated, because some of these
 * orders decide which battle or unit comes first.
 */
public final class BattleTrackerSaver implements TextSaver<BattleTracker> {

  @Override
  public Class<BattleTracker> type() {
    return BattleTracker.class;
  }

  /** Without any one of its fields, a tracker forgets something that happened this turn. */
  @Override
  public boolean hasDefault(final String field) {
    return false;
  }

  @Override
  public JsonObject write(final BattleTracker tracker, final GameRefResolver refs) {
    final SaveFields out = new SaveFields(refs);
    out.putObjects("battles", findBattles(tracker), BattleSavers::write);
    out.putNames("pending", toIds(tracker.pendingBattles));
    out.putObjects(
        "dependencies",
        tracker.dependencies.entrySet(),
        (entry, entryOut) -> {
          entryOut.put("blocked", entry.getKey().getBattleId().toString());
          entryOut.putNames("blocking", toIds(entry.getValue()));
        });
    out.putEntities("conquered", tracker.getConquered());
    out.putEntities("blitzed", tracker.blitzed);
    out.putEntities("fought", tracker.foughtBattles);
    out.putEntities("noBombardmentFrom", tracker.noBombardAllowed);
    out.putObjects(
        "finishedBattles",
        tracker.getFinishedBattlesUnitAttackFromMap().entrySet(),
        (entry, entryOut) -> {
          entryOut.putEntity("site", entry.getKey());
          BattleSavers.writeUnitsByTerritory("attackingFrom", entry.getValue(), entryOut);
        });
    BattleSavers.writeUnitsByTerritory(
        "defendingAirThatCanNotLand", tracker.getDefendingAirThatCanNotLand(), out);
    BattleSavers.writeUnitsByTerritory(
        "defendingUnitsAtStart", tracker.defendingUnitsAtStartOfBattle, out);
    out.putObjects(
        "relationshipChanges",
        tracker.relationshipChangesThisTurn,
        (change, changeOut) -> {
          changeOut.putEntity("player1", change.getFirst().getFirst());
          changeOut.putEntity("player2", change.getFirst().getSecond());
          changeOut.putEntity("oldRelationship", change.getSecond().getFirst());
          changeOut.putEntity("newRelationship", change.getSecond().getSecond());
        });
    out.json().add("records", SaverSupport.writeNested(tracker.battleRecords, refs));
    return out.json();
  }

  private static Collection<IBattle> findBattles(final BattleTracker tracker) {
    final Map<UUID, IBattle> battles = new LinkedHashMap<>();
    Stream.of(
            tracker.pendingBattles.stream(),
            tracker.dependencies.keySet().stream(),
            tracker.dependencies.values().stream().flatMap(Set::stream))
        .flatMap(stream -> stream)
        .forEach(battle -> battles.put(battle.getBattleId(), battle));
    return battles.values();
  }

  private static List<String> toIds(final Collection<IBattle> battles) {
    return battles.stream().map(battle -> battle.getBattleId().toString()).toList();
  }

  @Override
  public BattleTracker read(final JsonObject json, final GameRefResolver refs) {
    final SaveFields in = new SaveFields(json, refs);
    final BattleTracker tracker = new BattleTracker();
    final Map<UUID, IBattle> battles = new HashMap<>();
    for (final IBattle battle : in.objects("battles", o -> BattleSavers.read(o, tracker))) {
      if (battles.put(battle.getBattleId(), battle) != null) {
        throw new IllegalStateException("Two battles have the id " + battle.getBattleId());
      }
    }
    tracker.pendingBattles.addAll(findAll(in.strings("pending"), battles));
    in.forEach(
        "dependencies",
        entry ->
            tracker.dependencies.put(
                find(entry.string("blocked"), battles),
                new HashSet<>(findAll(entry.strings("blocking"), battles))));
    tracker.getConquered().addAll(in.entities("conquered", Territory.class));
    tracker.blitzed.addAll(in.entities("blitzed", Territory.class));
    tracker.foughtBattles.addAll(in.entities("fought", Territory.class));
    tracker.noBombardAllowed.addAll(in.entities("noBombardmentFrom", Territory.class));
    in.forEach(
        "finishedBattles",
        entry ->
            tracker
                .getFinishedBattlesUnitAttackFromMap()
                .put(
                    entry.entity("site", Territory.class),
                    BattleSavers.readUnitsByTerritory("attackingFrom", entry)));
    tracker
        .getDefendingAirThatCanNotLand()
        .putAll(BattleSavers.readUnitsByTerritory("defendingAirThatCanNotLand", in));
    tracker.defendingUnitsAtStartOfBattle.putAll(
        BattleSavers.readUnitsByTerritory("defendingUnitsAtStart", in));
    in.forEach(
        "relationshipChanges",
        change ->
            tracker.relationshipChangesThisTurn.add(
                Tuple.of(
                    Tuple.of(
                        change.entity("player1", GamePlayer.class),
                        change.entity("player2", GamePlayer.class)),
                    Tuple.of(
                        change.entity("oldRelationship", RelationshipType.class),
                        change.entity("newRelationship", RelationshipType.class)))));
    tracker.battleRecords =
        (BattleRecords) SaverSupport.readNested(in.fields("records").json(), refs);
    return tracker;
  }

  private static List<IBattle> findAll(
      final Collection<String> ids, final Map<UUID, IBattle> battles) {
    return ids.stream().map(id -> find(id, battles)).toList();
  }

  private static IBattle find(final String id, final Map<UUID, IBattle> battles) {
    final IBattle battle = battles.get(UUID.fromString(id));
    if (battle == null) {
      throw new IllegalStateException("Save refers to an unknown battle: " + id);
    }
    return battle;
  }
}
