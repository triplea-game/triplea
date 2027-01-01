package games.strategy.triplea.delegate.battle.steps.retreat;

import static games.strategy.triplea.delegate.battle.BattleState.Side.OFFENSE;
import static games.strategy.triplea.delegate.battle.BattleState.UnitBattleFilter.ALIVE;
import static games.strategy.triplea.delegate.battle.BattleState.UnitBattleFilter.REMOVED_CASUALTY;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.TransportTracker;
import games.strategy.triplea.delegate.battle.BattleState;
import games.strategy.triplea.delegate.battle.IBattle;
import games.strategy.triplea.delegate.battle.MustFightBattle;
import games.strategy.triplea.formatter.MyFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import javax.annotation.Nullable;
import lombok.AllArgsConstructor;
import org.triplea.java.collections.CollectionUtils;

@AllArgsConstructor
class RetreaterGeneral implements Retreater {

  private final BattleState battleState;

  @Override
  public Collection<Unit> getRetreatUnits() {
    final Collection<Unit> retreatUnits = new HashSet<>(battleState.filterUnits(ALIVE, OFFENSE));
    // some units might have been removed from the battle (such as infra) so grab all units at the
    // battle site
    retreatUnits.addAll(
        battleState
            .getBattleSite()
            .getUnitCollection()
            .getMatches(
                Matches.unitIsOwnedBy(battleState.getPlayer(OFFENSE))
                    .and(Matches.unitIsSubmerged().negate())));
    retreatUnits.removeAll(battleState.filterUnits(REMOVED_CASUALTY));
    return retreatUnits;
  }

  @Override
  public Collection<Territory> getPossibleRetreatSites(final Collection<Unit> retreatUnits) {
    // Air units retreat to the battle site, not to retreatTo, so they do not
    // constrain target selection by territory-effect unit restrictions.
    final Collection<Unit> groundedRetreatUnits =
        CollectionUtils.getMatches(retreatUnits, Matches.unitIsAir().negate());
    final Collection<Territory> allRetreatTerritories =
        CollectionUtils.getMatches(
            battleState.getAttackerRetreatTerritories(),
            Matches.territoryEffectsAllowUnits(groundedRetreatUnits));
    return retreatUnits.stream().anyMatch(Matches.unitIsSea())
        ? CollectionUtils.getMatches(allRetreatTerritories, Matches.territoryIsWater())
        : new ArrayList<>(allRetreatTerritories);
  }

  @Override
  public MustFightBattle.RetreatType getRetreatType() {
    return MustFightBattle.RetreatType.DEFAULT;
  }

  @Override
  public RetreatChanges computeChanges(final Territory retreatTo) {
    final Collection<Unit> retreatUnits = getRetreatUnits();

    final CompositeChange change = new CompositeChange();
    final List<RetreatHistoryChild> historyChildren = new ArrayList<>();

    change.add(computeDependentUnitChanges(retreatTo, retreatUnits));

    final Collection<Unit> airRetreating =
        CollectionUtils.getMatches(
            retreatUnits,
            Matches.unitIsAir().and(Matches.unitIsOwnedBy(battleState.getPlayer(OFFENSE))));

    if (!airRetreating.isEmpty()) {
      battleState.retreatUnits(OFFENSE, airRetreating);
      final String transcriptText = MyFormatter.unitsToText(airRetreating) + " retreated";
      historyChildren.add(RetreatHistoryChild.of(transcriptText, new ArrayList<>(airRetreating)));
    }

    final Collection<Unit> nonAirRetreating = new HashSet<>(retreatUnits);
    nonAirRetreating.removeAll(airRetreating);
    nonAirRetreating.addAll(battleState.getDependentUnits(nonAirRetreating));

    if (!nonAirRetreating.isEmpty()) {
      battleState.retreatUnits(OFFENSE, nonAirRetreating);
      historyChildren.add(
          RetreatHistoryChild.of(
              MyFormatter.unitsToText(nonAirRetreating) + " retreated to " + retreatTo.getName(),
              new ArrayList<>(nonAirRetreating)));
      change.add(ChangeFactory.moveUnits(battleState.getBattleSite(), retreatTo, nonAirRetreating));
      for (final Unit unit : nonAirRetreating) {
        if (!unit.getUnloaded().isEmpty()) {
          change.add(
              ChangeFactory.unitPropertyChange(
                  unit, true, Unit.PropertyName.MOVED_AFTER_UNLOADING));
        }
      }
    }

    return RetreatChanges.of(change, historyChildren);
  }

  private Change computeDependentUnitChanges(
      final Territory retreatTo, final Collection<Unit> retreatUnits) {
    final CompositeChange change = new CompositeChange();
    for (final Unit transport :
        CollectionUtils.getMatches(retreatUnits, Matches.unitIsSeaTransport())) {
      final Territory landing = findLanding(transport);
      if (landing == null) {
        continue;
      }
      // Cargo that never left the transport retreats with it, and lost cargo doesn't come back.
      final Collection<Unit> landed =
          new HashSet<>(
              CollectionUtils.getMatches(
                  battleState.getTransportDependents(List.of(transport)),
                  Matches.unitIsInTerritory(landing)));
      final Collection<IBattle> battlesAtLanding =
          CollectionUtils.getMatches(
              battleState.getDependentBattles(), battle -> battle.getTerritory().equals(landing));
      battlesAtLanding.forEach(
          battle -> landed.addAll(battle.getDependentUnits(List.of(transport))));
      if (landed.isEmpty()) {
        continue;
      }
      final Route route = new Route(battleState.getBattleSite(), landing);
      battlesAtLanding.forEach(battle -> change.add(battle.removeAttack(route, landed)));
      TransportTracker.reloadTransports(List.of(transport), change);
      change.add(ChangeFactory.moveUnits(landing, retreatTo, landed));
    }
    return change;
  }

  private @Nullable Territory findLanding(final Unit transport) {
    final Territory unloadedTo = TransportTracker.getTerritoryTransportHasUnloadedTo(transport);
    if (unloadedTo != null) {
      return unloadedTo;
    }
    // Without a noncombat move, the unit state is reset before the battles, and the transport no
    // longer knows what it unloaded. Attacking cargo is still linked to it.
    return battleState.getDependentBattles().stream()
        .filter(battle -> !battle.getDependentUnits(List.of(transport)).isEmpty())
        .map(IBattle::getTerritory)
        .findAny()
        .orElse(null);
  }
}
