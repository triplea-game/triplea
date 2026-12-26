package games.strategy.engine.message.wire;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import lombok.EqualsAndHashCode;
import lombok.ToString;

/**
 * Wire-only reference to a game entity. Only an identifying key crosses the wire; the receiver
 * re-resolves the live object against its own {@link GameData}, and refuses a key that it does not
 * know. Keeping references symbolic avoids shipping entity graphs and lets each node keep ownership
 * of its own object identities.
 *
 * <p>Units are keyed by their stable per-unit id; territories, players, and resources are keyed by
 * name, which is unique within a game.
 */
@EqualsAndHashCode
@ToString
public final class EntityRef {
  private static final String UNIT = "unit";
  private static final String TERRITORY = "territory";
  private static final String PLAYER = "player";
  private static final String RESOURCE = "resource";

  @Nonnull private final String kind;
  @Nonnull private final String key;

  private EntityRef(final String kind, final String key) {
    this.kind = kind;
    this.key = key;
  }

  public static EntityRef of(final Unit unit) {
    return new EntityRef(UNIT, unit.getId().toString());
  }

  public static EntityRef of(final Territory territory) {
    return new EntityRef(TERRITORY, territory.getName());
  }

  public static EntityRef of(final GamePlayer player) {
    return new EntityRef(PLAYER, player.getName());
  }

  public static EntityRef of(final Resource resource) {
    return new EntityRef(RESOURCE, resource.getName());
  }

  /** Returns null for null, like the other methods here for collections. */
  public static @Nullable List<EntityRef> ofUnits(final @Nullable Collection<Unit> units) {
    return mapAll(units, EntityRef::of);
  }

  public static @Nullable List<EntityRef> ofTerritories(
      final @Nullable Collection<Territory> territories) {
    return mapAll(territories, EntityRef::of);
  }

  public static @Nullable List<EntityRef> ofPlayers(
      final @Nullable Collection<GamePlayer> players) {
    return mapAll(players, EntityRef::of);
  }

  public static @Nullable List<Unit> resolveUnits(
      final @Nullable List<EntityRef> refs, final GameData gameData) {
    return mapAll(refs, ref -> ref.resolveUnit(gameData));
  }

  public static @Nullable List<Territory> resolveTerritories(
      final @Nullable List<EntityRef> refs, final GameData gameData) {
    return mapAll(refs, ref -> ref.resolveTerritory(gameData));
  }

  public static @Nullable List<GamePlayer> resolvePlayers(
      final @Nullable List<EntityRef> refs, final GameData gameData) {
    return mapAll(refs, ref -> ref.resolvePlayer(gameData));
  }

  /** Returns a list that can be changed. */
  private static <T, R> @Nullable List<R> mapAll(
      final @Nullable Collection<T> values, final Function<T, R> mapper) {
    if (values == null) {
      return null;
    }
    final List<R> result = new ArrayList<>(values.size());
    values.forEach(value -> result.add(mapper.apply(value)));
    return result;
  }

  public Unit resolveUnit(final GameData gameData) {
    return resolve(UNIT, gameData, id -> gameData.getUnits().get(UUID.fromString(id)));
  }

  public Territory resolveTerritory(final GameData gameData) {
    return resolve(TERRITORY, gameData, gameData.getMap()::getTerritoryOrNull);
  }

  public GamePlayer resolvePlayer(final GameData gameData) {
    return resolve(PLAYER, gameData, gameData.getPlayerList()::getPlayerId);
  }

  public Resource resolveResource(final GameData gameData) {
    return resolve(
        RESOURCE,
        gameData,
        name -> gameData.getResourceList().getResourceOptional(name).orElse(null));
  }

  private <T> T resolve(
      final String expectedKind, final GameData gameData, final Function<String, T> finder) {
    if (!expectedKind.equals(kind)) {
      throw new IllegalStateException(
          "Entity reference of kind '" + kind + "' cannot be resolved as '" + expectedKind + "'");
    }
    final T entity;
    try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
      entity = finder.apply(key);
    }
    if (entity == null) {
      throw new IllegalStateException("Unknown " + kind + ": " + key);
    }
    return entity;
  }
}
