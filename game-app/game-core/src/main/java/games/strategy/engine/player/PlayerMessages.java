package games.strategy.engine.player;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.framework.ServerGame;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.MessengerException;
import games.strategy.engine.message.RemoteFailureException;
import games.strategy.engine.message.wire.BooleanResponse;
import games.strategy.engine.message.wire.EntityRef;
import games.strategy.engine.message.wire.IntArrayResponse;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.net.INode;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.delegate.data.CasualtyList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import javax.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.triplea.java.collections.IntegerMap;
import org.triplea.util.Tuple;

/** Sends what a delegate asks or tells a player as messages, and waits for the player. */
@AllArgsConstructor
@Slf4j
public class PlayerMessages implements Player {
  private final Messengers messengers;

  /** Where the player is, which can be this node. */
  private final INode node;

  @Getter private final GamePlayer gamePlayer;

  private <R extends GameMessage> R ask(
      final GameMessage request, final GameMessageType<R> replyType) {
    try {
      return messengers.invokeRemoteMessage(
          node, ServerGame.getRemoteName(gamePlayer), request, replyType);
    } catch (final RuntimeException e) {
      if (e.getCause() instanceof MessengerException cause && isOtherConnectedNode()) {
        // The connection is fine, so this is about the player's program
        throw new RuntimeException(e.getMessage(), new RemoteFailureException(cause.getMessage()));
      }
      throw e;
    }
  }

  private boolean isOtherConnectedNode() {
    return !node.equals(messengers.getLocalNode())
        && messengers.getServerMessenger().getNodes().contains(node);
  }

  /** Finds what the answer names in the game of this node. */
  private <R extends GameMessage, T> T ask(
      final GameMessage request,
      final GameMessageType<R> replyType,
      final BiFunction<R, GameData, T> resolver) {
    final R answer = ask(request, replyType);
    try {
      return resolver.apply(answer, getData());
    } catch (final RuntimeException e) {
      // This game doesn't have what the player's program named
      throw new RemoteFailureException(e);
    }
  }

  private boolean askYesOrNo(final GameMessage request) {
    return ask(request, BooleanResponse.TYPE).isValue();
  }

  /** The game doesn't depend on whether the player's program can show something. */
  private void tell(final GameMessage message) {
    try {
      ask(message, VoidAck.TYPE);
    } catch (final RuntimeException e) {
      if (!(e.getCause() instanceof RemoteFailureException)) {
        throw e;
      }
      // Not a warning, which would show a dialog to the host
      log.info("The program of {} failed to show a message", gamePlayer.getName(), e);
    }
  }

  private GameData getData() {
    return gamePlayer.getData();
  }

  @Override
  public void initialize(final PlayerBridge bridge, final GamePlayer gamePlayer) {
    throw onlyOnItsNode();
  }

  @Override
  public String getName() {
    throw onlyOnItsNode();
  }

  @Override
  public String getPlayerLabel() {
    throw onlyOnItsNode();
  }

  @Override
  public boolean isAi() {
    throw onlyOnItsNode();
  }

  @Override
  public void start(final String stepName) {
    throw onlyOnItsNode();
  }

  @Override
  public void stopGame() {
    throw onlyOnItsNode();
  }

  private static UnsupportedOperationException onlyOnItsNode() {
    return new UnsupportedOperationException("Only the node of a player calls this");
  }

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
      final Territory battlesite,
      final boolean allowMultipleHitsPerUnit) {
    return ask(
        new SelectCasualtiesRequest(
            selectFrom,
            dependents,
            count,
            message,
            dice,
            hit,
            friendlyUnits,
            enemyUnits,
            defaultCasualties,
            battleId,
            battlesite,
            allowMultipleHitsPerUnit),
        SelectCasualtiesResponse.TYPE,
        SelectCasualtiesResponse::resolve);
  }

  @Override
  public int[] selectFixedDice(
      final int numDice, final int hitAt, final String title, final int diceSides) {
    return ask(new SelectFixedDiceRequest(numDice, hitAt, title, diceSides), IntArrayResponse.TYPE)
        .getValues();
  }

  @Override
  public Territory selectBombardingTerritory(
      final Unit unit,
      final Territory unitTerritory,
      final Collection<Territory> territories,
      final boolean noneAvailable) {
    return ask(
        new SelectBombardingTerritoryRequest(
            EntityRef.of(unit),
            EntityRef.of(unitTerritory),
            EntityRef.ofTerritories(territories),
            noneAvailable),
        TerritoryResponse.TYPE,
        TerritoryResponse::resolve);
  }

  @Override
  public boolean selectAttackSubs(final Territory unitTerritory) {
    return askYesOrNo(new SelectAttackSubsRequest(EntityRef.of(unitTerritory)));
  }

  @Override
  public boolean selectAttackTransports(final Territory unitTerritory) {
    return askYesOrNo(new SelectAttackTransportsRequest(EntityRef.of(unitTerritory)));
  }

  @Override
  public boolean selectAttackUnits(final Territory unitTerritory) {
    return askYesOrNo(new SelectAttackUnitsRequest(EntityRef.of(unitTerritory)));
  }

  @Override
  public boolean selectShoreBombard(final Territory unitTerritory) {
    return askYesOrNo(new SelectShoreBombardRequest(EntityRef.of(unitTerritory)));
  }

  @Override
  public boolean shouldBomberBomb(final Territory territory) {
    return askYesOrNo(new ShouldBomberBombRequest(EntityRef.of(territory)));
  }

  @Override
  public void reportError(final String error) {
    tell(new ReportErrorRequest(error));
  }

  @Override
  public void reportMessage(final String message, final String title) {
    tell(new ReportMessageRequest(message, title));
  }

  @Override
  public Unit whatShouldBomberBomb(
      final Territory territory,
      final Collection<Unit> potentialTargets,
      final Collection<Unit> bombers) {
    return ask(
        new WhatShouldBomberBombRequest(
            EntityRef.of(territory),
            EntityRef.ofUnits(potentialTargets),
            EntityRef.ofUnits(bombers)),
        UnitResponse.TYPE,
        UnitResponse::resolve);
  }

  @Override
  public Territory whereShouldRocketsAttack(
      final Collection<Territory> candidates, final @Nullable Territory from) {
    return ask(
        new WhereShouldRocketsAttackRequest(
            EntityRef.ofTerritories(candidates), from == null ? null : EntityRef.of(from)),
        TerritoryResponse.TYPE,
        TerritoryResponse::resolve);
  }

  @Override
  public Collection<Unit> getNumberOfFightersToMoveToNewCarrier(
      final Collection<Unit> fightersThatCanBeMoved, final Territory from) {
    return ask(
        new GetNumberOfFightersToMoveToNewCarrierRequest(
            EntityRef.ofUnits(fightersThatCanBeMoved), EntityRef.of(from)),
        UnitsResponse.TYPE,
        UnitsResponse::resolve);
  }

  @Override
  public Territory selectTerritoryForAirToLand(
      final Collection<Territory> candidates,
      final Territory currentTerritory,
      final String unitMessage) {
    return ask(
        new SelectTerritoryForAirToLandRequest(
            EntityRef.ofTerritories(candidates), EntityRef.of(currentTerritory), unitMessage),
        TerritoryResponse.TYPE,
        TerritoryResponse::resolve);
  }

  @Override
  public boolean confirmMoveInFaceOfAa(final Collection<Territory> aaFiringTerritories) {
    return askYesOrNo(
        new ConfirmMoveInFaceOfAaRequest(EntityRef.ofTerritories(aaFiringTerritories)));
  }

  @Override
  public boolean confirmMoveKamikaze() {
    return askYesOrNo(new ConfirmMoveKamikazeRequest());
  }

  @Override
  public Optional<Territory> retreatQuery(
      final UUID battleId,
      final boolean submerge,
      final Territory battleTerritory,
      final Collection<Territory> possibleTerritories,
      final String message) {
    return Optional.ofNullable(
        ask(
            new RetreatQueryRequest(
                battleId, submerge, battleTerritory, possibleTerritories, message),
            TerritoryResponse.TYPE,
            TerritoryResponse::resolve));
  }

  @Override
  public Map<Territory, Collection<Unit>> scrambleUnitsQuery(
      final Territory scrambleTo,
      final Map<Territory, Tuple<Collection<Unit>, Collection<Unit>>> possibleScramblers) {
    return ask(
        new ScrambleUnitsQueryRequest(scrambleTo, possibleScramblers),
        ScrambleUnitsQueryResponse.TYPE,
        ScrambleUnitsQueryResponse::resolve);
  }

  @Override
  public Collection<Unit> selectUnitsQuery(
      final Territory current, final Collection<Unit> possible, final String message) {
    return ask(
        new SelectUnitsQueryRequest(EntityRef.of(current), EntityRef.ofUnits(possible), message),
        UnitsResponse.TYPE,
        UnitsResponse::resolve);
  }

  @Override
  public void confirmEnemyCasualties(
      final @Nullable UUID battleId, final String message, final GamePlayer hitPlayer) {
    tell(
        new ConfirmEnemyCasualtiesRequest(
            battleId == null ? null : battleId.toString(), message, EntityRef.of(hitPlayer)));
  }

  @Override
  public void confirmOwnCasualties(final @Nullable UUID battleId, final String message) {
    tell(new ConfirmOwnCasualtiesRequest(battleId == null ? null : battleId.toString(), message));
  }

  @Override
  public boolean acceptAction(
      final GamePlayer playerSendingProposal,
      final String acceptanceQuestion,
      final boolean politics) {
    return askYesOrNo(
        new AcceptActionRequest(EntityRef.of(playerSendingProposal), acceptanceQuestion, politics));
  }

  @Override
  public Map<Territory, Map<Unit, IntegerMap<Resource>>> selectKamikazeSuicideAttacks(
      final Map<Territory, Collection<Unit>> possibleUnitsToAttack) {
    return ask(
        new SelectKamikazeSuicideAttacksRequest(possibleUnitsToAttack),
        SelectKamikazeSuicideAttacksResponse.TYPE,
        SelectKamikazeSuicideAttacksResponse::resolve);
  }

  @Override
  public Tuple<Territory, Set<Unit>> pickTerritoryAndUnits(
      final List<Territory> territoryChoices,
      final List<Unit> unitChoices,
      final int unitsPerPick) {
    return ask(
        new PickTerritoryAndUnitsRequest(territoryChoices, unitChoices, unitsPerPick),
        PickTerritoryAndUnitsResponse.TYPE,
        PickTerritoryAndUnitsResponse::resolve);
  }
}
