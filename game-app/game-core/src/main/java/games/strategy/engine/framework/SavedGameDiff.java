package games.strategy.engine.framework;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.delegate.IDelegate;
import games.strategy.triplea.attachments.UnitAttachment;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.experimental.UtilityClass;

/**
 * Compares a game with one that was read from its save, field by field, history and delegates
 * included.
 */
@UtilityClass
class SavedGameDiff {

  /** Fields whose value doesn't matter to the game. */
  private static final String[] IGNORED_FIELDS = {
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
  static List<String> between(final GameData original, final GameData loaded) {
    return ObjectGraphDiff.between(partsOf(original), partsOf(loaded), IGNORED_FIELDS);
  }

  private static Map<String, Object> partsOf(final GameData data) {
    final Map<String, Object> delegates = new HashMap<>();
    for (final IDelegate delegate : data.getDelegates()) {
      delegates.put(
          delegate.getName(),
          Arrays.asList(delegate.getClass(), delegate.getDisplayName(), delegate.saveState()));
    }
    return Map.of("game", gamePartsOf(data), "delegates", delegates);
  }

  private static Map<String, Object> gamePartsOf(final GameData data) {
    fillTargetCaches(data);
    final Map<String, Object> techAttachments = new HashMap<>();
    for (final GamePlayer player : data.getPlayerList().getPlayers()) {
      techAttachments.put(player.getName(), player.getTechAttachment());
    }
    return Map.of(
        "data", data,
        "techAttachments", techAttachments);
  }

  private static void fillTargetCaches(final GameData data) {
    for (final UnitType type : data.getUnitTypeList()) {
      final UnitAttachment attachment = type.getUnitAttachment();
      attachment.getCanNotTarget();
      attachment.getCanNotBeTargetedBy();
    }
  }
}
