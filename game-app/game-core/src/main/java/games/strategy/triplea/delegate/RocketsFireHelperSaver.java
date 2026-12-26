package games.strategy.triplea.delegate;

import com.google.gson.JsonObject;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.SaveFields;
import games.strategy.engine.data.serializer.TextSaver;

/** Text serializer for {@link RocketsFireHelper}. */
public final class RocketsFireHelperSaver implements TextSaver<RocketsFireHelper> {

  @Override
  public Class<RocketsFireHelper> type() {
    return RocketsFireHelper.class;
  }

  /** Without any one of its fields, rockets that are already aimed would not fire. */
  @Override
  public boolean hasDefault(final String field) {
    return false;
  }

  @Override
  public JsonObject write(final RocketsFireHelper rockets, final GameRefResolver refs) {
    final SaveFields out = new SaveFields(refs);
    out.put("needToFindRocketTargets", rockets.needToFindRocketTargets);
    out.putObjects(
        "attacks",
        rockets.attackedTerritories.entrySet(),
        (attack, attackOut) -> {
          attackOut.putEntity("from", attack.getKey());
          attackOut.putEntity("target", attack.getValue());
          attackOut.putEntity("targetUnit", rockets.attackedUnits.get(attack.getKey()));
        });
    // in the order in which they fire
    out.putEntities("stillToFireFrom", rockets.attackingFromTerritories);
    return out.json();
  }

  @Override
  public RocketsFireHelper read(final JsonObject json, final GameRefResolver refs) {
    final SaveFields in = new SaveFields(json, refs);
    final RocketsFireHelper rockets = new RocketsFireHelper();
    rockets.needToFindRocketTargets = in.flag("needToFindRocketTargets");
    in.forEach(
        "attacks",
        attack -> {
          final Territory from = attack.entity("from", Territory.class);
          rockets.attackedTerritories.put(from, attack.entity("target", Territory.class));
          rockets.attackedUnits.put(
              from, attack.orNull("targetUnit", field -> attack.entity(field, Unit.class)));
        });
    rockets.attackingFromTerritories.addAll(in.entities("stillToFireFrom", Territory.class));
    if (!rockets.attackedTerritories.keySet().containsAll(rockets.attackingFromTerritories)) {
      throw new IllegalStateException("Rockets fire from a territory without a target: " + json);
    }
    return rockets;
  }
}
