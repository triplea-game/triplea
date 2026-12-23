package org.triplea.sound;

import games.strategy.engine.framework.I18n;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NonNls;

/** Contains the sound file names and the directory of all sound files. */
public final class SoundPath {
  // MAKE SURE TO ADD NEW SOUNDS TO THE getAllSoundOptions() METHOD! (or else the user's preference
  // will not be saved)

  @NonNls public static final String CLIP_BATTLE_X_HIT = "_hit";
  @NonNls public static final String CLIP_BATTLE_X_MISS = "_miss";
  @NonNls public static final String CLIP_BATTLE_X_PREFIX = "battle_";
  @NonNls public static final String CLIP_CHAT_MESSAGE = "chat_message";
  @NonNls public static final String CLIP_CHAT_SLAP = "chat_slap";
  @NonNls public static final String CLIP_CHAT_JOIN_GAME = "chat_join_game";
  @NonNls public static final String CLIP_CLICK_BUTTON = "click_button";
  @NonNls public static final String CLIP_TRIGGERED_DEFEAT_SOUND = "defeat_";
  @NonNls public static final String CLIP_TRIGGERED_VICTORY_SOUND = "victory_";
  @NonNls public static final String CLIP_BATTLE_AA_HIT = "battle_aa_hit";
  @NonNls public static final String CLIP_BATTLE_AA_MISS = "battle_aa_miss";
  @NonNls public static final String CLIP_BATTLE_AIR = "battle_air";
  @NonNls public static final String CLIP_BATTLE_AIR_SUCCESSFUL = "battle_air_successful";
  @NonNls public static final String CLIP_BATTLE_BOMBARD = "battle_bombard";
  @NonNls public static final String CLIP_BATTLE_FAILURE = "battle_failure";
  @NonNls public static final String CLIP_BATTLE_LAND = "battle_land";
  @NonNls public static final String CLIP_BATTLE_RETREAT_AIR = "battle_retreat_air";
  @NonNls public static final String CLIP_BATTLE_RETREAT_LAND = "battle_retreat_land";
  @NonNls public static final String CLIP_BATTLE_RETREAT_SEA = "battle_retreat_sea";
  @NonNls public static final String CLIP_BATTLE_RETREAT_SUBMERGE = "battle_retreat_submerge";
  @NonNls public static final String CLIP_BATTLE_SEA_NORMAL = "battle_sea_normal";
  @NonNls public static final String CLIP_BATTLE_SEA_SUBS = "battle_sea_subs";
  @NonNls public static final String CLIP_BATTLE_SEA_SUCCESSFUL = "battle_sea_successful";
  @NonNls public static final String CLIP_BATTLE_STALEMATE = "battle_stalemate";
  @NonNls public static final String CLIP_BOMBING_ROCKET = "bombing_rocket";
  @NonNls public static final String CLIP_BOMBING_STRATEGIC = "bombing_strategic";
  @NonNls public static final String CLIP_GAME_START = "game_start";
  @NonNls public static final String CLIP_GAME_WON = "game_won";
  @NonNls public static final String CLIP_TRIGGERED_NOTIFICATION_SOUND = "notification_";
  @NonNls public static final String CLIP_PHASE_BATTLE = "phase_battle";
  @NonNls public static final String CLIP_PHASE_END_TURN = "phase_end_turn";
  @NonNls public static final String CLIP_PHASE_MOVE_COMBAT = "phase_move_combat";
  @NonNls public static final String CLIP_PHASE_MOVE_NONCOMBAT = "phase_move_noncombat";
  @NonNls public static final String CLIP_PHASE_PLACEMENT = "phase_placement";
  @NonNls public static final String CLIP_PHASE_POLITICS = "phase_politics";
  @NonNls public static final String CLIP_PHASE_PURCHASE = "phase_purchase";
  @NonNls public static final String CLIP_PHASE_TECHNOLOGY = "phase_technology";
  @NonNls public static final String CLIP_PHASE_USER_ACTIONS = "phase_user_actions";
  @NonNls public static final String CLIP_PLACED_AIR = "placed_air";
  @NonNls public static final String CLIP_PLACED_INFRASTRUCTURE = "placed_infrastructure";
  @NonNls public static final String CLIP_PLACED_LAND = "placed_land";
  @NonNls public static final String CLIP_PLACED_SEA = "placed_sea";
  @NonNls public static final String CLIP_POLITICAL_ACTION_FAILURE = "political_action_failure";

  @NonNls
  public static final String CLIP_POLITICAL_ACTION_SUCCESSFUL = "political_action_successful";

  @NonNls public static final String CLIP_REQUIRED_YOUR_TURN_SERIES = "required_your_turn_series";
  @NonNls public static final String CLIP_TECHNOLOGY_FAILURE = "technology_failure";
  @NonNls public static final String CLIP_TECHNOLOGY_SUCCESSFUL = "technology_successful";
  @NonNls public static final String CLIP_TERRITORY_CAPTURE_BLITZ = "territory_capture_blitz";
  @NonNls public static final String CLIP_TERRITORY_CAPTURE_CAPITAL = "territory_capture_capital";
  @NonNls public static final String CLIP_TERRITORY_CAPTURE_LAND = "territory_capture_land";
  @NonNls public static final String CLIP_TERRITORY_CAPTURE_SEA = "territory_capture_sea";
  @NonNls public static final String CLIP_USER_ACTION_FAILURE = "user_action_failure";
  @NonNls public static final String CLIP_USER_ACTION_SUCCESSFUL = "user_action_successful";

  private SoundPath() {}

  public static Set<String> getAllSoundOptions() {
    return getAllSoundOptionsWithDescription().keySet();
  }

  /** Maps each clip name to the key of its description. */
  private static Map<String, String> getAllSoundOptionsWithDescription() {
    final Map<String, String> soundOptions = new HashMap<>();

    soundOptions.put(SoundPath.CLIP_CHAT_MESSAGE, "calc.SoundPath.chatMessage");
    soundOptions.put(SoundPath.CLIP_CHAT_SLAP, "calc.SoundPath.chatSlap");
    soundOptions.put(SoundPath.CLIP_CHAT_JOIN_GAME, "calc.SoundPath.chatJoinGame");
    soundOptions.put(SoundPath.CLIP_CLICK_BUTTON, "calc.SoundPath.clickButton");
    soundOptions.put(SoundPath.CLIP_GAME_START, "calc.SoundPath.gameStart");
    soundOptions.put(SoundPath.CLIP_GAME_WON, "calc.SoundPath.gameWon");
    soundOptions.put(
        SoundPath.CLIP_REQUIRED_YOUR_TURN_SERIES, "calc.SoundPath.requiredYourTurnSeries");
    soundOptions.put(SoundPath.CLIP_BATTLE_AA_HIT, "calc.SoundPath.battleAaHit");
    soundOptions.put(SoundPath.CLIP_BATTLE_AA_MISS, "calc.SoundPath.battleAaMiss");
    soundOptions.put(SoundPath.CLIP_BATTLE_AIR, "calc.SoundPath.battleAir");
    soundOptions.put(SoundPath.CLIP_BATTLE_AIR_SUCCESSFUL, "calc.SoundPath.battleAirSuccessful");
    soundOptions.put(SoundPath.CLIP_BATTLE_BOMBARD, "calc.SoundPath.battleBombard");
    soundOptions.put(SoundPath.CLIP_BATTLE_FAILURE, "calc.SoundPath.battleFailure");
    soundOptions.put(SoundPath.CLIP_BATTLE_LAND, "calc.SoundPath.battleLand");
    soundOptions.put(SoundPath.CLIP_BATTLE_RETREAT_AIR, "calc.SoundPath.battleRetreatAir");
    soundOptions.put(SoundPath.CLIP_BATTLE_RETREAT_LAND, "calc.SoundPath.battleRetreatLand");
    soundOptions.put(SoundPath.CLIP_BATTLE_RETREAT_SEA, "calc.SoundPath.battleRetreatSea");
    soundOptions.put(
        SoundPath.CLIP_BATTLE_RETREAT_SUBMERGE, "calc.SoundPath.battleRetreatSubmerge");
    soundOptions.put(SoundPath.CLIP_BATTLE_SEA_NORMAL, "calc.SoundPath.battleSeaNormal");
    soundOptions.put(SoundPath.CLIP_BATTLE_SEA_SUBS, "calc.SoundPath.battleSeaSubs");
    soundOptions.put(SoundPath.CLIP_BATTLE_SEA_SUCCESSFUL, "calc.SoundPath.battleSeaSuccessful");
    soundOptions.put(SoundPath.CLIP_BATTLE_STALEMATE, "calc.SoundPath.battleStalemate");
    soundOptions.put(SoundPath.CLIP_BOMBING_ROCKET, "calc.SoundPath.bombingRocket");
    soundOptions.put(SoundPath.CLIP_BOMBING_STRATEGIC, "calc.SoundPath.bombingStrategic");
    soundOptions.put(SoundPath.CLIP_PHASE_BATTLE, "calc.SoundPath.phaseBattle");
    soundOptions.put(SoundPath.CLIP_PHASE_END_TURN, "calc.SoundPath.phaseEndTurn");
    soundOptions.put(SoundPath.CLIP_PHASE_MOVE_COMBAT, "calc.SoundPath.phaseMoveCombat");
    soundOptions.put(SoundPath.CLIP_PHASE_MOVE_NONCOMBAT, "calc.SoundPath.phaseMoveNoncombat");
    soundOptions.put(SoundPath.CLIP_PHASE_PLACEMENT, "calc.SoundPath.phasePlacement");
    soundOptions.put(SoundPath.CLIP_PHASE_POLITICS, "calc.SoundPath.phasePolitics");
    soundOptions.put(SoundPath.CLIP_PHASE_PURCHASE, "calc.SoundPath.phasePurchase");
    soundOptions.put(SoundPath.CLIP_PHASE_TECHNOLOGY, "calc.SoundPath.phaseTechnology");
    soundOptions.put(SoundPath.CLIP_PHASE_USER_ACTIONS, "calc.SoundPath.phaseUserActions");
    soundOptions.put(SoundPath.CLIP_PLACED_AIR, "calc.SoundPath.placedAir");
    soundOptions.put(SoundPath.CLIP_PLACED_INFRASTRUCTURE, "calc.SoundPath.placedInfrastructure");
    soundOptions.put(SoundPath.CLIP_PLACED_LAND, "calc.SoundPath.placedLand");
    soundOptions.put(SoundPath.CLIP_PLACED_SEA, "calc.SoundPath.placedSea");
    soundOptions.put(
        SoundPath.CLIP_POLITICAL_ACTION_FAILURE, "calc.SoundPath.politicalActionFailure");
    soundOptions.put(
        SoundPath.CLIP_POLITICAL_ACTION_SUCCESSFUL, "calc.SoundPath.politicalActionSuccessful");
    soundOptions.put(SoundPath.CLIP_TECHNOLOGY_FAILURE, "calc.SoundPath.technologyFailure");
    soundOptions.put(SoundPath.CLIP_TECHNOLOGY_SUCCESSFUL, "calc.SoundPath.technologySuccessful");
    soundOptions.put(
        SoundPath.CLIP_TERRITORY_CAPTURE_BLITZ, "calc.SoundPath.territoryCaptureBlitz");
    soundOptions.put(
        SoundPath.CLIP_TERRITORY_CAPTURE_CAPITAL, "calc.SoundPath.territoryCaptureCapital");
    soundOptions.put(SoundPath.CLIP_TERRITORY_CAPTURE_LAND, "calc.SoundPath.territoryCaptureLand");
    soundOptions.put(SoundPath.CLIP_TERRITORY_CAPTURE_SEA, "calc.SoundPath.territoryCaptureSea");
    soundOptions.put(
        SoundPath.CLIP_TRIGGERED_NOTIFICATION_SOUND, "calc.SoundPath.triggeredNotificationSound");
    soundOptions.put(SoundPath.CLIP_TRIGGERED_DEFEAT_SOUND, "calc.SoundPath.triggeredDefeatSound");
    soundOptions.put(
        SoundPath.CLIP_TRIGGERED_VICTORY_SOUND, "calc.SoundPath.triggeredVictorySound");
    soundOptions.put(SoundPath.CLIP_USER_ACTION_FAILURE, "calc.SoundPath.userActionFailure");
    soundOptions.put(SoundPath.CLIP_USER_ACTION_SUCCESSFUL, "calc.SoundPath.userActionSuccessful");
    return soundOptions;
  }

  public static List<SoundOptionCheckBox> getSoundOptions() {
    return getAllSoundOptionsWithDescription().entrySet().stream()
        .map(e -> new SoundOptionCheckBox(e.getKey(), I18n.text(e.getValue())))
        .collect(Collectors.toList());
  }
}
