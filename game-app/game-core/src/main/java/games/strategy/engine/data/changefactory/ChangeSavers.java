package games.strategy.engine.data.changefactory;

import static com.google.common.base.Preconditions.checkNotNull;
import static games.strategy.engine.data.TechnologyFrontierList.getTechnologyFrontierOrThrow;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import games.strategy.engine.data.Attachable;
import games.strategy.engine.data.Change;
import games.strategy.engine.data.ChangeAttachmentChange;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.DynamicallyModifiable;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.IAttachment;
import games.strategy.engine.data.ProductionFrontier;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.TechnologyFrontier;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitHolderType;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.changefactory.units.BombingUnitDamageChange;
import games.strategy.engine.data.changefactory.units.UnitDamageReceivedChange;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.SaveFields;
import games.strategy.engine.data.serializer.SaveRef.RefKind;
import games.strategy.triplea.Constants;
import games.strategy.triplea.attachments.TechAttachment;
import games.strategy.triplea.delegate.TechAdvance;
import games.strategy.triplea.delegate.data.BattleRecords;
import games.strategy.triplea.delegate.data.BattleRecordsSaver;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import org.triplea.java.collections.IntegerMap;

/**
 * Writes changes as JSON and reads them back: {@code {"change":LABEL, ..fields}}. Every class of
 * {@link Change} has one entry in {@link #SAVERS}, and an unknown label is refused.
 *
 * <p>Labels and field names are part of the save format, so they never change once released.
 */
public final class ChangeSavers {
  private static final String LABEL = "change";
  private static final String COMPOSITE = "composite";
  private static final String ADD_UNITS = "addUnits";
  private static final String REMOVE_UNITS = "removeUnits";
  private static final String CHANGES = "changes";
  private static final String UNITS = "units";

  /** The game properties that change during a game, with the types of their values. */
  private static final Map<String, Class<?>> GAME_PROPERTIES =
      // BidPurchaseDelegate sets "Bid Spent" from #15563 on
      Map.of(Constants.EDIT_MODE, Boolean.class, "Bid Spent", Integer.class);

  private static final List<Saver<?>> SAVERS =
      List.of(
          new Saver<>(
              COMPOSITE, CompositeChange.class, ChangeSavers::writeAll, ChangeSavers::readAll),
          new Saver<>(
              "empty",
              ChangeFactory.EMPTY_CHANGE.getClass(),
              (change, out) -> {},
              in -> ChangeFactory.EMPTY_CHANGE),
          new Saver<>(
              ADD_UNITS,
              AddUnits.class,
              (change, out) ->
                  writeUnits(
                      change.getName(),
                      change.getType(),
                      change.getUnits(),
                      change.getUnitOwnerMap(),
                      out),
              in -> {
                final UnitsAtHolder units = readUnits(in);
                return new AddUnits(
                    units.holderName(), units.holderType(), units.units(), units.ownersById());
              }),
          new Saver<>(
              REMOVE_UNITS,
              RemoveUnits.class,
              (change, out) ->
                  writeUnits(
                      change.getName(),
                      change.getType(),
                      change.getUnits(),
                      change.getUnitOwnerMap(),
                      out),
              in -> {
                final UnitsAtHolder units = readUnits(in);
                return new RemoveUnits(
                    units.holderName(), units.holderType(), units.units(), units.ownersById());
              }),
          new Saver<>(
              "unitOwner",
              PlayerOwnerChange.class,
              (change, out) -> {
                out.put("territory", change.getTerritoryName());
                out.putMap(
                    "newOwners",
                    withTextKeys(change.getNewOwnerNamesByUnitId()),
                    JsonPrimitive::new);
                out.putMap(
                    "oldOwners",
                    withTextKeys(change.getOldOwnerNamesByUnitId()),
                    JsonPrimitive::new);
              },
              ChangeSavers::readUnitOwner),
          new Saver<>(
              "unitProperty",
              ObjectPropertyChange.class,
              (change, out) -> {
                out.put("unit", change.getObject().getId().toString());
                out.put("property", change.getProperty());
                out.putValue("newValue", change.getNewValue());
                out.putValue("oldValue", change.getOldValue());
              },
              in -> {
                final Unit unit = (Unit) in.entity(RefKind.UNIT, "unit");
                return new ObjectPropertyChange(
                    unit,
                    readProperty(unit, in),
                    readValueFor(unit, "newValue", in),
                    readValueFor(unit, "oldValue", in));
              }),
          new Saver<>(
              "unitHits",
              UnitDamageReceivedChange.class,
              (change, out) ->
                  writeDamage(
                      change.getNewTotalDamage(),
                      change.getOldTotalDamage(),
                      change.getTerritoriesToNotify(),
                      out),
              ChangeSavers::readUnitHits),
          new Saver<>(
              "unitBombingDamage",
              BombingUnitDamageChange.class,
              (change, out) ->
                  writeDamage(
                      toMap(change.getNewDamage()),
                      toMap(change.getOldDamage()),
                      change.getTerritoriesToNotify(),
                      out),
              ChangeSavers::readBombingDamage),
          new Saver<>(
              "territoryOwner",
              OwnerChange.class,
              (change, out) -> {
                out.put("territory", change.getTerritoryName());
                out.put("newOwner", change.getNewOwnerName());
                out.put("oldOwner", change.getOldOwnerName());
              },
              in ->
                  new OwnerChange(
                      in.name(RefKind.TERRITORY, "territory"),
                      in.nameOrNull(RefKind.PLAYER, "newOwner"),
                      in.nameOrNull(RefKind.PLAYER, "oldOwner"))),
          new Saver<>(
              "resource",
              ChangeResourceChange.class,
              (change, out) -> {
                out.put("player", change.getPlayerName());
                out.put("resource", change.getResourceName());
                out.put("quantity", change.getQuantity());
              },
              in ->
                  new ChangeResourceChange(
                      in.name(RefKind.PLAYER, "player"),
                      in.name(RefKind.RESOURCE, "resource"),
                      in.number("quantity"))),
          new Saver<>(
              "relationship",
              RelationshipChange.class,
              (change, out) -> {
                out.put("player1", change.getPlayer1Name());
                out.put("player2", change.getPlayer2Name());
                out.put("newRelationship", change.getNewRelationshipTypeName());
                out.put("oldRelationship", change.getOldRelationshipTypeName());
              },
              in ->
                  new RelationshipChange(
                      in.name(RefKind.PLAYER, "player1"),
                      in.name(RefKind.PLAYER, "player2"),
                      in.name(RefKind.RELATIONSHIP_TYPE, "oldRelationship"),
                      in.name(RefKind.RELATIONSHIP_TYPE, "newRelationship"))),
          new Saver<>(
              "whoAmI",
              PlayerWhoAmIChange.class,
              (change, out) -> {
                out.put("player", change.getPlayerName());
                out.put("newWhoAmI", change.getEndWhoAmI());
                out.put("oldWhoAmI", change.getStartWhoAmI());
              },
              in ->
                  new PlayerWhoAmIChange(
                      checkWhoAmI(in.stringOrNull("oldWhoAmI")),
                      checkWhoAmI(in.string("newWhoAmI")),
                      in.name(RefKind.PLAYER, "player"))),
          new Saver<>(
              "productionFrontier",
              ProductionFrontierChange.class,
              (change, out) -> {
                out.put("player", change.getPlayerName());
                out.put("newFrontier", change.getEndFrontierName());
                out.put("oldFrontier", change.getStartFrontierName());
              },
              in ->
                  new ProductionFrontierChange(
                      in.name(RefKind.PRODUCTION_FRONTIER, "oldFrontier"),
                      in.name(RefKind.PRODUCTION_FRONTIER, "newFrontier"),
                      in.name(RefKind.PLAYER, "player"))),
          new Saver<>(
              "addProductionRule",
              AddProductionRule.class,
              (change, out) -> writeRule(change.getRule(), change.getFrontier(), out),
              in -> new AddProductionRule(readRule(in), readFrontier(in))),
          new Saver<>(
              "removeProductionRule",
              RemoveProductionRule.class,
              (change, out) -> writeRule(change.getRule(), change.getFrontier(), out),
              in -> new RemoveProductionRule(readRule(in), readFrontier(in))),
          new Saver<>(
              "addAvailableTech",
              AddAvailableTech.class,
              (change, out) ->
                  writeTech(change.getPlayer(), change.getFrontier(), change.getTech(), out),
              in -> new AddAvailableTech(readTechFrontier(in), readTech(in), readPlayer(in))),
          new Saver<>(
              "removeAvailableTech",
              RemoveAvailableTech.class,
              (change, out) ->
                  writeTech(change.getPlayer(), change.getFrontier(), change.getTech(), out),
              in -> new RemoveAvailableTech(readTechFrontier(in), readTech(in), readPlayer(in))),
          new Saver<>(
              "attachmentProperty",
              ChangeAttachmentChange.class,
              (change, out) -> {
                writeAttachment(change.getAttachedTo(), change.getAttachmentName(), out);
                out.put("property", change.getProperty());
                out.putValue("newValue", change.getNewValue());
                out.putValue("oldValue", change.getOldValue());
                out.put("clearFirst", change.isClearFirst());
              },
              in ->
                  new ChangeAttachmentChange(
                      readAttachedTo(in),
                      in.string("attachment"),
                      readValueFor(readAttachment(in), "newValue", in),
                      readValueFor(readAttachment(in), "oldValue", in),
                      readProperty(readAttachment(in), in),
                      in.flag("clearFirst"))),
          new Saver<>(
              "attachmentPropertyReset",
              AttachmentPropertyReset.class,
              (change, out) -> {
                writeAttachment(change.getAttachedTo(), change.getAttachmentName(), out);
                out.put("property", change.getProperty());
                out.putValue("oldValue", change.getOldValue());
              },
              in ->
                  new AttachmentPropertyReset(
                      readAttachedTo(in),
                      in.string("attachment"),
                      readValueFor(readAttachment(in), "oldValue", in),
                      readProperty(readAttachment(in), in))),
          new Saver<>(
              "attachmentPropertyResetUndo",
              AttachmentPropertyResetUndo.class,
              (change, out) -> {
                writeAttachment(change.getAttachedTo(), change.getAttachmentName(), out);
                out.put("property", change.getProperty());
                out.putValue("newValue", change.getNewValue());
              },
              in ->
                  new AttachmentPropertyResetUndo(
                      readAttachedTo(in),
                      in.string("attachment"),
                      readValueFor(readAttachment(in), "newValue", in),
                      readProperty(readAttachment(in), in))),
          new Saver<>(
              "genericTech",
              GenericTechChange.class,
              (change, out) -> {
                writeAttachment(change.getAttachedTo(), change.getAttachmentName(), out);
                out.put("tech", change.getProperty());
                out.put("newValue", change.isNewValue());
                out.put("oldValue", change.isOldValue());
              },
              in ->
                  new GenericTechChange(
                      readAttachedTo(in),
                      in.string("attachment"),
                      in.flag("newValue"),
                      in.flag("oldValue"),
                      readGenericTech(in))),
          new Saver<>(
              "gameProperty",
              SetPropertyChange.class,
              (change, out) -> {
                out.put("property", checkGameProperty(change.getProperty()));
                out.putValue("newValue", change.getValue());
                out.putValue("oldValue", change.getOldValue());
              },
              in ->
                  new SetPropertyChange(
                      checkGameProperty(in.string("property")),
                      readGamePropertyValue("newValue", in),
                      readGamePropertyValue("oldValue", in))),
          new Saver<>(
              "addBattleRecords",
              AddBattleRecordsChange.class,
              (change, out) -> writeRecords(change.getRecordsToAdd(), change.getRound(), out),
              in -> new AddBattleRecordsChange(readRecords(in), in.number("round"))),
          new Saver<>(
              "removeBattleRecords",
              RemoveBattleRecordsChange.class,
              (change, out) -> writeRecords(change.getRecordsToRemove(), change.getRound(), out),
              in -> new RemoveBattleRecordsChange(readRecords(in), in.number("round"))));

  private static final Map<String, Saver<?>> SAVERS_BY_LABEL =
      SAVERS.stream().collect(Collectors.toUnmodifiableMap(Saver::label, saver -> saver));
  private static final Map<Class<?>, Saver<?>> SAVERS_BY_TYPE =
      SAVERS.stream().collect(Collectors.toUnmodifiableMap(Saver::type, saver -> saver));

  private ChangeSavers() {}

  /** Returns the JSON for {@code change}, which belongs to the game of {@code refs}. */
  public static JsonObject write(final Change change, final GameRefResolver refs) {
    final Saver<?> saver = SAVERS_BY_TYPE.get(change.getClass());
    if (saver == null) {
      throw new IllegalArgumentException("Cannot save a change of type " + change.getClass());
    }
    final SaveFields out = new SaveFields(refs);
    out.put(LABEL, saver.label());
    saver.write(change, out);
    return out.json();
  }

  /**
   * Returns the change that {@link #write} was given, for the game of {@code refs}. Units that it
   * adds or removes and that the game does not have yet are created. The caller must not hold the
   * read lock of the game, see {@link GameRefResolver#readAddingUnits}.
   *
   * @throws RuntimeException if the JSON is not a change, refers to something unknown, or has a
   *     value that does not fit. The game is then as it was.
   */
  public static Change read(final JsonObject json, final GameRefResolver refs) {
    return refs.readAddingUnits(
        refsWithNewUnits -> {
          createMissingUnits(json, refsWithNewUnits);
          return readChange(json, refsWithNewUnits);
        });
  }

  /**
   * Adds the units that the change names and that the game does not have yet, so that they can be
   * found before the change is read. The caller must not hold the read lock of the game.
   */
  public static void addMissingUnits(final JsonObject json, final GameRefResolver refs) {
    if (hasMissingUnits(json, refs)) {
      refs.readAddingUnits(
          refsWithNewUnits -> {
            createMissingUnits(json, refsWithNewUnits);
            return null;
          });
    }
  }

  private static boolean hasMissingUnits(final JsonObject json, final GameRefResolver refs) {
    final SaveFields in = new SaveFields(json, refs);
    return switch (in.string(LABEL)) {
      case COMPOSITE ->
          in.array(CHANGES).asList().stream()
              .anyMatch(change -> hasMissingUnits(change.getAsJsonObject(), refs));
      case ADD_UNITS, REMOVE_UNITS ->
          in.objects(UNITS, unit -> unit.id("id")).stream().anyMatch(id -> !refs.hasUnit(id));
      default -> false;
    };
  }

  private static Change readChange(final JsonObject json, final GameRefResolver refs) {
    final SaveFields in = new SaveFields(json, refs);
    final Saver<?> saver = SAVERS_BY_LABEL.get(in.string(LABEL));
    if (saver == null) {
      throw new IllegalArgumentException("Unknown type of change: " + in.string(LABEL));
    }
    return saver.reader().apply(in);
  }

  /**
   * Creates units before anything is read, because a composite change can set the properties of a
   * new unit before it adds the unit.
   */
  private static void createMissingUnits(final JsonObject json, final GameRefResolver refs) {
    final SaveFields in = new SaveFields(json, refs);
    switch (in.string(LABEL)) {
      case COMPOSITE ->
          in.array(CHANGES).forEach(change -> createMissingUnits(change.getAsJsonObject(), refs));
      case ADD_UNITS, REMOVE_UNITS -> in.forEach(UNITS, ChangeSavers::readUnit);
      default -> {}
    }
  }

  /** Without nesting, so that the depth of the JSON does not depend on the number of units. */
  private static void writeAll(final CompositeChange composite, final SaveFields out) {
    final JsonArray changes = new JsonArray();
    composite.flatten().getChanges().forEach(change -> changes.add(write(change, out.refs())));
    out.json().add(CHANGES, changes);
  }

  private static CompositeChange readAll(final SaveFields in) {
    final List<Change> changes = new ArrayList<>();
    in.array(CHANGES)
        .forEach(change -> changes.add(readChange(change.getAsJsonObject(), in.refs())));
    return new CompositeChange(changes);
  }

  /** The common content of {@link AddUnits} and {@link RemoveUnits}. */
  private record UnitsAtHolder(
      String holderName,
      UnitHolderType holderType,
      List<Unit> units,
      Map<UUID, String> ownersById) {}

  private static void writeUnits(
      final String holderName,
      final String holderTypeId,
      final Collection<Unit> units,
      final Map<UUID, String> ownersById,
      final SaveFields out) {
    checkNotNull(ownersById, "Only a save from before June 2022 has units without owners");
    out.put(
        UnitHolderType.fromId(holderTypeId) == UnitHolderType.PLAYER ? "player" : "territory",
        holderName);
    out.putObjects(
        UNITS,
        units,
        (unit, unitOut) -> {
          unitOut.put("id", unit.getId().toString());
          unitOut.putName("type", unit.getType());
          unitOut.put("owner", ownersById.get(unit.getId()));
        });
  }

  private static UnitsAtHolder readUnits(final SaveFields in) {
    final List<Unit> units = in.objects(UNITS, ChangeSavers::readUnit);
    final Map<UUID, String> ownersById = new LinkedHashMap<>();
    in.forEach(UNITS, unit -> ownersById.put(unit.id("id"), unit.string("owner")));
    if (ownersById.size() < units.size()) {
      throw new IllegalArgumentException("Change has a unit twice: " + in.json());
    }
    final boolean isPlayer = in.has("player");
    return new UnitsAtHolder(
        isPlayer ? in.name(RefKind.PLAYER, "player") : in.name(RefKind.TERRITORY, "territory"),
        isPlayer ? UnitHolderType.PLAYER : UnitHolderType.TERRITORY,
        units,
        ownersById);
  }

  private static Unit readUnit(final SaveFields in) {
    return in.refs()
        .getOrCreateUnit(
            in.id("id"),
            (UnitType) in.entity(RefKind.UNIT_TYPE, "type"),
            (GamePlayer) in.entity(RefKind.PLAYER, "owner"));
  }

  private static PlayerOwnerChange readUnitOwner(final SaveFields in) {
    final Map<UUID, String> newOwners = withIdKeys(in.playersByUnit("newOwners"));
    final Map<UUID, String> oldOwners = withIdKeys(in.playersByUnit("oldOwners"));
    if (!newOwners.keySet().equals(oldOwners.keySet())) {
      throw new IllegalArgumentException(
          "New and old owners are not of the same units: " + in.json());
    }
    return new PlayerOwnerChange(newOwners, oldOwners, in.name(RefKind.TERRITORY, "territory"));
  }

  private static void writeDamage(
      final Map<String, Integer> newDamage,
      final Map<String, Integer> oldDamage,
      final Collection<String> territories,
      final SaveFields out) {
    out.putMap("newDamage", newDamage, JsonPrimitive::new);
    out.putMap("oldDamage", oldDamage, JsonPrimitive::new);
    out.putNames("territories", territories);
  }

  private static UnitDamageReceivedChange readUnitHits(final SaveFields in) {
    return new UnitDamageReceivedChange(
        in.numbersByUnit("newDamage"),
        in.numbersByUnit("oldDamage"),
        in.names(RefKind.TERRITORY, "territories"));
  }

  private static BombingUnitDamageChange readBombingDamage(final SaveFields in) {
    return new BombingUnitDamageChange(
        new IntegerMap<>(in.numbersByUnit("newDamage")),
        new IntegerMap<>(in.numbersByUnit("oldDamage")),
        in.names(RefKind.TERRITORY, "territories"));
  }

  private static void writeRule(
      final ProductionRule rule, final ProductionFrontier frontier, final SaveFields out) {
    out.putName("rule", rule);
    out.putName("frontier", frontier);
  }

  private static ProductionRule readRule(final SaveFields in) {
    return (ProductionRule) in.entity(RefKind.PRODUCTION_RULE, "rule");
  }

  private static ProductionFrontier readFrontier(final SaveFields in) {
    return (ProductionFrontier) in.entity(RefKind.PRODUCTION_FRONTIER, "frontier");
  }

  private static void writeTech(
      final GamePlayer player,
      final TechnologyFrontier frontier,
      final TechAdvance tech,
      final SaveFields out) {
    out.putName("player", player);
    out.put("frontier", frontier.getName());
    out.putName("tech", tech);
  }

  private static GamePlayer readPlayer(final SaveFields in) {
    return (GamePlayer) in.entity(RefKind.PLAYER, "player");
  }

  private static TechnologyFrontier readTechFrontier(final SaveFields in) {
    return getTechnologyFrontierOrThrow(readPlayer(in), in.string("frontier"));
  }

  private static TechAdvance readTech(final SaveFields in) {
    return (TechAdvance) in.entity(RefKind.TECH_ADVANCE, "tech");
  }

  private static void writeAttachment(
      final Attachable attachedTo, final String attachmentName, final SaveFields out) {
    out.json().add("attachedTo", out.refs().writeRef(attachedTo));
    out.put("attachment", attachmentName);
  }

  private static Attachable readAttachedTo(final SaveFields in) {
    return (Attachable) in.refs().readRef(in.object("attachedTo"));
  }

  private static IAttachment readAttachment(final SaveFields in) {
    final @Nullable IAttachment attachment =
        readAttachedTo(in).getAttachment(in.string("attachment"));
    if (attachment == null) {
      throw new IllegalStateException("Change refers to an unknown attachment: " + in.json());
    }
    return attachment;
  }

  private static String readProperty(final DynamicallyModifiable owner, final SaveFields in) {
    return PropertyTypes.getPresentName(owner, in.string("property"));
  }

  /** Reads a value for the property of {@code owner} that the change names. */
  private static @Nullable Object readValueFor(
      final DynamicallyModifiable owner, final String field, final SaveFields in) {
    final Object value = in.value(field);
    PropertyTypes.checkValue(owner, readProperty(owner, in), value);
    return value;
  }

  private static String readGenericTech(final SaveFields in) {
    final String tech = in.string("tech");
    if (!((TechAttachment) readAttachment(in)).getGenericTech().containsKey(tech)) {
      throw new IllegalStateException("Change refers to an unknown tech: " + tech);
    }
    return tech;
  }

  private static String checkGameProperty(final String property) {
    if (!GAME_PROPERTIES.containsKey(property)) {
      throw new IllegalArgumentException("Game property cannot be changed: " + property);
    }
    return property;
  }

  /** Null if the property was never set. */
  private static @Nullable Object readGamePropertyValue(final String field, final SaveFields in) {
    return GAME_PROPERTIES.get(in.string("property")).cast(in.value(field));
  }

  private static @Nullable String checkWhoAmI(final @Nullable String whoAmI) {
    if (whoAmI != null) {
      GamePlayer.checkWhoAmI(whoAmI);
    }
    return whoAmI;
  }

  private static void writeRecords(
      final BattleRecords records, final int round, final SaveFields out) {
    out.put("round", round);
    out.json().add("records", new BattleRecordsSaver().write(records, out.refs()));
  }

  private static BattleRecords readRecords(final SaveFields in) {
    return new BattleRecordsSaver().read(in.object("records"), in.refs());
  }

  private static Map<String, String> withTextKeys(final Map<UUID, String> namesById) {
    final Map<String, String> result = new LinkedHashMap<>();
    namesById.forEach((id, name) -> result.put(id.toString(), name));
    return result;
  }

  private static Map<UUID, String> withIdKeys(final Map<String, String> namesById) {
    final Map<UUID, String> result = new LinkedHashMap<>();
    namesById.forEach((id, name) -> result.put(UUID.fromString(id), name));
    return result;
  }

  private static Map<String, Integer> toMap(final IntegerMap<String> numbers) {
    final Map<String, Integer> result = new LinkedHashMap<>();
    numbers.entrySet().forEach(entry -> result.put(entry.getKey(), entry.getValue()));
    return result;
  }

  private record Saver<T extends Change>(
      String label,
      Class<? extends T> type,
      BiConsumer<T, SaveFields> writer,
      Function<SaveFields, T> reader) {

    void write(final Change change, final SaveFields out) {
      writer.accept(type.cast(change), out);
    }
  }
}
