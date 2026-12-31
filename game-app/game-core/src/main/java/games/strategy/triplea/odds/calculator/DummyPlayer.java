package games.strategy.triplea.odds.calculator;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.AbstractAi;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.battle.MustFightBattle;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.delegate.data.CasualtyList;
import games.strategy.triplea.delegate.remote.IAbstractPlaceDelegate;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.delegate.remote.IPurchaseDelegate;
import games.strategy.triplea.delegate.remote.ITechDelegate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.triplea.java.collections.CollectionUtils;

class DummyPlayer extends AbstractAi {
  private final boolean keepAtLeastOneLand;
  // negative = do not retreat
  private final int retreatAfterRound;
  // negative = do not retreat
  private final int retreatAfterXUnitsLeft;
  private final boolean retreatWhenOnlyAirLeft;
  private final DummyDelegateBridge bridge;
  private final boolean isAttacker;
  private final List<Unit> orderOfLosses;

  DummyPlayer(
      final DummyDelegateBridge dummyDelegateBridge,
      final boolean attacker,
      final String name,
      final List<Unit> orderOfLosses,
      final boolean keepAtLeastOneLand,
      final int retreatAfterRound,
      final int retreatAfterXUnitsLeft,
      final boolean retreatWhenOnlyAirLeft) {
    super(name, "DummyPlayer");
    this.keepAtLeastOneLand = keepAtLeastOneLand;
    this.retreatAfterRound = retreatAfterRound;
    this.retreatAfterXUnitsLeft = retreatAfterXUnitsLeft;
    this.retreatWhenOnlyAirLeft = retreatWhenOnlyAirLeft;
    bridge = dummyDelegateBridge;
    isAttacker = attacker;
    this.orderOfLosses = orderOfLosses;
  }

  private MustFightBattle getBattle() {
    return bridge.getBattle();
  }

  @VisibleForTesting
  List<Unit> getOurUnits() {
    final MustFightBattle battle = getBattle();
    if (battle == null) {
      return null;
    }
    return new ArrayList<>(isAttacker ? battle.getAttackingUnits() : battle.getDefendingUnits());
  }

  @VisibleForTesting
  List<Unit> getEnemyUnits() {
    final MustFightBattle battle = getBattle();
    if (battle == null) {
      return null;
    }
    return new ArrayList<>(isAttacker ? battle.getDefendingUnits() : battle.getAttackingUnits());
  }

  @Override
  protected void move(
      final boolean nonCombat,
      final IMoveDelegate moveDel,
      final GameData data,
      final GamePlayer player) {}

  @Override
  protected void place(
      final boolean placeForBid,
      final IAbstractPlaceDelegate placeDelegate,
      final GameState data,
      final GamePlayer player) {}

  @Override
  protected void purchase(
      final boolean purchaseForBid,
      final int pusToSpend,
      final IPurchaseDelegate purchaseDelegate,
      final GameData data,
      final GamePlayer player) {}

  @Override
  protected void tech(
      final ITechDelegate techDelegate, final GameData data, final GamePlayer player) {}

  @Override
  public boolean confirmMoveInFaceOfAa(final Collection<Territory> aaFiringTerritories) {
    throw new UnsupportedOperationException();
  }

  @Override
  public Collection<Unit> getNumberOfFightersToMoveToNewCarrier(
      final Collection<Unit> fightersThatCanBeMoved, final Territory from) {
    throw new UnsupportedOperationException();
  }

  /**
   * The battle calc doesn't actually care if you have available territories to retreat to or not.
   * It will always let you retreat to the 'current' territory (the battle territory), even if that
   * is illegal. This is because the battle calc does not know where the attackers are actually
   * coming from.
   */
  @Override
  public Optional<Territory> retreatQuery(
      final UUID battleId,
      final boolean submerge,
      final Territory battleSite,
      final Collection<Territory> possibleTerritories,
      final String message) {
    // null = do not retreat
    if (possibleTerritories.isEmpty()) {
      return Optional.empty();
    }
    if (submerge) {
      // submerge if all air vs subs
      final Predicate<Unit> planeNotDestroyer =
          Matches.unitIsAir().and(Matches.unitIsDestroyer().negate());
      final List<Unit> ourUnits = getOurUnits();
      final List<Unit> enemyUnits = getEnemyUnits();
      if (ourUnits == null || enemyUnits == null) {
        return Optional.empty();
      }
      if (!enemyUnits.isEmpty()
          && enemyUnits.stream().allMatch(planeNotDestroyer)
          && !ourUnits.isEmpty()
          && ourUnits.stream().allMatch(Matches.unitCanNotBeTargetedByAll())) {
        return Optional.of(CollectionUtils.getAny(possibleTerritories));
      }
      return Optional.empty();
    }

    final MustFightBattle battle = getBattle();
    if (battle == null) {
      return Optional.empty();
    }
    final Collection<Unit> unitsLeft =
        isAttacker ? battle.getAttackingUnits() : battle.getDefendingUnits();
    return FightRules.isRetreatDue(
            battle.getBattleRound(),
            unitsLeft,
            retreatAfterRound,
            retreatAfterXUnitsLeft,
            retreatWhenOnlyAirLeft)
        ? Optional.of(CollectionUtils.getAny(possibleTerritories))
        : Optional.empty();
  }

  // Added new collection autoKilled to handle killing units prior to casualty selection
  @Override
  public CasualtyDetails selectCasualties(
      final Collection<Unit> selectFrom,
      final Map<Unit, Collection<Unit>> dependents,
      final int count,
      final String message,
      final DiceRoll dice,
      final GamePlayer hit,
      final Collection<Unit> friendlyUnits,
      final Collection<Unit> enemyUnits,
      final boolean amphibious,
      final Collection<Unit> amphibiousLandAttackers,
      final CasualtyList defaultCasualties,
      final UUID battleId,
      final Territory battleSite,
      final boolean allowMultipleHitsPerUnit) {
    return new CasualtyDetails(
        FightRules.chooseKilled(
            selectFrom, defaultCasualties.getKilled(), keepAtLeastOneLand, orderOfLosses),
        new ArrayList<>(defaultCasualties.getDamaged()),
        false);
  }

  @Override
  public Territory selectTerritoryForAirToLand(
      final Collection<Territory> candidates,
      final Territory currentTerritory,
      final String unitMessage) {
    throw new UnsupportedOperationException();
  }

  @Override
  public boolean shouldBomberBomb(final Territory territory) {
    throw new UnsupportedOperationException();
  }

  @Override
  public Unit whatShouldBomberBomb(
      final Territory territory,
      final Collection<Unit> potentialTargets,
      final Collection<Unit> bombers) {
    throw new UnsupportedOperationException();
  }
}
