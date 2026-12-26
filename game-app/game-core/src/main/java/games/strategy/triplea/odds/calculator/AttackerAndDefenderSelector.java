package games.strategy.triplea.odds.calculator;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.RelationshipTracker;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.util.ProUtils;
import games.strategy.triplea.delegate.Matches;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.triplea.java.collections.IntegerMap;

/**
 * Utility class with methods to pick players for the battle calculator.
 *
 * <p>Throughout the class the term "neutral player" is used, this denotes a player who is neither
 * at war nor allied with another player.
 */
@Builder(access = AccessLevel.PACKAGE)
@RequiredArgsConstructor
public class AttackerAndDefenderSelector {

  /** Value object class for an attacker and defender tuple. */
  @Builder
  @Value
  public static class AttackerAndDefender {
    /** NONE = No attacker, no defender and no units. */
    public static final AttackerAndDefender NONE = AttackerAndDefender.builder().build();

    @Nullable GamePlayer attacker;
    @Nullable GamePlayer defender;
    @Builder.Default List<Unit> attackingUnits = List.of();
    @Builder.Default List<Unit> defendingUnits = List.of();

    public Optional<GamePlayer> getAttacker() {
      return Optional.ofNullable(attacker);
    }

    public Optional<GamePlayer> getDefender() {
      return Optional.ofNullable(defender);
    }
  }

  @Nonnull private final Collection<GamePlayer> players;
  @Nullable private final GamePlayer currentPlayer;
  @Nonnull private final RelationshipTracker relationshipTracker;
  @Nullable private final Territory territory;

  /** Set initial attacker as current player and defender according to priority. */
  public AttackerAndDefender getAttackerAndDefender() {

    final GamePlayer attacker = getBestAttacker();
    if (attacker == null) {
      return AttackerAndDefender.NONE;
    }

    // determine potential defenders (sub set of all players)
    final GamePlayer defender = getBestDefender(attacker);
    if (defender == null) {
      return AttackerAndDefender.NONE;
    }
    if (territory == null) {
      return AttackerAndDefender.builder().attacker(attacker).defender(defender).build();
    }

    List<List<Unit>> unitAttackerDefenderPartitions =
        territory.partitionUnitsBy(
            List.of(
                Matches.unitIsOwnedBy(attacker),
                Matches.enemyUnit(attacker).or(Matches.alliedUnit(defender))));
    final List<Unit> attackingUnits = unitAttackerDefenderPartitions.getFirst();
    final List<Unit> defendingUnits = unitAttackerDefenderPartitions.getLast();

    return AttackerAndDefender.builder()
        .attacker(attacker)
        .defender(defender)
        .attackingUnits(attackingUnits)
        .defendingUnits(defendingUnits)
        .build();
  }

  /**
   * Returns the "best" attacker, i.e. the current player or next enemy when there are only allied
   * units.
   *
   * @return best attacker
   */
  @Nullable
  private GamePlayer getBestAttacker() {
    if (currentPlayer == null) {
      return null;
    }
    if (territory != null) {
      final Collection<Unit> units = territory.getUnits();
      if (!units.isEmpty()
          && units.stream().map(Unit::getOwner).allMatch(Matches.isAllied(currentPlayer))) {
        return ProUtils.getEnemyPlayersInTurnOrder(currentPlayer).stream().findFirst().orElse(null);
      }
    }
    return currentPlayer;
  }

  /**
   * Returns the "best" defender, i.e. an enemy of the current player. If possible, prefers enemies
   * in the given territory with the most units.
   *
   * @return best defender
   */
  @Nullable
  private GamePlayer getBestDefender(final GamePlayer attacker) {
    assert currentPlayer
        != null; // should not occur checked in calling method getAttackerAndDefender

    var playerList = attacker.getData().getPlayerList();
    var players = new ArrayList<>(playerList.getPlayers());
    players.add(playerList.getNullPlayer());

    final List<GamePlayer> potentialDefenders =
        players.stream().filter(Matches.isAllied(attacker).negate()).collect(Collectors.toList());
    if (potentialDefenders.isEmpty()) {
      return null;
    }
    // determine next player after current player who could be a defender
    final GamePlayer nextPlayerAsDefender =
        ProUtils.getOtherPlayersInTurnOrder(attacker).stream()
            .filter(potentialDefenders::contains)
            .findFirst()
            .orElseGet(() -> potentialDefenders.get(0));

    if (territory == null) {
      // Without territory, we cannot prioritize defender by number of units
      return nextPlayerAsDefender;
    }

    return getBestDefenderFromTerritory(potentialDefenders, nextPlayerAsDefender);
  }

  private GamePlayer getBestDefenderFromTerritory(
      final List<GamePlayer> potentialDefenders, final GamePlayer nextPlayerAsDefender) {
    // Select the defender to be an enemy of the current player, if possible, prefer enemies
    // in the given territory.
    assert territory != null; // should not occur as checked in calling method getBestDefender

    // A harbour or factory alone does not make its owner the defender of another player's army.
    final IntegerMap<GamePlayer> combatUnitCounts = new IntegerMap<>();
    territory.getUnits().stream()
        .filter(Matches.unitIsNotInfrastructure())
        .forEach(unit -> combatUnitCounts.add(unit.getOwner(), 1));

    final GamePlayer territoryOwner = territory.getOwner();
    // In case the owner is a potential defender and has units in the land it's the defender
    if (potentialDefenders.contains(territoryOwner)
        && combatUnitCounts.getInt(territoryOwner) > 0) {
      return territoryOwner;
    }

    // When deciding for an enemy, usually a player having more units is
    // more important and more likely to be meant, e.g. a territory with 10 units of player A
    // and 1 unit of player B. Thus, we use lists and ordered streams.
    final List<GamePlayer> sortedPlayersForDefender = new ArrayList<>(combatUnitCounts.keySet());
    sortedPlayersForDefender.sort(Comparator.comparingInt(combatUnitCounts::getInt).reversed());

    // Add the territory owner after the players with combat units. This way, when attacking an
    // empty territory, the owner gets preferred even though they have no units in their land.
    if (!territory.isWater()) {
      sortedPlayersForDefender.add(territoryOwner);
    }
    sortedPlayersForDefender.addAll(territory.getUnitCollection().getPlayersSortedByUnitCount());
    sortedPlayersForDefender.removeIf(p -> !potentialDefenders.contains(p));
    sortedPlayersForDefender.add(nextPlayerAsDefender);

    // Attacker fights alone for this selector; the defender can also use all the allied units.
    return sortedPlayersForDefender.get(0);
  }
}
