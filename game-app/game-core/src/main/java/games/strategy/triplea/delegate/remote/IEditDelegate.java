package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.RelationshipType;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IPersistentDelegate;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.EntityRef;
import games.strategy.engine.message.wire.ErrorResponse;
import games.strategy.engine.message.wire.WireNames;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.TechAdvance;
import games.strategy.triplea.util.UnitOwner;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.triplea.java.StringUtils;
import org.triplea.java.collections.IntegerMap;
import org.triplea.util.Triple;

/** Remote interface for EditDelegate. */
public interface IEditDelegate extends IRemote, IPersistentDelegate {
  static void registerHandlers(final Messengers messengers, final GameData gameData) {
    messengers.registerAction(
        SetEditModeRequest.TYPE,
        (final SetEditModeRequest request, final IEditDelegate delegate) ->
            delegate.setEditMode(request.isEditMode()));
    registerEdit(
        messengers,
        AddUnitsRequest.TYPE,
        (request, delegate) ->
            delegate.addUnits(
                request.territory.resolveTerritory(gameData),
                NewUnits.createAll(request.units, gameData)));
    registerEdit(
        messengers,
        RemoveUnitsRequest.TYPE,
        (request, delegate) ->
            delegate.removeUnits(
                request.territory.resolveTerritory(gameData),
                EntityRef.resolveUnits(request.units, gameData)));
    registerEdit(
        messengers,
        ChangeTerritoryOwnerRequest.TYPE,
        (request, delegate) ->
            delegate.changeTerritoryOwner(
                request.territory.resolveTerritory(gameData),
                request.player.resolvePlayer(gameData)));
    registerEdit(
        messengers,
        ChangeResourceRequest.TYPE,
        (request, delegate) ->
            delegate.changeResource(
                request.player.resolvePlayer(gameData), request.resourceName, request.newTotal));
    registerEdit(
        messengers,
        AddTechAdvanceRequest.TYPE,
        (request, delegate) ->
            delegate.addTechAdvance(
                request.player.resolvePlayer(gameData), resolveTechs(request.techs, gameData)));
    registerEdit(
        messengers,
        RemoveTechAdvanceRequest.TYPE,
        (request, delegate) ->
            delegate.removeTechAdvance(
                request.player.resolvePlayer(gameData), resolveTechs(request.techs, gameData)));
    registerEdit(
        messengers,
        AddCommentRequest.TYPE,
        (request, delegate) -> delegate.addComment(request.getMessage()));
    registerEdit(
        messengers,
        ChangeUnitHitDamageRequest.TYPE,
        (request, delegate) ->
            delegate.changeUnitHitDamage(
                UnitDamage.resolveAll(request.unitDamages, gameData),
                request.territory.resolveTerritory(gameData)));
    registerEdit(
        messengers,
        ChangeUnitBombingDamageRequest.TYPE,
        (request, delegate) ->
            delegate.changeUnitBombingDamage(
                UnitDamage.resolveAll(request.unitDamages, gameData),
                request.territory.resolveTerritory(gameData)));
    registerEdit(
        messengers,
        ChangePoliticalRelationshipsRequest.TYPE,
        (request, delegate) ->
            delegate.changePoliticalRelationships(
                request.relationshipChanges.stream()
                    .map(change -> change.resolve(gameData))
                    .toList()));
  }

  /** Registers an edit, which is answered with the reason if it isn't possible. */
  private static <T extends GameMessage> void registerEdit(
      final Messengers messengers,
      final GameMessageType<T> type,
      final BiFunction<T, IEditDelegate, String> edit) {
    messengers.registerMessageHandler(
        type,
        (final T request, final IEditDelegate delegate) ->
            new ErrorResponse(edit.apply(request, delegate)));
  }

  private static List<TechAdvance> resolveTechs(final List<String> names, final GameData gameData) {
    return WireNames.resolve(names, gameData.getTechnologyFrontier()::getAdvanceByName);
  }

  @RemoteActionCode(12)
  void setEditMode(boolean editMode);

  @AllArgsConstructor
  class SetEditModeRequest implements GameMessage {
    public static final GameMessageType<SetEditModeRequest> TYPE =
        GameMessageType.of("edit.setEditModeRequest", SenderRule.ON_TURN, SetEditModeRequest.class);

    @Getter private final boolean editMode;
  }

  @RemoteActionCode(11)
  @Nullable
  String removeUnits(Territory t, Collection<Unit> units);

  class RemoveUnitsRequest implements GameMessage {
    public static final GameMessageType<RemoveUnitsRequest> TYPE =
        GameMessageType.of("edit.removeUnitsRequest", SenderRule.ON_TURN, RemoveUnitsRequest.class);

    private final EntityRef territory;
    private final List<EntityRef> units;

    public RemoveUnitsRequest(final Territory territory, final Collection<Unit> units) {
      this.territory = EntityRef.of(territory);
      this.units = EntityRef.ofUnits(units);
    }
  }

  @RemoteActionCode(2)
  @Nullable
  String addUnits(Territory t, Collection<Unit> units);

  class AddUnitsRequest implements GameMessage {
    public static final GameMessageType<AddUnitsRequest> TYPE =
        GameMessageType.of("edit.addUnitsRequest", SenderRule.ON_TURN, AddUnitsRequest.class);

    private final EntityRef territory;
    private final List<NewUnits> units;

    public AddUnitsRequest(final Territory territory, final Collection<Unit> units) {
      this.territory = EntityRef.of(territory);
      this.units = NewUnits.of(units);
    }
  }

  @RemoteActionCode(6)
  @Nullable
  String changeTerritoryOwner(Territory t, GamePlayer player);

  class ChangeTerritoryOwnerRequest implements GameMessage {
    public static final GameMessageType<ChangeTerritoryOwnerRequest> TYPE =
        GameMessageType.of(
            "edit.changeTerritoryOwnerRequest",
            SenderRule.ON_TURN,
            ChangeTerritoryOwnerRequest.class);

    private final EntityRef territory;
    private final EntityRef player;

    public ChangeTerritoryOwnerRequest(final Territory territory, final GamePlayer player) {
      this.territory = EntityRef.of(territory);
      this.player = EntityRef.of(player);
    }
  }

  @RemoteActionCode(13)
  @Nullable
  String changeResource(GamePlayer player, String resourceName, int newTotal);

  class ChangeResourceRequest implements GameMessage {
    public static final GameMessageType<ChangeResourceRequest> TYPE =
        GameMessageType.of(
            "edit.changeResourceRequest", SenderRule.ON_TURN, ChangeResourceRequest.class);

    private final EntityRef player;
    private final String resourceName;
    private final int newTotal;

    public ChangeResourceRequest(
        final GamePlayer player, final String resourceName, final int newTotal) {
      this.player = EntityRef.of(player);
      this.resourceName = resourceName;
      this.newTotal = newTotal;
    }
  }

  @RemoteActionCode(1)
  @Nullable
  String addTechAdvance(GamePlayer player, Collection<TechAdvance> advance);

  class AddTechAdvanceRequest implements GameMessage {
    public static final GameMessageType<AddTechAdvanceRequest> TYPE =
        GameMessageType.of(
            "edit.addTechAdvanceRequest", SenderRule.ON_TURN, AddTechAdvanceRequest.class);

    private final EntityRef player;
    private final List<String> techs;

    public AddTechAdvanceRequest(final GamePlayer player, final Collection<TechAdvance> techs) {
      this.player = EntityRef.of(player);
      this.techs = WireNames.of(techs);
    }
  }

  @RemoteActionCode(10)
  @Nullable
  String removeTechAdvance(GamePlayer player, Collection<TechAdvance> advance);

  class RemoveTechAdvanceRequest implements GameMessage {
    public static final GameMessageType<RemoveTechAdvanceRequest> TYPE =
        GameMessageType.of(
            "edit.removeTechAdvanceRequest", SenderRule.ON_TURN, RemoveTechAdvanceRequest.class);

    private final EntityRef player;
    private final List<String> techs;

    public RemoveTechAdvanceRequest(final GamePlayer player, final Collection<TechAdvance> techs) {
      this.player = EntityRef.of(player);
      this.techs = WireNames.of(techs);
    }
  }

  @RemoteActionCode(8)
  @Nullable
  String changeUnitHitDamage(IntegerMap<Unit> unitDamageMap, Territory territory);

  class ChangeUnitHitDamageRequest implements GameMessage {
    public static final GameMessageType<ChangeUnitHitDamageRequest> TYPE =
        GameMessageType.of(
            "edit.changeUnitHitDamageRequest",
            SenderRule.ON_TURN,
            ChangeUnitHitDamageRequest.class);

    private final List<UnitDamage> unitDamages;
    private final EntityRef territory;

    public ChangeUnitHitDamageRequest(
        final IntegerMap<Unit> unitDamageMap, final Territory territory) {
      this.unitDamages = UnitDamage.of(unitDamageMap);
      this.territory = EntityRef.of(territory);
    }
  }

  @RemoteActionCode(7)
  @Nullable
  String changeUnitBombingDamage(IntegerMap<Unit> unitDamageMap, Territory territory);

  class ChangeUnitBombingDamageRequest implements GameMessage {
    public static final GameMessageType<ChangeUnitBombingDamageRequest> TYPE =
        GameMessageType.of(
            "edit.changeUnitBombingDamageRequest",
            SenderRule.ON_TURN,
            ChangeUnitBombingDamageRequest.class);

    private final List<UnitDamage> unitDamages;
    private final EntityRef territory;

    public ChangeUnitBombingDamageRequest(
        final IntegerMap<Unit> unitDamageMap, final Territory territory) {
      this.unitDamages = UnitDamage.of(unitDamageMap);
      this.territory = EntityRef.of(territory);
    }
  }

  @RemoteActionCode(0)
  @Nullable
  String addComment(String message);

  @AllArgsConstructor
  class AddCommentRequest implements GameMessage {
    public static final GameMessageType<AddCommentRequest> TYPE =
        GameMessageType.of("edit.addCommentRequest", SenderRule.ON_TURN, AddCommentRequest.class);

    public static final int MAX_LENGTH = 2000;

    private final String message;

    public String getMessage() {
      return StringUtils.truncate(message, MAX_LENGTH);
    }
  }

  @RemoteActionCode(4)
  @Nullable
  String changePoliticalRelationships(
      Collection<Triple<GamePlayer, GamePlayer, RelationshipType>> relationshipChanges);

  class ChangePoliticalRelationshipsRequest implements GameMessage {
    public static final GameMessageType<ChangePoliticalRelationshipsRequest> TYPE =
        GameMessageType.of(
            "edit.changePoliticalRelationshipsRequest",
            SenderRule.ON_TURN,
            ChangePoliticalRelationshipsRequest.class);

    private final List<RelationshipChange> relationshipChanges;

    public ChangePoliticalRelationshipsRequest(
        final Collection<Triple<GamePlayer, GamePlayer, RelationshipType>> relationshipChanges) {
      this.relationshipChanges =
          relationshipChanges.stream()
              .map(
                  change ->
                      new RelationshipChange(
                          EntityRef.of(change.getFirst()),
                          EntityRef.of(change.getSecond()),
                          change.getThird().getName()))
              .toList();
    }
  }

  /** Units of one type and owner that the receiver is to create. */
  @AllArgsConstructor(access = AccessLevel.PRIVATE)
  final class NewUnits {
    /** More than the edit window lets a player add, and few enough to create. */
    private static final int MAX_COUNT = 1000;

    private final String type;
    private final EntityRef owner;
    private final int count;

    private static List<NewUnits> of(final Collection<Unit> units) {
      final Map<UnitOwner, Long> counts =
          units.stream()
              .collect(
                  Collectors.groupingBy(UnitOwner::new, LinkedHashMap::new, Collectors.counting()));
      return counts.entrySet().stream()
          .map(
              entry ->
                  new NewUnits(
                      entry.getKey().getType().getName(),
                      EntityRef.of(entry.getKey().getOwner()),
                      Math.toIntExact(entry.getValue())))
          .toList();
    }

    private static List<Unit> createAll(final List<NewUnits> units, final GameData gameData) {
      return units.stream().flatMap(entry -> entry.create(gameData).stream()).toList();
    }

    private List<Unit> create(final GameData gameData) {
      if (count < 1 || count > MAX_COUNT) {
        throw new IllegalArgumentException("Cannot add this number of units: " + count);
      }
      return gameData
          .getUnitTypeList()
          .getUnitTypeOrThrow(type)
          .create(count, owner.resolvePlayer(gameData));
    }
  }

  /** The damage that a unit is to have. */
  @AllArgsConstructor(access = AccessLevel.PRIVATE)
  final class UnitDamage {
    private final EntityRef unit;
    private final int damage;

    private static List<UnitDamage> of(final IntegerMap<Unit> damages) {
      return damages.entrySet().stream()
          .map(entry -> new UnitDamage(EntityRef.of(entry.getKey()), entry.getValue()))
          .toList();
    }

    private static IntegerMap<Unit> resolveAll(
        final List<UnitDamage> damages, final GameData gameData) {
      final IntegerMap<Unit> result = new IntegerMap<>();
      damages.forEach(entry -> result.put(entry.unit.resolveUnit(gameData), entry.damage));
      return result;
    }
  }

  /** The relationship that two players are to have. */
  @AllArgsConstructor(access = AccessLevel.PRIVATE)
  final class RelationshipChange {
    private final EntityRef player1;
    private final EntityRef player2;
    private final String relationshipType;

    private Triple<GamePlayer, GamePlayer, RelationshipType> resolve(final GameData gameData) {
      return Triple.of(
          player1.resolvePlayer(gameData),
          player2.resolvePlayer(gameData),
          WireNames.resolve(
              relationshipType, gameData.getRelationshipTypeList()::getRelationshipType));
    }
  }
}
