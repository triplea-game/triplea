package games.strategy.engine.player;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.BooleanResponse;
import games.strategy.engine.message.wire.DiceRollData;
import games.strategy.engine.message.wire.EntityRef;
import games.strategy.engine.message.wire.IntArrayResponse;
import games.strategy.engine.message.wire.UnitDependents;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.delegate.data.CasualtyList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import org.triplea.java.ChangeOnNextMajorRelease;
import org.triplea.java.RemoveOnNextMajorRelease;
import org.triplea.java.collections.IntegerMap;
import org.triplea.util.Tuple;

/**
 * Used for both IRemotePlayer (used by the server, etc.) and specific game players such as
 * IRemotePlayer and IGridGamePlayer (used by delegates for communication, etc.).
 */
public interface Player extends IRemote {
  static void registerHandlers(final Messengers messengers, final GameData data) {
    messengers.registerMessageHandler(
        AcceptActionRequest.TYPE,
        (final AcceptActionRequest request, final Player player) ->
            new BooleanResponse(
                player.acceptAction(
                    request.playerSendingProposal.resolvePlayer(data),
                    request.acceptanceQuestion,
                    request.politics)));
    messengers.registerMessageHandler(
        SelectAttackSubsRequest.TYPE,
        (final SelectAttackSubsRequest request, final Player player) ->
            new BooleanResponse(
                player.selectAttackSubs(request.unitTerritory.resolveTerritory(data))));
    messengers.registerMessageHandler(
        SelectAttackTransportsRequest.TYPE,
        (final SelectAttackTransportsRequest request, final Player player) ->
            new BooleanResponse(
                player.selectAttackTransports(request.unitTerritory.resolveTerritory(data))));
    messengers.registerMessageHandler(
        SelectAttackUnitsRequest.TYPE,
        (final SelectAttackUnitsRequest request, final Player player) ->
            new BooleanResponse(
                player.selectAttackUnits(request.unitTerritory.resolveTerritory(data))));
    messengers.registerMessageHandler(
        SelectShoreBombardRequest.TYPE,
        (final SelectShoreBombardRequest request, final Player player) ->
            new BooleanResponse(
                player.selectShoreBombard(request.unitTerritory.resolveTerritory(data))));
    messengers.registerMessageHandler(
        ShouldBomberBombRequest.TYPE,
        (final ShouldBomberBombRequest request, final Player player) ->
            new BooleanResponse(player.shouldBomberBomb(request.territory.resolveTerritory(data))));
    messengers.registerMessageHandler(
        ConfirmMoveInFaceOfAaRequest.TYPE,
        (final ConfirmMoveInFaceOfAaRequest request, final Player player) ->
            new BooleanResponse(
                player.confirmMoveInFaceOfAa(
                    EntityRef.resolveTerritories(request.aaFiringTerritories, data))));
    messengers.registerMessageHandler(
        ConfirmMoveKamikazeRequest.TYPE,
        (final ConfirmMoveKamikazeRequest request, final Player player) ->
            new BooleanResponse(player.confirmMoveKamikaze()));
    messengers.registerMessageHandler(
        WhereShouldRocketsAttackRequest.TYPE,
        (final WhereShouldRocketsAttackRequest request, final Player player) ->
            new TerritoryResponse(
                player.whereShouldRocketsAttack(
                    EntityRef.resolveTerritories(request.candidates, data),
                    request.from == null ? null : request.from.resolveTerritory(data))));
    messengers.registerMessageHandler(
        WhatShouldBomberBombRequest.TYPE,
        (final WhatShouldBomberBombRequest request, final Player player) ->
            new UnitResponse(
                player.whatShouldBomberBomb(
                    request.territory.resolveTerritory(data),
                    EntityRef.resolveUnits(request.potentialTargets, data),
                    EntityRef.resolveUnits(request.bombers, data))));
    messengers.registerMessageHandler(
        GetNumberOfFightersToMoveToNewCarrierRequest.TYPE,
        (final GetNumberOfFightersToMoveToNewCarrierRequest request, final Player player) ->
            new UnitsResponse(
                player.getNumberOfFightersToMoveToNewCarrier(
                    EntityRef.resolveUnits(request.fightersThatCanBeMoved, data),
                    request.from.resolveTerritory(data))));
    messengers.registerMessageHandler(
        SelectTerritoryForAirToLandRequest.TYPE,
        (final SelectTerritoryForAirToLandRequest request, final Player player) ->
            new TerritoryResponse(
                player.selectTerritoryForAirToLand(
                    EntityRef.resolveTerritories(request.candidates, data),
                    request.currentTerritory.resolveTerritory(data),
                    request.unitMessage)));
    messengers.registerMessageHandler(
        SelectBombardingTerritoryRequest.TYPE,
        (final SelectBombardingTerritoryRequest request, final Player player) ->
            new TerritoryResponse(
                player.selectBombardingTerritory(
                    request.unit.resolveUnit(data),
                    request.unitTerritory.resolveTerritory(data),
                    EntityRef.resolveTerritories(request.territories, data),
                    request.noneAvailable)));
    messengers.registerMessageHandler(
        SelectUnitsQueryRequest.TYPE,
        (final SelectUnitsQueryRequest request, final Player player) ->
            new UnitsResponse(
                player.selectUnitsQuery(
                    request.current.resolveTerritory(data),
                    EntityRef.resolveUnits(request.possible, data),
                    request.message)));
    messengers.registerMessageHandler(
        SelectFixedDiceRequest.TYPE,
        (final SelectFixedDiceRequest request, final Player player) ->
            new IntArrayResponse(
                player.selectFixedDice(
                    request.numDice, request.hitAt, request.title, request.diceSides)));
    messengers.registerAction(
        ReportErrorRequest.TYPE,
        (final ReportErrorRequest request, final Player player) ->
            player.reportError(request.error));
    messengers.registerAction(
        ReportMessageRequest.TYPE,
        (final ReportMessageRequest request, final Player player) ->
            player.reportMessage(request.message, request.title));
    messengers.registerAction(
        ConfirmEnemyCasualtiesRequest.TYPE,
        (final ConfirmEnemyCasualtiesRequest request, final Player player) ->
            player.confirmEnemyCasualties(
                request.battleId == null ? null : UUID.fromString(request.battleId),
                request.message,
                request.hitPlayer.resolvePlayer(data)));
    messengers.registerAction(
        ConfirmOwnCasualtiesRequest.TYPE,
        (final ConfirmOwnCasualtiesRequest request, final Player player) ->
            player.confirmOwnCasualties(
                request.battleId == null ? null : UUID.fromString(request.battleId),
                request.message));
    messengers.registerMessageHandler(
        SelectCasualtiesRequest.TYPE,
        (final SelectCasualtiesRequest request, final Player player) -> request.ask(player, data));
    messengers.registerMessageHandler(
        RetreatQueryRequest.TYPE,
        (final RetreatQueryRequest request, final Player player) ->
            new TerritoryResponse(request.ask(player, data).orElse(null)));
    messengers.registerMessageHandler(
        ScrambleUnitsQueryRequest.TYPE,
        (final ScrambleUnitsQueryRequest request, final Player player) ->
            request.ask(player, data));
    messengers.registerMessageHandler(
        SelectKamikazeSuicideAttacksRequest.TYPE,
        (final SelectKamikazeSuicideAttacksRequest request, final Player player) ->
            request.ask(player, data));
    messengers.registerMessageHandler(
        PickTerritoryAndUnitsRequest.TYPE,
        (final PickTerritoryAndUnitsRequest request, final Player player) ->
            request.ask(player, data));
  }

  /**
   * Returns the id of this player. This id is initialized by the initialize method in
   * IRemotePlayer.
   */
  @RemoteActionCode(5)
  GamePlayer getGamePlayer();

  /** Called before the game starts. */
  void initialize(PlayerBridge bridge, GamePlayer gamePlayer);

  /** Returns the nation name. */
  @RemoteActionCode(6)
  String getName();

  @SuppressWarnings("unused")
  @RemoveOnNextMajorRelease
  @RemoteActionCode(8)
  default PlayerTypes.Type getPlayerType() {
    throw new UnsupportedOperationException("This method should not be called over the network");
  }

  String getPlayerLabel();

  boolean isAi();

  /**
   * Start the given step. stepName appears as it does in the game xml file. The game step will
   * finish executing when this method returns.
   */
  @RemoteActionCode(26)
  void start(String stepName);

  /** Called when the game is stopped (like if we are closing the window or leaving the game). */
  @RemoteActionCode(27)
  void stopGame();

  /**
   * Select casualties.
   *
   * @param selectFrom - the units to select casualties from
   * @param dependents - dependents of the units to select from
   * @param count - the number of casualties to select
   * @param message - ui message to display
   * @param dice - the dice rolled for the casualties
   * @param hit - the player hit
   * @param friendlyUnits - all friendly units in the battle (or moving)
   * @param enemyUnits - all enemy units in the battle (or defending aa)
   * @param amphibious - is the battle amphibious?
   * @param amphibiousLandAttackers - can be null
   * @param defaultCasualties - default casualties as selected by the game
   * @param battleId - the battle we are fighting in, may be null if this is an aa casualty
   *     selection during a move
   * @param battlesite - the territory where this happened
   * @param allowMultipleHitsPerUnit - can units be hit more than one time if they have more than
   *     one hitpoints left?
   * @return CasualtyDetails
   */
  @RemoteActionCode(19)
  @RemoveOnNextMajorRelease("amphibiousLandAttackers and amphibious isn't used anymore")
  CasualtyDetails selectCasualties(
      Collection<Unit> selectFrom,
      Map<Unit, Collection<Unit>> dependents,
      int count,
      String message,
      DiceRoll dice,
      GamePlayer hit,
      Collection<Unit> friendlyUnits,
      Collection<Unit> enemyUnits,
      boolean amphibious,
      Collection<Unit> amphibiousLandAttackers,
      CasualtyList defaultCasualties,
      UUID battleId,
      Territory battlesite,
      boolean allowMultipleHitsPerUnit);

  /**
   * Select a fixed dice roll.
   *
   * @param numDice - the number of dice rolls
   * @param hitAt - the roll value that constitutes a hit
   * @param title - the title for the DiceChooser
   * @param diceSides - the number of sides on the die, found by data.getDiceSides()
   * @return the resulting dice array
   */
  @RemoteActionCode(20)
  int[] selectFixedDice(int numDice, int hitAt, String title, int diceSides);

  /**
   * Select the territory to bombard with the bombarding capable unit (eg battleship).
   *
   * @param unit - the bombarding unit
   * @param unitTerritory - where the bombarding unit is
   * @param territories - territories where the unit can bombard
   * @return the Territory to bombard in, null if the unit should not bombard
   */
  @RemoteActionCode(18)
  @ChangeOnNextMajorRelease("Remove noneAvailable as it is always passed as 'true'")
  Territory selectBombardingTerritory(
      Unit unit, Territory unitTerritory, Collection<Territory> territories, boolean noneAvailable);

  /**
   * Ask if the player wants to attack lone subs.
   *
   * @param unitTerritory - where the potential battle is
   */
  @RemoteActionCode(15)
  boolean selectAttackSubs(Territory unitTerritory);

  /**
   * Ask if the player wants to attack lone transports.
   *
   * @param unitTerritory - where the potential battle is
   */
  @RemoteActionCode(16)
  boolean selectAttackTransports(Territory unitTerritory);

  /**
   * Ask if the player wants to attack units.
   *
   * @param unitTerritory - where the potential battle is
   */
  @RemoteActionCode(17)
  boolean selectAttackUnits(Territory unitTerritory);

  /**
   * Ask if the player wants to shore bombard.
   *
   * @param unitTerritory - where the potential battle is
   */
  @RemoteActionCode(22)
  boolean selectShoreBombard(Territory unitTerritory);

  /**
   * Report an error to the user.
   *
   * @param error that an error occurred
   */
  @RemoteActionCode(11)
  void reportError(String error);

  /** report a message to the user. */
  @RemoteActionCode(12)
  void reportMessage(String message, String title);

  /**
   * One or more bombers have just moved into a territory where a strategic bombing raid can be
   * conducted, should the bomber bomb.
   */
  @RemoteActionCode(25)
  boolean shouldBomberBomb(Territory territory);

  /**
   * One or more bombers have just moved into a territory where a strategic bombing raid can be
   * conducted, what should the bomber bomb.
   */
  @RemoteActionCode(28)
  Unit whatShouldBomberBomb(
      Territory territory, Collection<Unit> potentialTargets, Collection<Unit> bombers);

  /**
   * Choose where my rockets should fire.
   *
   * @param candidates - a collection of Territories, the possible territories to attack
   * @param from - where the rockets are launched from, null for WW2V1 rules
   * @return the territory to attack, null if no territory should be attacked
   */
  @RemoteActionCode(29)
  Territory whereShouldRocketsAttack(Collection<Territory> candidates, Territory from);

  /**
   * Get the fighters to move to a newly produced carrier.
   *
   * @param fightersThatCanBeMoved - the fighters that can be moved
   * @param from - the territory containing the factory
   * @return - the fighters to move
   */
  @RemoteActionCode(7)
  Collection<Unit> getNumberOfFightersToMoveToNewCarrier(
      Collection<Unit> fightersThatCanBeMoved, Territory from);

  /**
   * Some carriers were lost while defending. We must select where to land some air units.
   *
   * @param candidates - a list of territories - these are the places where air units can land
   * @return - the territory to land the fighters in, must be non null
   */
  @RemoteActionCode(23)
  Territory selectTerritoryForAirToLand(
      Collection<Territory> candidates, Territory currentTerritory, String unitMessage);

  /**
   * The attempted move will incur aa fire, confirm that you still want to move.
   *
   * @param aaFiringTerritories - the territories where aa will fire
   */
  @RemoteActionCode(2)
  boolean confirmMoveInFaceOfAa(Collection<Territory> aaFiringTerritories);

  /** The attempted move will kill some air units. */
  @RemoteActionCode(3)
  boolean confirmMoveKamikaze();

  /**
   * Ask the player if he wishes to retreat.
   *
   * @param battleId - the battle
   * @param submerge - is submerging possible (means the retreat territory CAN be the current battle
   *     territory)
   * @param battleTerritory - where the battle is taking place
   * @param possibleTerritories - where the player can retreat to
   * @param message - user displayable message
   * @return the territory to retreat to, or null if the player doesnt wish to retreat
   */
  @RemoteActionCode(13)
  Optional<Territory> retreatQuery(
      UUID battleId,
      boolean submerge,
      Territory battleTerritory,
      Collection<Territory> possibleTerritories,
      String message);

  /**
   * Ask the player which units, if any, they want to scramble to defend against the attacker.
   *
   * @param scrambleTo - the territory we are scrambling to defend in, where the units will end up
   *     if scrambled
   * @param possibleScramblers possible units which we could scramble, with where they are from and
   *     how many allowed from that location
   * @return a list of units to scramble mapped to where they are coming from
   */
  @RemoteActionCode(14)
  Map<Territory, Collection<Unit>> scrambleUnitsQuery(
      Territory scrambleTo,
      Map<Territory, Tuple<Collection<Unit>, Collection<Unit>>> possibleScramblers);

  /** Ask the player which if any units they want to select. */
  @RemoteActionCode(24)
  Collection<Unit> selectUnitsQuery(Territory current, Collection<Unit> possible, String message);

  /** Allows the user to pause and confirm enemy casualties. */
  @RemoteActionCode(1)
  void confirmEnemyCasualties(UUID battleId, String message, GamePlayer hitPlayer);

  @RemoteActionCode(4)
  void confirmOwnCasualties(UUID battleId, String message);

  /**
   * Indicates the player accepts the proposed action.
   *
   * @param acceptanceQuestion the question that should be asked to this player
   * @param politics is this from politics delegate?
   * @return whether the player accepts the action proposal
   */
  @RemoteActionCode(0)
  boolean acceptAction(
      GamePlayer playerSendingProposal, String acceptanceQuestion, boolean politics);

  /** Asks the player if they wish to perform any kamikaze suicide attacks. */
  @RemoteActionCode(21)
  @Nullable
  Map<Territory, Map<Unit, IntegerMap<Resource>>> selectKamikazeSuicideAttacks(
      Map<Territory, Collection<Unit>> possibleUnitsToAttack);

  /**
   * Used during the RandomStartDelegate for assigning territories to players, and units to
   * territories.
   */
  @RemoteActionCode(10)
  Tuple<Territory, Set<Unit>> pickTerritoryAndUnits(
      List<Territory> territoryChoices, List<Unit> unitChoices, int unitsPerPick);

  /** Names no territory if the player chose none. */
  class TerritoryResponse implements GameMessage {
    public static final GameMessageType<TerritoryResponse> TYPE =
        GameMessageType.of("player.territoryResponse", SenderRule.REPLY, TerritoryResponse.class);

    @Nullable private final EntityRef territory;

    TerritoryResponse(final @Nullable Territory territory) {
      this.territory = territory == null ? null : EntityRef.of(territory);
    }

    @Nullable
    Territory resolve(final GameData data) {
      return territory == null ? null : territory.resolveTerritory(data);
    }
  }

  /** Names no unit if the player chose none. */
  class UnitResponse implements GameMessage {
    public static final GameMessageType<UnitResponse> TYPE =
        GameMessageType.of("player.unitResponse", SenderRule.REPLY, UnitResponse.class);

    @Nullable private final EntityRef unit;

    UnitResponse(final @Nullable Unit unit) {
      this.unit = unit == null ? null : EntityRef.of(unit);
    }

    @Nullable
    Unit resolve(final GameData data) {
      return unit == null ? null : unit.resolveUnit(data);
    }
  }

  /** A player may answer null for no units. */
  class UnitsResponse implements GameMessage {
    public static final GameMessageType<UnitsResponse> TYPE =
        GameMessageType.of("player.unitsResponse", SenderRule.REPLY, UnitsResponse.class);

    private final List<EntityRef> units;

    UnitsResponse(final @Nullable Collection<Unit> units) {
      this.units = units == null ? List.of() : EntityRef.ofUnits(units);
    }

    List<Unit> resolve(final GameData data) {
      return EntityRef.resolveUnits(units, data);
    }
  }

  @AllArgsConstructor
  class AcceptActionRequest implements GameMessage {
    public static final GameMessageType<AcceptActionRequest> TYPE =
        GameMessageType.of(
            "player.acceptActionRequest", SenderRule.ENGINE, AcceptActionRequest.class);

    private final EntityRef playerSendingProposal;
    private final String acceptanceQuestion;
    private final boolean politics;
  }

  @AllArgsConstructor
  class SelectAttackSubsRequest implements GameMessage {
    public static final GameMessageType<SelectAttackSubsRequest> TYPE =
        GameMessageType.of(
            "player.selectAttackSubsRequest", SenderRule.ENGINE, SelectAttackSubsRequest.class);

    private final EntityRef unitTerritory;
  }

  @AllArgsConstructor
  class SelectAttackTransportsRequest implements GameMessage {
    public static final GameMessageType<SelectAttackTransportsRequest> TYPE =
        GameMessageType.of(
            "player.selectAttackTransportsRequest",
            SenderRule.ENGINE,
            SelectAttackTransportsRequest.class);

    private final EntityRef unitTerritory;
  }

  @AllArgsConstructor
  class SelectAttackUnitsRequest implements GameMessage {
    public static final GameMessageType<SelectAttackUnitsRequest> TYPE =
        GameMessageType.of(
            "player.selectAttackUnitsRequest", SenderRule.ENGINE, SelectAttackUnitsRequest.class);

    private final EntityRef unitTerritory;
  }

  @AllArgsConstructor
  class SelectShoreBombardRequest implements GameMessage {
    public static final GameMessageType<SelectShoreBombardRequest> TYPE =
        GameMessageType.of(
            "player.selectShoreBombardRequest", SenderRule.ENGINE, SelectShoreBombardRequest.class);

    private final EntityRef unitTerritory;
  }

  @AllArgsConstructor
  class ShouldBomberBombRequest implements GameMessage {
    public static final GameMessageType<ShouldBomberBombRequest> TYPE =
        GameMessageType.of(
            "player.shouldBomberBombRequest", SenderRule.ENGINE, ShouldBomberBombRequest.class);

    private final EntityRef territory;
  }

  @AllArgsConstructor
  class ConfirmMoveInFaceOfAaRequest implements GameMessage {
    public static final GameMessageType<ConfirmMoveInFaceOfAaRequest> TYPE =
        GameMessageType.of(
            "player.confirmMoveInFaceOfAaRequest",
            SenderRule.ENGINE,
            ConfirmMoveInFaceOfAaRequest.class);

    private final List<EntityRef> aaFiringTerritories;
  }

  class ConfirmMoveKamikazeRequest implements GameMessage {
    public static final GameMessageType<ConfirmMoveKamikazeRequest> TYPE =
        GameMessageType.of(
            "player.confirmMoveKamikazeRequest",
            SenderRule.ENGINE,
            ConfirmMoveKamikazeRequest.class);
  }

  @AllArgsConstructor
  class WhereShouldRocketsAttackRequest implements GameMessage {
    public static final GameMessageType<WhereShouldRocketsAttackRequest> TYPE =
        GameMessageType.of(
            "player.whereShouldRocketsAttackRequest",
            SenderRule.ENGINE,
            WhereShouldRocketsAttackRequest.class);

    private final List<EntityRef> candidates;
    @Nullable private final EntityRef from;
  }

  @AllArgsConstructor
  class WhatShouldBomberBombRequest implements GameMessage {
    public static final GameMessageType<WhatShouldBomberBombRequest> TYPE =
        GameMessageType.of(
            "player.whatShouldBomberBombRequest",
            SenderRule.ENGINE,
            WhatShouldBomberBombRequest.class);

    private final EntityRef territory;
    private final List<EntityRef> potentialTargets;
    private final List<EntityRef> bombers;
  }

  @AllArgsConstructor
  class GetNumberOfFightersToMoveToNewCarrierRequest implements GameMessage {
    public static final GameMessageType<GetNumberOfFightersToMoveToNewCarrierRequest> TYPE =
        GameMessageType.of(
            "player.getNumberOfFightersToMoveToNewCarrierRequest",
            SenderRule.ENGINE,
            GetNumberOfFightersToMoveToNewCarrierRequest.class);

    private final List<EntityRef> fightersThatCanBeMoved;
    private final EntityRef from;
  }

  @AllArgsConstructor
  class SelectTerritoryForAirToLandRequest implements GameMessage {
    public static final GameMessageType<SelectTerritoryForAirToLandRequest> TYPE =
        GameMessageType.of(
            "player.selectTerritoryForAirToLandRequest",
            SenderRule.ENGINE,
            SelectTerritoryForAirToLandRequest.class);

    private final List<EntityRef> candidates;
    private final EntityRef currentTerritory;
    private final String unitMessage;
  }

  @AllArgsConstructor
  class SelectBombardingTerritoryRequest implements GameMessage {
    public static final GameMessageType<SelectBombardingTerritoryRequest> TYPE =
        GameMessageType.of(
            "player.selectBombardingTerritoryRequest",
            SenderRule.ENGINE,
            SelectBombardingTerritoryRequest.class);

    private final EntityRef unit;
    private final EntityRef unitTerritory;
    private final List<EntityRef> territories;
    private final boolean noneAvailable;
  }

  @AllArgsConstructor
  class SelectUnitsQueryRequest implements GameMessage {
    public static final GameMessageType<SelectUnitsQueryRequest> TYPE =
        GameMessageType.of(
            "player.selectUnitsQueryRequest", SenderRule.ENGINE, SelectUnitsQueryRequest.class);

    private final EntityRef current;
    private final List<EntityRef> possible;
    private final String message;
  }

  @AllArgsConstructor
  class SelectFixedDiceRequest implements GameMessage {
    public static final GameMessageType<SelectFixedDiceRequest> TYPE =
        GameMessageType.of(
            "player.selectFixedDiceRequest", SenderRule.ENGINE, SelectFixedDiceRequest.class);

    private final int numDice;
    private final int hitAt;
    private final String title;
    private final int diceSides;
  }

  @AllArgsConstructor
  class ReportErrorRequest implements GameMessage {
    public static final GameMessageType<ReportErrorRequest> TYPE =
        GameMessageType.of(
            "player.reportErrorRequest", SenderRule.ENGINE, ReportErrorRequest.class);

    private final String error;
  }

  @AllArgsConstructor
  class ReportMessageRequest implements GameMessage {
    public static final GameMessageType<ReportMessageRequest> TYPE =
        GameMessageType.of(
            "player.reportMessageRequest", SenderRule.ENGINE, ReportMessageRequest.class);

    private final String message;
    private final String title;
  }

  @AllArgsConstructor
  class ConfirmEnemyCasualtiesRequest implements GameMessage {
    public static final GameMessageType<ConfirmEnemyCasualtiesRequest> TYPE =
        GameMessageType.of(
            "player.confirmEnemyCasualtiesRequest",
            SenderRule.ENGINE,
            ConfirmEnemyCasualtiesRequest.class);

    @Nullable private final String battleId;
    private final String message;
    private final EntityRef hitPlayer;
  }

  @AllArgsConstructor
  class ConfirmOwnCasualtiesRequest implements GameMessage {
    public static final GameMessageType<ConfirmOwnCasualtiesRequest> TYPE =
        GameMessageType.of(
            "player.confirmOwnCasualtiesRequest",
            SenderRule.ENGINE,
            ConfirmOwnCasualtiesRequest.class);

    @Nullable private final String battleId;
    private final String message;
  }

  class SelectCasualtiesRequest implements GameMessage {
    public static final GameMessageType<SelectCasualtiesRequest> TYPE =
        GameMessageType.of(
            "player.selectCasualtiesRequest", SenderRule.ENGINE, SelectCasualtiesRequest.class);

    private final List<EntityRef> selectFrom;
    private final List<UnitDependents> dependents;
    private final int count;
    private final String message;
    @Nullable private final DiceRollData dice;
    private final EntityRef hit;
    private final List<EntityRef> friendlyUnits;
    private final List<EntityRef> enemyUnits;
    private final List<EntityRef> defaultKilled;
    private final List<EntityRef> defaultDamaged;
    @Nullable private final String battleId;
    private final EntityRef battlesite;
    private final boolean allowMultipleHitsPerUnit;

    public SelectCasualtiesRequest(
        final Collection<Unit> selectFrom,
        final Map<Unit, Collection<Unit>> dependents,
        final int count,
        final String message,
        final @Nullable DiceRoll dice,
        final GamePlayer hit,
        final Collection<Unit> friendlyUnits,
        final Collection<Unit> enemyUnits,
        final CasualtyList defaultCasualties,
        final @Nullable UUID battleId,
        final Territory battlesite,
        final boolean allowMultipleHitsPerUnit) {
      this.selectFrom = EntityRef.ofUnits(selectFrom);
      this.dependents = UnitDependents.of(dependents);
      this.count = count;
      this.message = message;
      this.dice = dice == null ? null : new DiceRollData(dice);
      this.hit = EntityRef.of(hit);
      this.friendlyUnits = EntityRef.ofUnits(friendlyUnits);
      this.enemyUnits = EntityRef.ofUnits(enemyUnits);
      this.defaultKilled = EntityRef.ofUnits(defaultCasualties.getKilled());
      this.defaultDamaged = EntityRef.ofUnits(defaultCasualties.getDamaged());
      this.battleId = battleId == null ? null : battleId.toString();
      this.battlesite = EntityRef.of(battlesite);
      this.allowMultipleHitsPerUnit = allowMultipleHitsPerUnit;
    }

    SelectCasualtiesResponse ask(final Player player, final GameData data) {
      return new SelectCasualtiesResponse(
          player.selectCasualties(
              EntityRef.resolveUnits(selectFrom, data),
              UnitDependents.resolve(dependents, data),
              count,
              message,
              dice == null ? null : dice.toDiceRoll(),
              hit.resolvePlayer(data),
              EntityRef.resolveUnits(friendlyUnits, data),
              EntityRef.resolveUnits(enemyUnits, data),
              false,
              List.of(),
              new CasualtyList(
                  EntityRef.resolveUnits(defaultKilled, data),
                  EntityRef.resolveUnits(defaultDamaged, data)),
              battleId == null ? null : UUID.fromString(battleId),
              battlesite.resolveTerritory(data),
              allowMultipleHitsPerUnit));
    }
  }

  class SelectCasualtiesResponse implements GameMessage {
    public static final GameMessageType<SelectCasualtiesResponse> TYPE =
        GameMessageType.of(
            "player.selectCasualtiesResponse", SenderRule.REPLY, SelectCasualtiesResponse.class);

    @Nullable private final List<EntityRef> killed;
    @Nullable private final List<EntityRef> damaged;
    private final boolean autoCalculated;

    SelectCasualtiesResponse(final @Nullable CasualtyDetails casualties) {
      this.killed = casualties == null ? null : EntityRef.ofUnits(casualties.getKilled());
      this.damaged = casualties == null ? null : EntityRef.ofUnits(casualties.getDamaged());
      this.autoCalculated = casualties != null && casualties.getAutoCalculated();
    }

    @Nullable
    CasualtyDetails resolve(final GameData data) {
      return killed == null
          ? null
          : new CasualtyDetails(
              EntityRef.resolveUnits(killed, data),
              EntityRef.resolveUnits(damaged, data),
              autoCalculated);
    }
  }

  class RetreatQueryRequest implements GameMessage {
    public static final GameMessageType<RetreatQueryRequest> TYPE =
        GameMessageType.of(
            "player.retreatQueryRequest", SenderRule.ENGINE, RetreatQueryRequest.class);

    @Nullable private final String battleId;
    private final boolean submerge;
    private final EntityRef battleTerritory;
    private final List<EntityRef> possibleTerritories;
    private final String message;

    public RetreatQueryRequest(
        final @Nullable UUID battleId,
        final boolean submerge,
        final Territory battleTerritory,
        final Collection<Territory> possibleTerritories,
        final String message) {
      this.battleId = battleId == null ? null : battleId.toString();
      this.submerge = submerge;
      this.battleTerritory = EntityRef.of(battleTerritory);
      this.possibleTerritories = EntityRef.ofTerritories(possibleTerritories);
      this.message = message;
    }

    Optional<Territory> ask(final Player player, final GameData data) {
      return player.retreatQuery(
          battleId == null ? null : UUID.fromString(battleId),
          submerge,
          battleTerritory.resolveTerritory(data),
          EntityRef.resolveTerritories(possibleTerritories, data),
          message);
    }
  }

  class ScrambleUnitsQueryRequest implements GameMessage {
    public static final GameMessageType<ScrambleUnitsQueryRequest> TYPE =
        GameMessageType.of(
            "player.scrambleUnitsQueryRequest", SenderRule.ENGINE, ScrambleUnitsQueryRequest.class);

    private final EntityRef scrambleTo;
    private final List<ScrambleSource> sources;

    public ScrambleUnitsQueryRequest(
        final Territory scrambleTo,
        final Map<Territory, Tuple<Collection<Unit>, Collection<Unit>>> possibleScramblers) {
      this.scrambleTo = EntityRef.of(scrambleTo);
      this.sources =
          possibleScramblers.entrySet().stream()
              .map(
                  source ->
                      new ScrambleSource(
                          EntityRef.of(source.getKey()),
                          EntityRef.ofUnits(source.getValue().getFirst()),
                          EntityRef.ofUnits(source.getValue().getSecond())))
              .toList();
    }

    ScrambleUnitsQueryResponse ask(final Player player, final GameData data) {
      final Map<Territory, Tuple<Collection<Unit>, Collection<Unit>>> possibleScramblers =
          new HashMap<>();
      for (final ScrambleSource source : sources) {
        possibleScramblers.put(
            source.territory.resolveTerritory(data),
            Tuple.of(
                EntityRef.resolveUnits(source.airbases, data),
                EntityRef.resolveUnits(source.scramblers, data)));
      }
      return new ScrambleUnitsQueryResponse(
          player.scrambleUnitsQuery(scrambleTo.resolveTerritory(data), possibleScramblers));
    }

    /** The units that can scramble from a territory, and the airbases there that allow it. */
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    private static final class ScrambleSource {
      private final EntityRef territory;
      private final List<EntityRef> airbases;
      private final List<EntityRef> scramblers;
    }
  }

  /** The units chosen, or to choose from, in one territory. */
  @AllArgsConstructor(access = AccessLevel.PRIVATE)
  final class UnitsInTerritory {
    private final EntityRef territory;
    private final List<EntityRef> units;

    static List<UnitsInTerritory> of(final Map<Territory, Collection<Unit>> unitsByTerritory) {
      return unitsByTerritory.entrySet().stream()
          .map(
              entry ->
                  new UnitsInTerritory(
                      EntityRef.of(entry.getKey()), EntityRef.ofUnits(entry.getValue())))
          .toList();
    }

    static Map<Territory, Collection<Unit>> resolve(
        final List<UnitsInTerritory> unitsByTerritory, final GameData data) {
      final Map<Territory, Collection<Unit>> result = new HashMap<>();
      unitsByTerritory.forEach(
          entry ->
              result.put(
                  entry.territory.resolveTerritory(data),
                  EntityRef.resolveUnits(entry.units, data)));
      return result;
    }
  }

  class ScrambleUnitsQueryResponse implements GameMessage {
    public static final GameMessageType<ScrambleUnitsQueryResponse> TYPE =
        GameMessageType.of(
            "player.scrambleUnitsQueryResponse",
            SenderRule.REPLY,
            ScrambleUnitsQueryResponse.class);

    @Nullable private final List<UnitsInTerritory> scrambled;

    ScrambleUnitsQueryResponse(final @Nullable Map<Territory, Collection<Unit>> scrambled) {
      this.scrambled = scrambled == null ? null : UnitsInTerritory.of(scrambled);
    }

    @Nullable
    Map<Territory, Collection<Unit>> resolve(final GameData data) {
      return scrambled == null ? null : UnitsInTerritory.resolve(scrambled, data);
    }
  }

  class SelectKamikazeSuicideAttacksRequest implements GameMessage {
    public static final GameMessageType<SelectKamikazeSuicideAttacksRequest> TYPE =
        GameMessageType.of(
            "player.selectKamikazeSuicideAttacksRequest",
            SenderRule.ENGINE,
            SelectKamikazeSuicideAttacksRequest.class);

    private final List<UnitsInTerritory> possibleUnitsToAttack;

    public SelectKamikazeSuicideAttacksRequest(
        final Map<Territory, Collection<Unit>> possibleUnitsToAttack) {
      this.possibleUnitsToAttack = UnitsInTerritory.of(possibleUnitsToAttack);
    }

    SelectKamikazeSuicideAttacksResponse ask(final Player player, final GameData data) {
      return new SelectKamikazeSuicideAttacksResponse(
          player.selectKamikazeSuicideAttacks(
              UnitsInTerritory.resolve(possibleUnitsToAttack, data)));
    }
  }

  class SelectKamikazeSuicideAttacksResponse implements GameMessage {
    public static final GameMessageType<SelectKamikazeSuicideAttacksResponse> TYPE =
        GameMessageType.of(
            "player.selectKamikazeSuicideAttacksResponse",
            SenderRule.REPLY,
            SelectKamikazeSuicideAttacksResponse.class);

    @Nullable private final List<KamikazeAttack> attacks;

    SelectKamikazeSuicideAttacksResponse(
        final @Nullable Map<Territory, Map<Unit, IntegerMap<Resource>>> attacks) {
      this.attacks = attacks == null ? null : new ArrayList<>();
      if (attacks != null) {
        attacks.forEach(
            (territory, attacksByUnit) ->
                attacksByUnit.forEach(
                    (unit, tokens) ->
                        tokens
                            .entrySet()
                            .forEach(
                                token ->
                                    this.attacks.add(
                                        new KamikazeAttack(
                                            EntityRef.of(territory),
                                            EntityRef.of(unit),
                                            EntityRef.of(token.getKey()),
                                            token.getValue())))));
      }
    }

    @Nullable
    Map<Territory, Map<Unit, IntegerMap<Resource>>> resolve(final GameData data) {
      if (attacks == null) {
        return null;
      }
      final Map<Territory, Map<Unit, IntegerMap<Resource>>> result = new HashMap<>();
      for (final KamikazeAttack attack : attacks) {
        result
            .computeIfAbsent(attack.territory.resolveTerritory(data), t -> new HashMap<>())
            .computeIfAbsent(attack.unit.resolveUnit(data), u -> new IntegerMap<>())
            .add(attack.resource.resolveResource(data), attack.amount);
      }
      return result;
    }

    /** The attacks on a unit that are paid with one resource. */
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    private static final class KamikazeAttack {
      private final EntityRef territory;
      private final EntityRef unit;
      private final EntityRef resource;
      private final int amount;
    }
  }

  class PickTerritoryAndUnitsRequest implements GameMessage {
    public static final GameMessageType<PickTerritoryAndUnitsRequest> TYPE =
        GameMessageType.of(
            "player.pickTerritoryAndUnitsRequest",
            SenderRule.ENGINE,
            PickTerritoryAndUnitsRequest.class);

    private final List<EntityRef> territoryChoices;
    private final List<EntityRef> unitChoices;
    private final int unitsPerPick;

    public PickTerritoryAndUnitsRequest(
        final List<Territory> territoryChoices,
        final List<Unit> unitChoices,
        final int unitsPerPick) {
      this.territoryChoices = EntityRef.ofTerritories(territoryChoices);
      this.unitChoices = EntityRef.ofUnits(unitChoices);
      this.unitsPerPick = unitsPerPick;
    }

    PickTerritoryAndUnitsResponse ask(final Player player, final GameData data) {
      return new PickTerritoryAndUnitsResponse(
          player.pickTerritoryAndUnits(
              EntityRef.resolveTerritories(territoryChoices, data),
              EntityRef.resolveUnits(unitChoices, data),
              unitsPerPick));
    }
  }

  class PickTerritoryAndUnitsResponse implements GameMessage {
    public static final GameMessageType<PickTerritoryAndUnitsResponse> TYPE =
        GameMessageType.of(
            "player.pickTerritoryAndUnitsResponse",
            SenderRule.REPLY,
            PickTerritoryAndUnitsResponse.class);

    @Nullable private final EntityRef territory;
    private final List<EntityRef> units;

    PickTerritoryAndUnitsResponse(final Tuple<Territory, Set<Unit>> pick) {
      this.territory = pick.getFirst() == null ? null : EntityRef.of(pick.getFirst());
      this.units = EntityRef.ofUnits(pick.getSecond());
    }

    Tuple<Territory, Set<Unit>> resolve(final GameData data) {
      return Tuple.of(
          territory == null ? null : territory.resolveTerritory(data),
          new HashSet<>(EntityRef.resolveUnits(units, data)));
    }
  }
}
