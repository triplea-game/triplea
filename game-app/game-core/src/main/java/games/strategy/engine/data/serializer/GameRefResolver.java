package games.strategy.engine.data.serializer;

import com.google.gson.JsonObject;
import games.strategy.engine.data.Attachable;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.IAttachment;
import games.strategy.engine.data.ProductionFrontier;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RelationshipType;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.TerritoryEffect;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.serializer.SaveRef.RefKind;
import games.strategy.triplea.delegate.TechAdvance;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import javax.annotation.Nullable;
import lombok.Getter;

/**
 * Resolves game entities to and from {@link SaveRef}s against a specific {@link GameData}. This is
 * the text-save generalization of {@link games.strategy.engine.data.GameObjectStreamData}: the
 * write side ({@link #refFor}) mirrors that class's constructor if/else chain, and the read side
 * ({@link #resolve}) mirrors its {@code getReference} switch — both extended to cover {@code Unit}
 * (by UUID) and the entity kinds the network handle omitted.
 *
 * <p>The existing {@code GameObjectStreamData}/{@code GameObjectOutputStream} network classes are
 * intentionally left untouched; this is a parallel, text-oriented reimplementation of the same
 * idea.
 */
public final class GameRefResolver {

  @Getter private final GameData data;

  /** The units that {@link #readAddingUnits} has yet to add to the game; null outside of it. */
  private final @Nullable Map<UUID, Unit> newUnits;

  public GameRefResolver(final GameData data) {
    this(data, null);
  }

  private GameRefResolver(final GameData data, final @Nullable Map<UUID, Unit> newUnits) {
    this.data = data;
    this.newUnits = newUnits;
  }

  /** Writes a reference to {@code entity} as JSON. */
  public JsonObject writeRef(final Object entity) {
    return refFor(entity).toJson();
  }

  /** Reads a reference written by {@link #writeRef} and resolves it against this game data. */
  public Object readRef(final JsonObject json) {
    return resolve(SaveRef.fromJson(json));
  }

  /**
   * The reference that resolves back to exactly {@code entity}, or empty if there is none — eg: a
   * copy left over from another {@link GameData}, or a type that references do not cover.
   */
  Optional<SaveRef> findIdentityRef(final Object entity) {
    return toRef(entity).filter(ref -> find(ref) == entity);
  }

  /**
   * Returns what {@code reader} reads with the resolver it is given, and adds the units that it
   * created with {@link #getOrCreateUnit} to the game. If it throws, none of them is added.
   *
   * <p>Holds the write lock, because the window of a network game reads the units meanwhile. So the
   * caller must not hold the read lock, as for {@link GameData#performChange}.
   */
  public <T> T readAddingUnits(final Function<GameRefResolver, T> reader) {
    try (GameData.Unlocker ignored = data.acquireWriteLock()) {
      final Map<UUID, Unit> unitsToAdd = new LinkedHashMap<>();
      final T result = reader.apply(new GameRefResolver(data, unitsToAdd));
      unitsToAdd.values().forEach(data.getUnits()::put);
      return result;
    }
  }

  /**
   * Returns the unit with this id, creating it if the game has none. Only a change that adds or
   * removes units and the units shown with a history event, which can come before that change, may
   * name a unit this way; anywhere else an unknown unit is an error.
   *
   * @throws IllegalStateException if the game has a unit of another type with this id, or if this
   *     is not the resolver given by {@link #readAddingUnits}.
   */
  public Unit getOrCreateUnit(final UUID id, final UnitType type, final GamePlayer owner) {
    if (newUnits == null) {
      throw new IllegalStateException("Units can only be created within readAddingUnits");
    }
    final Unit existing = findUnit(id);
    if (existing == null) {
      final Unit unit = new Unit(id, type, owner, data);
      newUnits.put(id, unit);
      return unit;
    }
    if (!existing.getType().equals(type)) {
      throw new IllegalStateException(
          "Unit " + id + " is a " + existing.getType().getName() + ", not a " + type.getName());
    }
    return existing;
  }

  private @Nullable Unit findUnit(final UUID id) {
    final Unit unit = data.getUnits().get(id);
    return unit == null && newUnits != null ? newUnits.get(id) : unit;
  }

  /** The write-side generalization of the {@code GameObjectStreamData} constructor. */
  public SaveRef refFor(final Object entity) {
    return toRef(entity)
        .orElseThrow(
            () ->
                new IllegalArgumentException(
                    "No SaveRef for type: " + entity.getClass().getName()));
  }

  private Optional<SaveRef> toRef(final @Nullable Object entity) {
    return switch (entity) {
      case null -> Optional.empty();
      case GameData ignored -> Optional.of(new SaveRef(RefKind.GAME_DATA, ""));
      case Unit unit -> Optional.of(new SaveRef(RefKind.UNIT, unit.getId().toString()));
      case GamePlayer player -> Optional.of(new SaveRef(RefKind.PLAYER, player.getName()));
      case Territory territory -> Optional.of(new SaveRef(RefKind.TERRITORY, territory.getName()));
      case UnitType unitType -> Optional.of(new SaveRef(RefKind.UNIT_TYPE, unitType.getName()));
      case ProductionRule rule -> Optional.of(new SaveRef(RefKind.PRODUCTION_RULE, rule.getName()));
      case ProductionFrontier frontier ->
          Optional.of(new SaveRef(RefKind.PRODUCTION_FRONTIER, frontier.getName()));
      case Resource resource -> Optional.of(new SaveRef(RefKind.RESOURCE, resource.getName()));
      case RelationshipType relationship ->
          Optional.of(new SaveRef(RefKind.RELATIONSHIP_TYPE, relationship.getName()));
      case TerritoryEffect effect ->
          Optional.of(new SaveRef(RefKind.TERRITORY_EFFECT, effect.getName()));
      case TechAdvance tech -> Optional.of(new SaveRef(RefKind.TECH_ADVANCE, tech.getName()));
      case IAttachment attachment ->
          toRef(attachment.getAttachedTo())
              .map(owner -> new SaveRef(RefKind.ATTACHMENT, attachment.getName(), owner));
      default -> Optional.empty();
    };
  }

  /**
   * The read-side generalization of {@code GameObjectStreamData.getReference}.
   *
   * @throws IllegalStateException if the game has no such entity, so that a damaged save fails to
   *     load instead of loading with a hole in it.
   */
  public Object resolve(final SaveRef ref) {
    final Object entity = find(ref);
    if (entity == null) {
      throw new IllegalStateException("Save refers to an unknown " + ref.kind() + ": " + ref.id());
    }
    return entity;
  }

  private @Nullable Object find(final SaveRef ref) {
    return switch (ref.kind()) {
      case GAME_DATA -> data;
      case UNIT -> findUnit(UUID.fromString(ref.id()));
      case PLAYER -> data.getPlayerList().getPlayerId(ref.id());
      case TERRITORY -> data.getMap().getTerritoryOrNull(ref.id());
      case UNIT_TYPE -> data.getUnitTypeList().getUnitType(ref.id()).orElse(null);
      case PRODUCTION_RULE -> data.getProductionRuleList().getProductionRule(ref.id());
      case PRODUCTION_FRONTIER -> data.getProductionFrontierList().getProductionFrontier(ref.id());
      case RESOURCE -> data.getResourceList().getResourceOptional(ref.id()).orElse(null);
      case RELATIONSHIP_TYPE -> data.getRelationshipTypeList().getRelationshipType(ref.id());
      case TERRITORY_EFFECT -> data.getTerritoryEffectList().get(ref.id());
      case TECH_ADVANCE -> findTech(ref.id());
      case ATTACHMENT -> findAttachment(ref);
    };
  }

  private @Nullable Object findTech(final String name) {
    for (final TechAdvance tech : data.getTechnologyFrontier().getTechs()) {
      if (tech.getName().equals(name)) {
        return tech;
      }
    }
    return null;
  }

  private @Nullable Object findAttachment(final SaveRef ref) {
    final Object owner = find(ref.owner());
    if (owner instanceof Attachable attachable) {
      return attachable.getAttachment(ref.id());
    }
    return null;
  }
}
