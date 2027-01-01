package games.strategy.engine.framework;

import com.google.common.collect.ImmutableSet;
import com.google.common.collect.ObjectArrays;
import com.google.gson.JsonElement;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.NamedUnitHolder;
import games.strategy.engine.data.TechnologyFrontier;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.engine.data.properties.IEditableProperty;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.data.serializer.ObjectGraphHashes;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.delegate.TechAdvance;
import games.strategy.triplea.delegate.data.BattleRecordsSaver;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Compares a game with one that was rebuilt from its save, field by field, history and delegates
 * included.
 */
@UtilityClass
class SavedGameDiff {

  /** Fields whose value doesn't matter to the game. */
  private static final String[] IGNORED_FIELDS = {
    // compared without the units that nothing refers to, see getUnits
    "GameData.unitsList",
    // only for exporting a new game, and never saved
    "GameData.attachmentOrderAndValues",
    // a condition sets it each time before reading it
    "AbstractRulesAttachment.territoryCount",
    // only sorts the options, all of which come from the map, for display
    "GameProperties.ordering",
    // nothing uses them any more
    "AbstractBattle.dependentUnits",
    "AbstractBattle.amphibiousLandAttackers",
    "DependentBattle.attackingFrom",
    "MustFightBattle.defendingAa",
    "MustFightBattle.offensiveAa",
    "MustFightBattle.defendingAaTypes",
    "MustFightBattle.offensiveAaTypes",
    "StrategicBombingRaidBattle.targets",
    // Caches, which are filled on first use. What they hold is compared all the same.
    "GamePlayer.techAttachment",
    "ProductionFrontier.cachedRules",
    "RepairFrontier.cachedRules"
  };

  /** Returns a line for each difference, up to a limit; empty if the games are equal. */
  static List<String> between(final GameData original, final GameData rebuilt) {
    return ObjectGraphDiff.between(
        partsOf(original, rebuilt), partsOf(rebuilt, rebuilt), IGNORED_FIELDS);
  }

  /**
   * Like {@link #between}, but for a game that was taken back by undoing changes. It leaves out
   * what that doesn't restore: the order of the units in a place, the round in which a relationship
   * began, and whether something empty was there at all, eg: a resource that a player has none of.
   * It also leaves out the delegates, as their state is not taken back.
   */
  static List<String> betweenTakenBack(final GameData takenBack, final GameData replayed) {
    return ObjectGraphDiff.betweenIgnoringEmpty(
        List.of(gamePartsOf(takenBack, replayed), getUnitIdsByPlace(takenBack)),
        List.of(gamePartsOf(replayed, replayed), getUnitIdsByPlace(replayed)),
        ObjectArrays.concat(
            IGNORED_FIELDS,
            new String[] {
              "Territory.unitCollection", "GamePlayer.unitsHeld", "Relationship.roundCreated"
            },
            String.class));
  }

  /** Fields that say the same in another way for a game of an older release. */
  private static final String[] IGNORED_FIELDS_OF_OLD_GAMES = {
    // nothing uses it any more
    "GameData.gameVersion",
    // the old game doesn't tell its start
    "GameData.gameXmlSha256",
    "GameData.startingUnitIds",
    // its changes can have another class now, see History#modernize
    "GameData.gameHistory",
    // Undoing a change sets it to the round of that time, as for a save from the history. The
    // converted game has it from its history.
    "Relationship.roundCreated",
    // Compared as text, because it can refer to territories of the game that this one was copied
    // from.
    "GameData.battleRecordsList",
    // compared as in getPlayerOptions
    "GameProperties.playerProperties",
    // Compared as in getSubmarineRules, as 'isSub' stands for all of the others.
    "UnitAttachment.isSub",
    "UnitAttachment.canEvade",
    "UnitAttachment.isFirstStrike",
    "UnitAttachment.canMoveThroughEnemies",
    "UnitAttachment.canBeMovedThroughByEnemies",
    // compared as in getTechnologies
    "TechnologyFrontier.techs"
  };

  /**
   * Like {@link #between}, but for a game of an older release and the text save that it was
   * converted to. Leaves out the history, which {@link OldSaveConverter} compares.
   */
  static List<String> betweenConverted(final GameData original, final GameData converted) {
    return ObjectGraphDiff.betweenIgnoringEmpty(
        List.of(
            partsOf(original, converted),
            getPlayerOptions(original),
            getSubmarineRules(original),
            getTechnologies(original),
            getBattleRecords(original)),
        List.of(
            partsOf(converted, original),
            getPlayerOptions(converted),
            getSubmarineRules(converted),
            getTechnologies(converted),
            getBattleRecords(converted)),
        ObjectArrays.concat(IGNORED_FIELDS, IGNORED_FIELDS_OF_OLD_GAMES, String.class));
  }

  /**
   * Leaves out the old name of an option that is there under its present name too, see {@link
   * GameProperties#ensurePropertyPuIncomeBonusFor}.
   */
  private static Map<String, IEditableProperty<?>> getPlayerOptions(final GameData data) {
    final Map<String, IEditableProperty<?>> options =
        data.getProperties().getPlayerPropertiesByName();
    data.getPlayerList()
        .getPlayers()
        .forEach(player -> options.remove(player.getName() + "PU Income Bonus"));
    return options;
  }

  /** Returns the text of each battle by round. The order of players and battles doesn't count. */
  private static Map<Integer, Set<String>> getBattleRecords(final GameData data) {
    final GameRefResolver refs = new GameRefResolver(data);
    final Map<Integer, Set<String>> battlesByRound = new HashMap<>();
    data.getBattleRecordsList()
        .getBattleRecordsMap()
        .forEach(
            (round, records) -> {
              final Set<String> battles = new HashSet<>();
              for (final JsonElement player :
                  new BattleRecordsSaver().write(records, refs).getAsJsonArray("players")) {
                for (final JsonElement battle :
                    player.getAsJsonObject().getAsJsonArray("battles")) {
                  battles.add(player.getAsJsonObject().get("player") + " " + battle);
                }
              }
              battlesByRound.put(round, battles);
            });
    return battlesByRound;
  }

  private static Map<String, List<Boolean>> getSubmarineRules(final GameData data) {
    return data.getUnitTypeList().stream()
        .collect(
            Collectors.toMap(
                UnitType::getName,
                type -> {
                  final UnitAttachment attachment = type.getUnitAttachment();
                  return List.of(
                      attachment.getCanEvade(),
                      attachment.getIsFirstStrike(),
                      attachment.getCanMoveThroughEnemies(),
                      attachment.getCanBeMovedThroughByEnemies());
                }));
  }

  /** A release from before July 2026 could list a technology twice, which made no difference. */
  private static Map<String, List<String>> getTechnologies(final GameData data) {
    final Map<String, List<String>> technologies = new HashMap<>();
    for (final GamePlayer player : data.getPlayerList().getPlayers()) {
      for (final TechnologyFrontier frontier : player.getTechnologyFrontierList().getFrontiers()) {
        technologies.put(
            player.getName() + " " + frontier.getName(),
            frontier.getTechs().stream().map(TechAdvance::getName).distinct().toList());
      }
    }
    return technologies;
  }

  private static Map<String, Set<UUID>> getUnitIdsByPlace(final GameData data) {
    return Stream.<NamedUnitHolder>concat(
            data.getMap().getTerritories().stream(), data.getPlayerList().getPlayers().stream())
        .collect(
            Collectors.toMap(
                holder -> holder.getType() + " " + holder.getName(),
                holder ->
                    holder.getUnitCollection().stream()
                        .map(Unit::getId)
                        .collect(Collectors.toSet())));
  }

  private static Map<String, Object> partsOf(final GameData data, final GameData rebuilt) {
    final Map<String, Object> delegates = new HashMap<>();
    for (final IDelegate delegate : data.getDelegates()) {
      delegates.put(
          delegate.getName(),
          Arrays.asList(delegate.getClass(), delegate.getDisplayName(), delegate.saveState()));
    }
    return Map.of("game", gamePartsOf(data, rebuilt), "delegates", delegates);
  }

  private static Map<String, Object> gamePartsOf(final GameData data, final GameData rebuilt) {
    fillTargetCaches(data);
    final Map<String, Object> techAttachments = new HashMap<>();
    for (final GamePlayer player : data.getPlayerList().getPlayers()) {
      techAttachments.put(player.getName(), player.getTechAttachment());
    }
    return Map.of(
        "data", data,
        "units", getUnits(data, rebuilt),
        "techAttachments", techAttachments);
  }

  /**
   * Returns a hash for each field that {@link #between} compares, except for the history and the
   * delegates. Those are in the save as they are, and don't depend on how a release builds a game.
   */
  static Map<String, String> hashFields(final GameData data) {
    fillTargetCaches(data);
    return ObjectGraphHashes.of(
        data,
        ImmutableSet.<String>builder().add(IGNORED_FIELDS).add("GameData.gameHistory").build());
  }

  /**
   * Returns the units of {@code data}, except those that {@code rebuilt} lacks. A rebuilt game has
   * every unit that any part of its save refers to, so the game has no use for the others, eg:
   * units that the edit panel made and that were not placed.
   */
  private static Map<UUID, Unit> getUnits(final GameData data, final GameData rebuilt) {
    return data.getUnits().getUnits().stream()
        .filter(unit -> rebuilt.getUnits().get(unit.getId()) != null)
        .collect(Collectors.toMap(Unit::getId, unit -> unit));
  }

  private static void fillTargetCaches(final GameData data) {
    for (final UnitType type : data.getUnitTypeList()) {
      final UnitAttachment attachment = type.getUnitAttachment();
      attachment.getCanNotTarget();
      attachment.getCanNotBeTargetedBy();
    }
  }
}
