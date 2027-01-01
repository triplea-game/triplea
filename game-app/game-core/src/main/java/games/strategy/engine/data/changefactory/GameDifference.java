package games.strategy.engine.data.changefactory;

import com.google.common.collect.Iterables;
import games.strategy.engine.data.Attachable;
import games.strategy.engine.data.Change;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.DynamicallyModifiable;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.IAttachment;
import games.strategy.engine.data.NamedUnitHolder;
import games.strategy.engine.data.ProductionFrontier;
import games.strategy.engine.data.RelationshipTracker;
import games.strategy.engine.data.RelationshipType;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.TechnologyFrontier;
import games.strategy.engine.data.TechnologyFrontierList;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.PropertyValues;
import games.strategy.triplea.attachments.TechAttachment;
import games.strategy.triplea.delegate.data.BattleRecords;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import lombok.experimental.UtilityClass;

/**
 * Finds the change that makes one game on a map equal to another one on the same map. So the
 * current values of a game can be saved as a change of its map, without a format of their own.
 */
@UtilityClass
public class GameDifference {

  /**
   * Returns the change from {@code from} to {@code to}. It has parts of both games, so it can't be
   * performed, but only written with {@link ChangeSavers}. What no change can alter is left out,
   * eg: which territories are connected.
   *
   * @throws IllegalStateException if {@code to} has something that {@code from} lacks and that no
   *     change can add, eg: a territory.
   */
  public static CompositeChange between(final GameData from, final GameData to) {
    final Counterparts counterparts =
        new Counterparts(new GameRefResolver(from), new GameRefResolver(to));
    final List<Change> changes = new ArrayList<>();
    changes.addAll(createUnitsInNoPlace(from, to));
    changes.addAll(moveUnits(places(to), counterparts));
    for (final Unit unit : to.getUnits()) {
      changes.addAll(changeProperties(findOrCreateUnit(unit, from), unit, counterparts));
    }
    for (final Territory territory : to.getMap().getTerritories()) {
      final Territory old = counterparts.of(territory);
      if (!old.getOwner().equals(territory.getOwner())) {
        changes.add(ChangeFactory.changeOwner(old, territory.getOwner()));
      }
    }
    for (final GamePlayer player : to.getPlayerList().getPlayers()) {
      changes.addAll(
          changePlayer(
              counterparts.of(player), player, to.getResourceList().getResources(), counterparts));
    }
    for (final String name : to.getProductionFrontierList().getProductionFrontierNames()) {
      final ProductionFrontier frontier =
          to.getProductionFrontierList().getProductionFrontier(name);
      changes.addAll(changeRules(counterparts.of(frontier), frontier));
    }
    changes.addAll(
        changeRelationships(
            from.getRelationshipTracker(),
            to.getRelationshipTracker(),
            to.getPlayerList().getPlayers()));
    for (final Attachable attachable : attachables(to)) {
      changes.addAll(changeAttachments(counterparts.of(attachable), attachable, counterparts));
    }
    changes.addAll(
        addBattleRecords(
            from.getBattleRecordsList().getBattleRecordsMap(),
            to.getBattleRecordsList().getBattleRecordsMap()));
    return new CompositeChange(changes);
  }

  /** Finds the entity of one game that has the name or id of one in the other game. */
  private record Counterparts(GameRefResolver from, GameRefResolver to) {
    @SuppressWarnings("unchecked")
    <T> T of(final T entity) {
      return (T) from.resolve(to.refFor(entity));
    }
  }

  private static List<NamedUnitHolder> places(final GameData data) {
    return Stream.<NamedUnitHolder>concat(
            data.getMap().getTerritories().stream(), data.getPlayerList().getPlayers().stream())
        .toList();
  }

  /**
   * Adds units and removes them at once, which only makes them known. The state of a delegate can
   * mention dead units, and later changes can add these.
   */
  private static List<Change> createUnitsInNoPlace(final GameData from, final GameData to) {
    final Set<Unit> units = new LinkedHashSet<>(to.getUnits().getUnits());
    units.removeIf(unit -> from.getUnits().get(unit.getId()) != null);
    places(to).forEach(place -> units.removeAll(place.getUnits()));
    final Territory anyTerritory = Iterables.get(from.getMap().getTerritories(), 0);
    return units.isEmpty()
        ? List.of()
        : List.of(
            ChangeFactory.addUnits(anyTerritory, units),
            ChangeFactory.removeUnits(anyTerritory, units));
  }

  /** The order of the units in a place counts too, so the units there are all taken and put. */
  private static List<Change> moveUnits(
      final List<NamedUnitHolder> places, final Counterparts counterparts) {
    final List<Change> removals = new ArrayList<>();
    final List<Change> additions = new ArrayList<>();
    for (final NamedUnitHolder place : places) {
      final NamedUnitHolder old = counterparts.of(place);
      if (List.copyOf(old.getUnits()).equals(List.copyOf(place.getUnits()))) {
        continue;
      }
      if (!old.getUnits().isEmpty()) {
        removals.add(ChangeFactory.removeUnits(old, old.getUnits()));
      }
      if (!place.getUnits().isEmpty()) {
        additions.add(ChangeFactory.addUnits(place, place.getUnits()));
      }
    }
    return Stream.concat(removals.stream(), additions.stream()).toList();
  }

  /** Doesn't add a new unit to the game. */
  private static Unit findOrCreateUnit(final Unit unit, final GameData data) {
    final @Nullable Unit existing = data.getUnits().get(unit.getId());
    return existing != null
        ? existing
        : new Unit(
            unit.getId(),
            data.getUnitTypeList().getUnitTypeOrThrow(unit.getType().getName()),
            data.getPlayerList().getPlayerId(unit.getOwner().getName()),
            data);
  }

  private static List<Change> changeProperties(
      final Unit old, final Unit unit, final Counterparts counterparts) {
    return findNewValues(old, unit, counterparts).entrySet().stream()
        .map(value -> ChangeFactory.unitPropertyChange(old, value.getValue(), value.getKey()))
        .toList();
  }

  /** Returns the values that differ, which can be null, by the names of their properties. */
  private static Map<String, Object> findNewValues(
      final DynamicallyModifiable old,
      final DynamicallyModifiable current,
      final Counterparts counterparts) {
    final Map<String, Object> newValues = new LinkedHashMap<>();
    for (final String name : PropertyTypes.getNames(current)) {
      final Object value = current.getPropertyOrThrow(name).getValue();
      if (!PropertyValues.areSame(
          PropertyValues.write(old.getPropertyOrThrow(name).getValue(), counterparts.from()),
          PropertyValues.write(value, counterparts.to()))) {
        newValues.put(name, value);
      }
    }
    return newValues;
  }

  private static List<Change> changePlayer(
      final GamePlayer old,
      final GamePlayer player,
      final Collection<Resource> resources,
      final Counterparts counterparts) {
    final List<Change> changes = new ArrayList<>();
    if (!old.getWhoAmI().equals(player.getWhoAmI())) {
      changes.add(ChangeFactory.changePlayerWhoAmIChange(old, player.getWhoAmI()));
    }
    for (final Resource resource : resources) {
      final int gain =
          player.getResources().getQuantity(resource)
              - old.getResources().getQuantity(counterparts.of(resource));
      if (gain != 0) {
        changes.add(ChangeFactory.changeResourcesChange(old, resource, gain));
      }
    }
    final @Nullable ProductionFrontier frontier = player.getProductionFrontier();
    if (frontier != null && !frontier.getName().equals(old.getProductionFrontier().getName())) {
      changes.add(ChangeFactory.changeProductionFrontier(old, frontier));
    }
    for (final TechnologyFrontier techs : player.getTechnologyFrontierList().getFrontiers()) {
      final TechnologyFrontier oldTechs =
          TechnologyFrontierList.getTechnologyFrontierOrThrow(old, techs.getName());
      if (!oldTechs.getTechs().equals(techs.getTechs())) {
        oldTechs
            .getTechs()
            .forEach(tech -> changes.add(ChangeFactory.removeAvailableTech(oldTechs, tech, old)));
        techs
            .getTechs()
            .forEach(tech -> changes.add(ChangeFactory.addAvailableTech(techs, tech, player)));
      }
    }
    return changes;
  }

  /** The order of the rules counts too, as that of the units does. */
  private static List<Change> changeRules(
      final ProductionFrontier old, final ProductionFrontier frontier) {
    return old.getRules().equals(frontier.getRules())
        ? List.of()
        : Stream.concat(
                old.getRules().stream().map(rule -> ChangeFactory.removeProductionRule(rule, old)),
                frontier.getRules().stream()
                    .map(rule -> ChangeFactory.addProductionRule(rule, frontier)))
            .toList();
  }

  private static List<Change> changeRelationships(
      final RelationshipTracker old,
      final RelationshipTracker current,
      final List<GamePlayer> players) {
    final List<Change> changes = new ArrayList<>();
    for (int i = 0; i < players.size(); i++) {
      for (final GamePlayer other : players.subList(i + 1, players.size())) {
        final RelationshipType oldType = old.getRelationshipType(players.get(i), other);
        final RelationshipType type = current.getRelationshipType(players.get(i), other);
        if (!type.equals(oldType)) {
          changes.add(ChangeFactory.relationshipChange(players.get(i), other, oldType, type));
        }
      }
    }
    return changes;
  }

  private static List<Attachable> attachables(final GameData data) {
    return Stream.<Collection<? extends Attachable>>of(
            data.getUnitTypeList().getAllUnitTypes(),
            data.getPlayerList().getPlayers(),
            data.getMap().getTerritories(),
            data.getResourceList().getResources(),
            data.getRelationshipTypeList().getAllRelationshipTypes(),
            data.getTerritoryEffectList().values(),
            data.getTechnologyFrontier().getTechs())
        .<Attachable>flatMap(Collection::stream)
        .toList();
  }

  private static List<Change> changeAttachments(
      final Attachable old, final Attachable current, final Counterparts counterparts) {
    if (!old.getAttachments().keySet().equals(current.getAttachments().keySet())) {
      throw new IllegalStateException(
          "%s has other attachments: %s, %s"
              .formatted(
                  current, old.getAttachments().keySet(), current.getAttachments().keySet()));
    }
    final List<Change> changes = new ArrayList<>();
    for (final IAttachment attachment : current.getAttachments().values()) {
      final IAttachment oldAttachment = old.getAttachment(attachment.getName());
      findNewValues(oldAttachment, attachment, counterparts)
          .forEach(
              (name, value) ->
                  changes.add(ChangeFactory.attachmentPropertyChange(oldAttachment, value, name)));
      if (attachment instanceof TechAttachment techs) {
        changes.addAll(changeGenericTechs((TechAttachment) oldAttachment, techs));
      }
    }
    return changes;
  }

  private static List<Change> changeGenericTechs(
      final TechAttachment old, final TechAttachment current) {
    return current.getGenericTech().entrySet().stream()
        .filter(tech -> !tech.getValue().equals(old.getGenericTech().get(tech.getKey())))
        .map(tech -> ChangeFactory.genericTechChange(old, tech.getValue(), tech.getKey()))
        .toList();
  }

  private static List<Change> addBattleRecords(
      final Map<Integer, BattleRecords> old, final Map<Integer, BattleRecords> current) {
    return current.entrySet().stream()
        .filter(records -> !old.containsKey(records.getKey()))
        // left behind by an undone change
        .filter(records -> !BattleRecords.getAllRecords(records.getValue()).isEmpty())
        .<Change>map(records -> new AddBattleRecordsChange(records.getValue(), records.getKey()))
        .toList();
  }
}
