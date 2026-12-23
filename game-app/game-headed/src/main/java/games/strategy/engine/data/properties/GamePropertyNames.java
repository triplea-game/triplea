package games.strategy.engine.data.properties;

import static java.util.Map.entry;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.Constants;
import java.util.Map;
import lombok.experimental.UtilityClass;

/**
 * Display names of the game properties that the engine knows. The names themselves stay English, as
 * maps and saved games use them.
 */
@UtilityClass
class GamePropertyNames {
  @VisibleForTesting
  static final Map<String, String> KEYS =
      Map.ofEntries(
          entry(Constants.NEUTRAL_CHARGE_PROPERTY, "settings.GamePropertyNames.neutralCharge"),
          entry(
              Constants.TWO_HIT_BATTLESHIP_PROPERTY, "settings.GamePropertyNames.twoHitBattleship"),
          entry(Constants.ALWAYS_ON_AA_PROPERTY, "settings.GamePropertyNames.alwaysOnAa"),
          entry(
              Constants.LHTR_CARRIER_PRODUCTION_RULES,
              "settings.GamePropertyNames.lhtrCarrierProductionRules"),
          entry(
              Constants.CAN_PRODUCE_FIGHTERS_ON_CARRIERS,
              "settings.GamePropertyNames.produceFightersOnCarriers"),
          entry(
              Constants.PRODUCE_NEW_FIGHTERS_ON_OLD_CARRIERS,
              "settings.GamePropertyNames.produceNewFightersOnOldCarriers"),
          entry(
              Constants.MOVE_EXISTING_FIGHTERS_TO_NEW_CARRIERS,
              "settings.GamePropertyNames.moveExistingFightersToNewCarriers"),
          entry(
              Constants.HEAVY_BOMBER_DICE_ROLLS, "settings.GamePropertyNames.heavyBomberDiceRolls"),
          entry(
              Constants.TWO_HIT_BATTLESHIPS_REPAIR_END_OF_TURN,
              "settings.GamePropertyNames.repairHitsEndTurn"),
          entry(Constants.WW2V2, "settings.GamePropertyNames.ww2v2"),
          entry(Constants.TOTAL_VICTORY, "settings.GamePropertyNames.totalVictory"),
          entry(Constants.HONORABLE_SURRENDER, "settings.GamePropertyNames.honorableSurrender"),
          entry(Constants.PROJECTION_OF_POWER, "settings.GamePropertyNames.projectionOfPower"),
          entry(Constants.ALL_ROCKETS_ATTACK, "settings.GamePropertyNames.allRocketsAttack"),
          entry(
              Constants.ROCKETS_CAN_FLY_OVER_IMPASSABLES,
              "settings.GamePropertyNames.rocketsCanFlyOverImpassables"),
          entry(
              Constants.NEUTRALS_ARE_IMPASSABLE,
              "settings.GamePropertyNames.neutralsAreImpassable"),
          entry(
              Constants.NEUTRALS_ARE_BLITZABLE, "settings.GamePropertyNames.neutralsAreBlitzable"),
          entry(
              Constants.PARTIAL_AMPHIBIOUS_RETREAT,
              "settings.GamePropertyNames.partialAmphibiousRetreat"),
          entry(Constants.SELECTABLE_TECH_ROLL, "settings.GamePropertyNames.selectableTechRoll"),
          entry(Constants.TECH_DEVELOPMENT, "settings.GamePropertyNames.techDevelopment"),
          entry(
              Constants.TRANSPORT_UNLOAD_RESTRICTED,
              "settings.GamePropertyNames.transportRestrictedUnload"),
          entry(Constants.RANDOM_AA_CASUALTIES, "settings.GamePropertyNames.randomAaCasualties"),
          entry(Constants.ROLL_AA_INDIVIDUALLY, "settings.GamePropertyNames.rollAaIndividually"),
          entry(
              Constants.LIMIT_ROCKET_AND_SBR_DAMAGE_TO_PRODUCTION,
              "settings.GamePropertyNames.limitSbrDamageToProduction"),
          entry(
              Constants.LIMIT_SBR_DAMAGE_PER_TURN,
              "settings.GamePropertyNames.limitSbrDamagePerTurn"),
          entry(
              Constants.ALLIED_AIR_INDEPENDENT, "settings.GamePropertyNames.alliedAirIndependent"),
          entry(
              Constants.ATTACKER_RETREAT_PLANES,
              "settings.GamePropertyNames.attackerRetreatPlanes"),
          entry(
              Constants.NAVAL_BOMBARD_CASUALTIES_RETURN_FIRE,
              "settings.GamePropertyNames.navalBombardCasualtiesReturnFire"),
          entry(
              Constants.BLITZ_THROUGH_FACTORIES_AND_AA_RESTRICTED,
              "settings.GamePropertyNames.blitzThroughFactoriesAndAaRestricted"),
          entry(
              Constants.AIR_ATTACK_SUB_RESTRICTED,
              "settings.GamePropertyNames.airAttackSubRestricted"),
          entry(Constants.NATIONAL_OBJECTIVES, "settings.GamePropertyNames.nationalObjectives"),
          entry(
              Constants.SUB_CONTROL_SEA_ZONE_RESTRICTED,
              "settings.GamePropertyNames.subControlSeaZoneRestricted"),
          entry(
              Constants.UNIT_PLACEMENT_IN_ENEMY_SEAS,
              "settings.GamePropertyNames.unitPlacementInEnemySeas"),
          entry(
              Constants.TRANSPORT_CONTROL_SEA_ZONE,
              "settings.GamePropertyNames.transportControlSeaZone"),
          entry(
              Constants.MOVEMENT_BY_TERRITORY_RESTRICTED,
              "settings.GamePropertyNames.movementByTerritoryRestricted"),
          entry(
              Constants.TRANSPORT_CASUALTIES_RESTRICTED,
              "settings.GamePropertyNames.transportCasualtiesRestricted"),
          entry(
              Constants.SHORE_BOMBARD_PER_GROUND_UNIT_RESTRICTED,
              "settings.GamePropertyNames.shoreBombardPerGroundUnitRestricted"),
          entry(
              Constants.SBR_AFFECTS_UNIT_PRODUCTION,
              "settings.GamePropertyNames.damageFromBombingDoneToUnits"),
          entry(
              Constants.AA_TERRITORY_RESTRICTED,
              "settings.GamePropertyNames.aaTerritoryRestricted"),
          entry(
              Constants.MULTIPLE_AA_PER_TERRITORY,
              "settings.GamePropertyNames.multipleAaPerTerritory"),
          entry(Constants.IGNORE_SUB_IN_MOVEMENT, "settings.GamePropertyNames.ignoreSubInMovement"),
          entry(Constants.UNPLACED_UNITS_LIVE, "settings.GamePropertyNames.unplacedUnitsLive"),
          entry(Constants.CHOOSE_AA, "settings.GamePropertyNames.chooseAaCasualties"),
          entry(Constants.WW2V3, "settings.GamePropertyNames.ww2v3"),
          entry(Constants.ECONOMIC_VICTORY, "settings.GamePropertyNames.economicVictory"),
          entry(Constants.SUBMERSIBLE_SUBS, "settings.GamePropertyNames.submersibleSubs"),
          entry(
              Constants.USE_DESTROYERS_AND_ARTILLERY,
              "settings.GamePropertyNames.useDestroyersAndArtillery"),
          entry(Constants.LOW_LUCK, "settings.GamePropertyNames.lowLuck"),
          entry(Constants.PU_CAP, "settings.GamePropertyNames.territoryTurnLimit"),
          entry(Constants.KAMIKAZE, "settings.GamePropertyNames.kamikazeAirplanes"),
          entry(Constants.LHTR_HEAVY_BOMBERS, "settings.GamePropertyNames.lhtrHeavyBombers"),
          entry(
              Constants.SCRAMBLE_RULES_IN_EFFECT,
              "settings.GamePropertyNames.scrambleRulesInEffect"),
          entry(
              Constants.SCRAMBLED_UNITS_RETURN_TO_BASE,
              "settings.GamePropertyNames.scrambledUnitsReturnToBase"),
          entry(Constants.SCRAMBLE_TO_SEA_ONLY, "settings.GamePropertyNames.scrambleToSeaOnly"),
          entry(
              Constants.SCRAMBLE_FROM_ISLAND_ONLY,
              "settings.GamePropertyNames.scrambleFromIslandOnly"),
          entry(
              Constants.SCRAMBLE_TO_ANY_AMPHIBIOUS_ASSAULT,
              "settings.GamePropertyNames.scrambleToAnyAmphibiousAssault"),
          entry(Constants.LL_AA_ONLY, "settings.GamePropertyNames.lowLuckForAntiAircraft"),
          entry(
              Constants.PARATROOPERS_CAN_MOVE_DURING_NON_COMBAT,
              "settings.GamePropertyNames.paratroopersCanMoveDuringNonCombat"),
          entry(
              Constants.UNLIMITED_CONSTRUCTIONS,
              "settings.GamePropertyNames.unlimitedConstructions"),
          entry(
              Constants.MORE_CONSTRUCTIONS_WITHOUT_FACTORY,
              "settings.GamePropertyNames.moreConstructionsWithoutFactory"),
          entry(
              Constants.MORE_CONSTRUCTIONS_WITH_FACTORY,
              "settings.GamePropertyNames.moreConstructionsWithFactory"),
          entry(
              Constants.UNIT_PLACEMENT_RESTRICTIONS,
              "settings.GamePropertyNames.unitPlacementRestrictions"),
          entry(
              Constants.TWO_HIT_BATTLESHIPS_REPAIR_BEGINNING_OF_TURN,
              "settings.GamePropertyNames.repairHitsStartTurn"),
          entry(
              Constants.TWO_HITPOINT_UNITS_REQUIRE_REPAIR_FACILITIES,
              "settings.GamePropertyNames.twoHitPointUnitsRequireRepairFacilities"),
          entry(Constants.LL_TECH_ONLY, "settings.GamePropertyNames.lowLuckForTechnology"),
          entry(Constants.TRIGGERED_VICTORY, "settings.GamePropertyNames.triggeredVictory"),
          entry(
              Constants.UNITS_CAN_BE_DESTROYED_INSTEAD_OF_CAPTURED,
              "settings.GamePropertyNames.unitsCanBeDestroyedInsteadOfCaptured"),
          entry(
              Constants.SUICIDE_AND_MUNITION_CASUALTIES_RESTRICTED,
              "settings.GamePropertyNames.suicideAndMunitionCasualtiesRestricted"),
          entry(
              Constants.UNITS_MAY_GIVE_BONUS_MOVEMENT,
              "settings.GamePropertyNames.unitsMayGiveBonusMovement"),
          entry(
              Constants.LL_DAMAGE_ONLY,
              "settings.GamePropertyNames.lowLuckForBombingAndTerritoryDamage"),
          entry(
              Constants.NEUTRAL_FLYOVER_ALLOWED,
              "settings.GamePropertyNames.neutralFlyoverAllowed"),
          entry(
              Constants.UNITS_CAN_BE_CHANGED_ON_CAPTURE,
              "settings.GamePropertyNames.unitsCanBeChangedOnCapture"),
          entry(
              Constants.RELATIONSHIPS_LAST_EXTRA_ROUNDS,
              "settings.GamePropertyNames.relationshipsLastExtraRounds"),
          entry(
              Constants.ALLIANCES_CAN_CHAIN_TOGETHER,
              "settings.GamePropertyNames.alliancesCanChainTogether"),
          entry(
              Constants.RAIDS_MAY_BE_PRECEEDED_BY_AIR_BATTLES,
              "settings.GamePropertyNames.raidsMayBePreceededByAirBattles"),
          entry(
              Constants.BATTLES_MAY_BE_PRECEEDED_BY_AIR_BATTLES,
              "settings.GamePropertyNames.battlesMayBePreceededByAirBattles"),
          entry(
              Constants.USE_KAMIKAZE_SUICIDE_ATTACKS,
              "settings.GamePropertyNames.useKamikazeSuicideAttacks"),
          entry(
              Constants.KAMIKAZE_SUICIDE_ATTACKS_DONE_BY_CURRENT_TERRITORY_OWNER,
              "settings.GamePropertyNames.kamikazeByCurrentTerritoryOwner"),
          entry(
              Constants.PARATROOPERS_CAN_ATTACK_DEEP_INTO_ENEMY_TERRITORY,
              "settings.GamePropertyNames.paratroopersCanAttackDeep"),
          entry(
              Constants.CONVOY_BLOCKADES_ROLL_DICE_FOR_COST,
              "settings.GamePropertyNames.convoyBlockadesRollDiceForCost"),
          entry(
              Constants.AIRBORNE_ATTACKS_ONLY_IN_EXISTING_BATTLES,
              "settings.GamePropertyNames.airborneAttacksOnlyInExistingBattles"),
          entry(
              Constants.SUBS_CAN_END_NONCOMBAT_MOVE_WITH_ENEMIES,
              "settings.GamePropertyNames.subsCanEndNonCombatMoveWithEnemies"),
          entry(
              Constants.REMOVE_ALL_TECH_TOKENS_AT_END_OF_TURN,
              "settings.GamePropertyNames.removeAllTechTokensAtEndOfTurn"),
          entry(
              Constants.KAMIKAZE_SUICIDE_ATTACKS_ONLY_WHERE_BATTLES_ARE,
              "settings.GamePropertyNames.kamikazeOnlyWhereBattlesAre"),
          entry(
              Constants.SUBMARINES_DEFENDING_MAY_SUBMERGE_OR_RETREAT,
              "settings.GamePropertyNames.defendingSubsMaySubmergeOrRetreat"),
          entry(
              Constants.SUPER_SUB_DEFENSE_BONUS, "settings.GamePropertyNames.superSubDefenseBonus"),
          entry(Constants.AIR_BATTLE_ROUNDS, "settings.GamePropertyNames.airBattleRounds"),
          entry(Constants.SEA_BATTLE_ROUNDS, "settings.GamePropertyNames.seaBattleRounds"),
          entry(Constants.LAND_BATTLE_ROUNDS, "settings.GamePropertyNames.landBattleRounds"),
          entry(
              Constants.SEA_BATTLES_MAY_BE_IGNORED,
              "settings.GamePropertyNames.seaBattlesMayBeIgnored"),
          entry(
              Constants.AIR_BATTLE_ATTACKERS_CAN_RETREAT,
              "settings.GamePropertyNames.airBattleAttackersCanRetreat"),
          entry(
              Constants.AIR_BATTLE_DEFENDERS_CAN_RETREAT,
              "settings.GamePropertyNames.airBattleDefendersCanRetreat"),
          entry(
              Constants.TERRITORIES_ARE_ASSIGNED_RANDOMLY,
              "settings.GamePropertyNames.territoriesAreAssignedRandomly"),
          entry(
              Constants.RETREATING_UNITS_REMAIN_IN_PLACE,
              "settings.GamePropertyNames.retreatingUnitsRemainInPlace"),
          entry(
              Constants.CONTESTED_TERRITORIES_PRODUCE_NO_INCOME,
              "settings.GamePropertyNames.contestedTerritoriesProduceNoIncome"),
          entry(
              Constants.UNITS_CAN_LOAD_IN_HOSTILE_SEA_ZONES,
              "settings.GamePropertyNames.unitsCanLoadInHostileSeaZones"),
          entry(Constants.USE_TRIGGERS, "settings.GamePropertyNames.useTriggers"),
          entry(Constants.USE_POLITICS, "settings.GamePropertyNames.usePolitics"),
          entry(Constants.USE_FUEL_COST, "settings.GamePropertyNames.useFuelCost"),
          entry(Constants.USE_SHIPYARDS, "settings.GamePropertyNames.useShipyards"));

  /** Returns the name to show for a property. A property that only a map knows keeps its name. */
  static String getDisplayName(final String propertyName) {
    final String key = KEYS.get(propertyName);
    if (key != null) {
      return I18n.text(key);
    }
    if (propertyName.endsWith(" bid")) {
      return I18n.text("settings.GamePropertyNames.bid", prefix(propertyName, " bid"));
    }
    if (propertyName.endsWith(" Economic Victory")) {
      return I18n.text(
          "settings.GamePropertyNames.economicVictoryForAlliance",
          prefix(propertyName, " Economic Victory"));
    }
    if (propertyName.endsWith(" Honorable Victory VCs")) {
      return I18n.text(
          "settings.GamePropertyNames.honorableVictoryVcs",
          prefix(propertyName, " Honorable Victory VCs"));
    }
    if (propertyName.endsWith(" Total Victory VCs")) {
      return I18n.text(
          "settings.GamePropertyNames.totalVictoryVcs", prefix(propertyName, " Total Victory VCs"));
    }
    return propertyName;
  }

  private static String prefix(final String propertyName, final String suffix) {
    return propertyName.substring(0, propertyName.length() - suffix.length());
  }
}
