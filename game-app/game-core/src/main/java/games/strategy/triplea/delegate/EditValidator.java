package games.strategy.triplea.delegate;

import com.google.common.base.Preconditions;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.RelationshipType;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.Constants;
import games.strategy.triplea.Properties;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.move.validation.AirMovementValidator;
import games.strategy.triplea.util.TransportUtils;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import org.triplea.java.collections.CollectionUtils;
import org.triplea.java.collections.IntegerMap;
import org.triplea.util.Triple;

/** Provides some static methods for validating game edits. */
final class EditValidator {
  private EditValidator() {}

  private static @Nullable String validateTerritoryBasic(
      final GameData data, final Territory territory) {
    // territory cannot be in an UndoableMove route
    final List<UndoableMove> moves = data.getMoveDelegate().getMovesMade();
    for (final UndoableMove move : moves) {
      if (move.getRoute().getStart().equals(territory)
          || move.getRoute().getEnd().equals(territory)) {
        return I18n.text("rules.EditValidator.pendingMove");
      }
    }
    return null;
  }

  static String validateChangeTerritoryOwner(final GameData data, final Territory territory) {
    if (territory.isWater()
        && territory.getOwner().isNull()
        && TerritoryAttachment.get(territory).isEmpty()) {
      return I18n.text("rules.EditValidator.waterWithoutAttachment");
    }
    return validateTerritoryBasic(data, territory);
  }

  static String validateAddUnits(
      final GameData data, final Territory territory, final Collection<Unit> units) {
    if (units.isEmpty()) {
      return I18n.text("rules.EditValidator.noUnitsSelected");
    }
    final GamePlayer player = CollectionUtils.getAny(units).getOwner();
    // check land/water sanity
    if (territory.isWater()) {
      if (units.isEmpty() || !units.stream().allMatch(Matches.unitIsSea())) {
        if (units.stream().anyMatch(Matches.unitIsLand())) {
          if (units.isEmpty() || !units.stream().allMatch(Matches.alliedUnit(player))) {
            return I18n.text("rules.EditValidator.mixedNationalities");
          }
          final Predicate<Unit> friendlySeaTransports =
              Matches.unitIsSeaTransport().and(Matches.unitIsSea()).and(Matches.alliedUnit(player));
          final Collection<Unit> seaTransports =
              CollectionUtils.getMatches(units, friendlySeaTransports);
          final Collection<Unit> landUnitsToAdd =
              CollectionUtils.getMatches(units, Matches.unitIsLand());
          if (landUnitsToAdd.isEmpty()
              || !landUnitsToAdd.stream().allMatch(Matches.unitCanBeTransported())) {
            return I18n.text("rules.EditValidator.notTransportable");
          }
          seaTransports.addAll(territory.getMatches(friendlySeaTransports));
          if (seaTransports.isEmpty()) {
            return I18n.text("rules.EditValidator.notEnoughTransports");
          }
          final Map<Unit, Unit> mapLoading =
              TransportUtils.mapTransportsToLoad(landUnitsToAdd, seaTransports);
          if (!mapLoading.keySet().containsAll(landUnitsToAdd)) {
            return I18n.text("rules.EditValidator.notEnoughTransports");
          }
        }
        if (units.stream().anyMatch(Matches.unitIsAir())) {
          if (units.stream()
              .anyMatch(Matches.unitIsAir().and(Matches.unitCanLandOnCarrier().negate()))) {
            return I18n.text("rules.EditValidator.airCannotLandOnCarriers");
          }
          // Set up matches
          final Predicate<Unit> friendlyCarriers =
              Matches.unitIsCarrier().and(Matches.alliedUnit(player));
          final Predicate<Unit> friendlyAirUnits =
              Matches.unitIsAir().and(Matches.alliedUnit(player));
          final List<List<Unit>> unitPartitions =
              territory.partitionUnitsBy(List.of(friendlyCarriers, friendlyAirUnits));
          // Determine transport capacity
          final int carrierCapacityTotal =
              AirMovementValidator.carrierCapacity(unitPartitions.getFirst(), territory)
                  + AirMovementValidator.carrierCapacity(units, territory);
          final int carrierCost =
              AirMovementValidator.carrierCost(unitPartitions.getLast())
                  + AirMovementValidator.carrierCost(units);
          if (carrierCapacityTotal < carrierCost) {
            return I18n.text("rules.EditValidator.notEnoughCarrierSpace");
          }
        }
      }
    } else if (units.stream().anyMatch(Matches.unitIsSea())) {
      return I18n.text("rules.EditValidator.seaUnitsOnLand");
    }

    return validateTerritoryBasic(data, territory);
  }

  static @Nullable String validateRemoveUnits(
      final GameData data, final Territory territory, final Collection<Unit> units) {
    if (units.isEmpty()) {
      return I18n.text("rules.EditValidator.noUnitsSelected");
    }
    /*
     * all units should be same owner
     * if (!Match.allMatch(units, Matches.unitIsOwnedBy(player)))
     * return "Not all units have the same owner";
     */
    final String result = validateTerritoryBasic(data, territory);
    if (result != null) {
      return result;
    }
    // if transport selected, all transported units must be deleted too
    for (final Unit unit : CollectionUtils.getMatches(units, Matches.unitCanTransport())) {
      if (!units.containsAll(unit.getTransporting())) {
        return I18n.text("rules.EditValidator.transportWithoutCargo");
      }
    }
    // if transported units selected, transport must be deleted too
    for (final Unit unit : CollectionUtils.getMatches(units, Matches.unitCanBeTransported())) {
      final Unit transport = unit.getTransportedBy();
      if (transport != null && !units.contains(transport)) {
        return I18n.text("rules.EditValidator.cargoWithoutTransport");
      }
    }
    // TODO: if carrier selected, all carried planes must be deleted too
    // TODO: if carried planes selected, carrier must be deleted too
    return null;
  }

  static @Nullable String validateAddTech(
      final GameState data, final Collection<TechAdvance> techs, final GamePlayer player) {
    if (techs == null) {
      return I18n.text("rules.EditValidator.noTechSelected");
    }
    if (player == null) {
      return I18n.text("rules.EditValidator.noPlayerSelected");
    }
    if (!Properties.getTechDevelopment(data.getProperties())) {
      return I18n.text("rules.EditValidator.techNotEnabled");
    }
    if (player.getAttachment(Constants.TECH_ATTACHMENT_NAME) == null) {
      return I18n.text("rules.EditValidator.noTechAttachment");
    }
    for (final TechAdvance tech : techs) {
      if (tech == null) {
        return I18n.text("rules.EditValidator.noTechSelected");
      }
      if (!TechnologyDelegate.getAvailableTechs(player, data.getTechnologyFrontier())
          .contains(tech)) {
        return I18n.text("rules.EditValidator.techNotAvailable");
      }
    }
    return null;
  }

  static @Nullable String validateRemoveTech(
      final GameState data, final Collection<TechAdvance> techs, final GamePlayer player) {
    if (techs == null) {
      return I18n.text("rules.EditValidator.noTechSelected");
    }
    if (player == null) {
      return I18n.text("rules.EditValidator.noPlayerSelected");
    }
    if (!Properties.getTechDevelopment(data.getProperties())) {
      return I18n.text("rules.EditValidator.techNotEnabled");
    }
    for (final TechAdvance tech : techs) {
      if (tech == null) {
        return I18n.text("rules.EditValidator.noTechSelected");
      }
      if (!TechTracker.getCurrentTechAdvances(player, data.getTechnologyFrontier())
          .contains(tech)) {
        return I18n.text("rules.EditValidator.playerDoesNotHaveTech");
      }
      if (tech.getProperty().equals(TechAdvance.TECH_PROPERTY_INDUSTRIAL_TECHNOLOGY)) {
        return I18n.text(
            "rules.EditValidator.cannotRemoveTech", TechAdvance.TECH_NAME_INDUSTRIAL_TECHNOLOGY);
      }
      if (tech.getProperty().equals(TechAdvance.TECH_PROPERTY_IMPROVED_SHIPYARDS)) {
        return I18n.text(
            "rules.EditValidator.cannotRemoveTech", TechAdvance.TECH_NAME_IMPROVED_SHIPYARDS);
      }
    }
    return null;
  }

  static @Nullable String validateChangeHitDamage(
      final GameData data, final IntegerMap<Unit> unitDamageMap, final Territory territory) {
    if (unitDamageMap == null || unitDamageMap.isEmpty()) {
      return I18n.text("rules.EditValidator.noDamage");
    }
    final String result = validateTerritoryBasic(data, territory);
    if (result != null) {
      return result;
    }
    final Collection<Unit> units = new ArrayList<>(unitDamageMap.keySet());
    if (!territory.getUnits().containsAll(units)) {
      return I18n.text("rules.EditValidator.unitsNotInTerritory");
    }
    final GamePlayer player = CollectionUtils.getAny(units).getOwner();
    // all units should be same owner
    if (units.isEmpty() || !units.stream().allMatch(Matches.unitIsOwnedBy(player))) {
      return I18n.text("rules.EditValidator.differentOwners");
    }
    if (units.isEmpty() || !units.stream().allMatch(Matches.unitHasMoreThanOneHitPointTotal())) {
      return I18n.text("rules.EditValidator.onlyOneHitPoint");
    }
    for (final Unit u : units) {
      final int dmg = unitDamageMap.getInt(u);
      if (dmg < 0 || dmg >= u.getUnitAttachment().getHitPoints()) {
        return I18n.text("rules.EditValidator.invalidHitDamage");
      }
    }
    return null;
  }

  static @Nullable String validateChangeBombingDamage(
      final GameData data, final IntegerMap<Unit> unitDamageMap, final Territory territory) {
    if (unitDamageMap == null || unitDamageMap.isEmpty()) {
      return I18n.text("rules.EditValidator.noDamage");
    }
    final String result = validateTerritoryBasic(data, territory);
    if (result != null) {
      return result;
    }
    if (!Properties.getDamageFromBombingDoneToUnitsInsteadOfTerritories(data.getProperties())) {
      return I18n.text("rules.EditValidator.bombingDamageNotAllowed");
    }
    final Collection<Unit> units = new ArrayList<>(unitDamageMap.keySet());
    if (!territory.getUnits().containsAll(units)) {
      return I18n.text("rules.EditValidator.unitsNotInTerritory");
    }
    final GamePlayer player = CollectionUtils.getAny(units).getOwner();
    // all units should be same owner
    if (units.isEmpty() || !units.stream().allMatch(Matches.unitIsOwnedBy(player))) {
      return I18n.text("rules.EditValidator.differentOwners");
    }
    if (units.isEmpty() || !units.stream().allMatch(Matches.unitCanBeDamaged())) {
      return I18n.text("rules.EditValidator.cannotTakeBombingDamage");
    }
    for (final Unit u : units) {
      final int dmg = unitDamageMap.getInt(u);
      if (dmg < 0 || dmg > u.getHowMuchDamageCanThisUnitTakeTotal(territory)) {
        return I18n.text("rules.EditValidator.invalidBombingDamage");
      }
    }
    return null;
  }

  static @Nullable String validateChangePoliticalRelationships(
      final Collection<Triple<GamePlayer, GamePlayer, RelationshipType>> relationshipChanges) {
    Preconditions.checkArgument(!relationshipChanges.isEmpty());
    for (final Triple<GamePlayer, GamePlayer, RelationshipType> relationshipChange :
        relationshipChanges) {
      if (relationshipChange.getFirst() == null || relationshipChange.getSecond() == null) {
        return I18n.text("rules.EditValidator.noPlayers");
      }
      if (relationshipChange.getThird() == null) {
        return I18n.text("rules.EditValidator.noRelationship");
      }
    }
    return null;
  }
}
