package games.strategy.triplea.odds.calculator;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.TerritoryEffect;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.Properties;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.TerritoryEffectHelper;
import games.strategy.triplea.delegate.battle.BattleTracker;
import games.strategy.triplea.delegate.battle.IBattle;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import org.triplea.java.collections.CollectionUtils;

/** A battle the attacker has set up during combat move, with the units each side would field. */
public record PendingBattleSetup(
    Territory territory,
    GamePlayer attacker,
    GamePlayer defender,
    List<Unit> attackingUnits,
    List<Unit> defendingUnits,
    Collection<TerritoryEffect> territoryEffects,
    boolean amphibious) {

  /**
   * Finds every territory where the attacker's units share the territory with enemy units that
   * would fight, whether the units moved there this turn or were already there, as the battle
   * delegate sets up both. Sides are picked the same way the battle calculator prefills them.
   * Bombing raids are left out, as are enemy stacks of only infrastructure and stand-offs where
   * neither side can hit, where the engine makes no battle either. Caller must hold the data read
   * lock. Only for the host, whose battle tracker knows this turn's bombing raids.
   */
  public static List<PendingBattleSetup> findAll(final GameData data, final GamePlayer attacker) {
    final BattleTracker tracker = AbstractMoveDelegate.getBattleTracker(data);
    return findAll(data, attacker, territory -> notRaiding(tracker, territory));
  }

  /**
   * As {@link #findAll(GameData, GamePlayer)}, for a player who joined a hosted game: their battle
   * tracker isn't kept up to date, so raiders are told by their in-combat mark instead.
   */
  public static List<PendingBattleSetup> findAllForJoinedPlayer(
      final GameData data, final GamePlayer attacker) {
    return findAll(data, attacker, PendingBattleSetup::notMarkedAsRaiding);
  }

  private static List<PendingBattleSetup> findAll(
      final GameData data,
      final GamePlayer attacker,
      final Function<Territory, Predicate<Unit>> notRaidingIn) {
    final List<PendingBattleSetup> battles = new ArrayList<>();
    for (final Territory territory : data.getMap().getTerritories()) {
      final Predicate<Unit> notRaiding = notRaidingIn.apply(territory);
      final List<Unit> own =
          territory.getUnitCollection().getMatches(Matches.unitIsOwnedBy(attacker).and(notRaiding));
      final List<Unit> enemies =
          territory.getUnitCollection().getMatches(Matches.enemyUnit(attacker));
      if (own.isEmpty()
          || own.stream().allMatch(Matches.unitIsInfrastructure())
          || enemies.isEmpty()
          || enemies.stream().allMatch(Matches.unitIsInfrastructure())
          || isStalemate(data, own, enemies)) {
        continue;
      }
      final AttackerAndDefenderSelector.AttackerAndDefender sides =
          AttackerAndDefenderSelector.builder()
              .players(data.getPlayerList().getPlayers())
              .currentPlayer(attacker)
              .relationshipTracker(data.getRelationshipTracker())
              .territory(territory)
              .build()
              .getAttackerAndDefender();
      if (!sides.getAttacker().map(attacker::equals).orElse(false)
          || sides.getDefender().isEmpty()) {
        continue;
      }
      final boolean isLand = !territory.isWater();
      final List<Unit> attacking =
          CollectionUtils.getMatches(
              sides.getAttackingUnits(),
              notRaiding.and(
                  Matches.unitCanBeInBattle(
                      true, isLand, 1, hasMaxRounds(isLand, data), false, List.of())));
      final List<Unit> defending =
          CollectionUtils.getMatches(
              sides.getDefendingUnits(),
              Matches.enemyUnit(attacker).and(Matches.unitCanBeInBattle(false, isLand, 1, false)));
      if (attacking.isEmpty() || defending.isEmpty()) {
        continue;
      }
      battles.add(
          new PendingBattleSetup(
              territory,
              attacker,
              sides.getDefender().orElseThrow(),
              attacking,
              defending,
              TerritoryEffectHelper.getEffects(territory),
              isLand && attacking.stream().anyMatch(Unit::getWasAmphibious)));
    }
    return battles;
  }

  // mirrors the stand-offs BattleDelegate cancels when it sets up battles
  private static boolean isStalemate(
      final GameData data, final List<Unit> own, final List<Unit> enemies) {
    final Predicate<Unit> seaTransport =
        Matches.unitIsSeaTransportButNotCombatSeaTransport().and(Matches.unitIsSea());
    return (Properties.getIgnoreTransportInMovement(data.getProperties())
            && own.stream().allMatch(seaTransport)
            && enemies.stream().allMatch(seaTransport))
        || (own.stream().allMatch(Matches.unitHasAttackValueOfAtLeast(1).negate())
            && enemies.stream().allMatch(Matches.unitHasDefendValueOfAtLeast(1).negate()));
  }

  /** True when the map limits battles on that terrain to a number of rounds. */
  public static boolean hasMaxRounds(final boolean isLand, final GameData data) {
    return isLand
        ? Properties.getLandBattleRounds(data.getProperties()) > 0
        : Properties.getSeaBattleRounds(data.getProperties()) > 0;
  }

  // the battle delegate leaves raiders out of the normal battle in the same territory
  private static Predicate<Unit> notRaiding(
      final BattleTracker tracker, final Territory territory) {
    final IBattle raid = tracker.getPendingBombingBattle(territory);
    if (raid != null) {
      final Collection<Unit> raiders = raid.getAttackingUnits();
      return unit -> !raiders.contains(unit);
    }
    return unit -> true;
  }

  // Declaring a raid marks the raiders as in combat, which every player sees, but blitzing units
  // are marked too, so the mark only counts on air units next to a marked bomber: the bomber and
  // its escorts.
  private static Predicate<Unit> notMarkedAsRaiding(final Territory territory) {
    final Predicate<Unit> markedAir = Matches.unitIsAir().and(Unit::getWasInCombat);
    if (!territory.anyUnitsMatch(markedAir.and(Matches.unitIsStrategicBomber()))) {
      return unit -> true;
    }
    return markedAir.negate();
  }

  /** True when both setups would simulate the same fight, whatever order the units are in. */
  public boolean isSameBattleAs(final PendingBattleSetup other) {
    return territory.equals(other.territory)
        && defender.equals(other.defender)
        && amphibious == other.amphibious
        && Set.copyOf(attackingUnits).equals(Set.copyOf(other.attackingUnits))
        && Set.copyOf(defendingUnits).equals(Set.copyOf(other.defendingUnits));
  }
}
