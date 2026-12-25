package games.strategy.triplea.odds.calculator.adapter;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.TerritoryEffect;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.UnitTypeList;
import games.strategy.triplea.Properties;
import games.strategy.triplea.attachments.RulesAttachment;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.attachments.UnitSupportAttachment;
import games.strategy.triplea.delegate.TechTracker;
import games.strategy.triplea.delegate.TerritoryEffectHelper;
import games.strategy.triplea.odds.calculator.context.model.BattleOptions;
import games.strategy.triplea.odds.calculator.context.model.BattleScenario;
import games.strategy.triplea.odds.calculator.context.model.BonusTypeId;
import games.strategy.triplea.odds.calculator.context.model.CargoRule;
import games.strategy.triplea.odds.calculator.context.model.CombatFlag;
import games.strategy.triplea.odds.calculator.context.model.CombatProfile;
import games.strategy.triplea.odds.calculator.context.model.DamageState;
import games.strategy.triplea.odds.calculator.context.model.Dependents;
import games.strategy.triplea.odds.calculator.context.model.Domain;
import games.strategy.triplea.odds.calculator.context.model.Force;
import games.strategy.triplea.odds.calculator.context.model.Key;
import games.strategy.triplea.odds.calculator.context.model.Lifecycle;
import games.strategy.triplea.odds.calculator.context.model.RulesProfile;
import games.strategy.triplea.odds.calculator.context.model.Side;
import games.strategy.triplea.odds.calculator.context.model.SupportCategory;
import games.strategy.triplea.odds.calculator.context.model.SupportRule;
import games.strategy.triplea.odds.calculator.context.model.UnitTypeId;
import games.strategy.triplea.odds.calculator.context.reference.OolCasualtyOrder;
import games.strategy.triplea.odds.calculator.context.reference.ReferenceRetreatPolicy;
import games.strategy.triplea.util.TuvCostsCalculator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.ConcurrentModificationException;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.triplea.java.collections.IntegerMap;
import org.triplea.util.Tuple;

/**
 * The anti-corruption layer, living outside the engine-free calc core — the one seam that imports
 * {@code games.strategy.engine.data.*} (design §9, invariant 4). Bakes a fully self-contained
 * {@link BattleScenario} in, and maps survivor counts back to representative units for the UI out.
 *
 * <p>Everything a downstream rule reads is baked here from GameData: combat stats (with territory
 * effects folded in), the {@code onHit()} damage chain, and the intrinsic combat flags. Nothing in
 * the produced scenario holds a reference back into {@code GameData}.
 */
public class GameDataBattleAdapter {

  /**
   * Bakes a self-contained {@link BattleScenario} without holding any {@code GameData} lock (design
   * §3). The retry-once guards the collection walks: a force or support collection mutating
   * mid-walk surfaces as a {@link ConcurrentModificationException} that a single retry against a
   * now-quiescent read clears; a second failure propagates rather than spinning. Scalar property
   * reads cannot raise a CME, so the guard does not cover them — {@link #bake} snapshots them once
   * up front to keep them out of the long iteration window instead.
   */
  public BattleScenario toScenario(
      final GamePlayer attacker,
      final GamePlayer defender,
      final Territory location,
      final Collection<Unit> attacking,
      final Collection<Unit> defending,
      final Collection<Unit> bombarding,
      final Collection<TerritoryEffect> effects,
      final BattleOptions options) {
    try {
      return bake(attacker, defender, location, attacking, defending, bombarding, effects, options);
    } catch (final ConcurrentModificationException retryable) {
      return bake(attacker, defender, location, attacking, defending, bombarding, effects, options);
    }
  }

  /**
   * The single-pass bake. Combat-fungible units fold into one {@link CombatProfile} bucket
   * (invariant 1); territory {@link TerritoryEffect} bonuses fold into the profile's
   * attack/defense; and {@code whenHitPointsDamagedChangesInto} becomes the {@code onHit()}
   * migration chain (invariant 2).
   *
   * <p>The caller's live force collections are snapshotted up front so every downstream walk
   * iterates a stable copy; the produced scenario holds only immutable collections so N simulator
   * threads can share it.
   */
  private BattleScenario bake(
      final GamePlayer attacker,
      final GamePlayer defender,
      final Territory location,
      final Collection<Unit> attacking,
      final Collection<Unit> defending,
      final Collection<Unit> bombarding,
      final Collection<TerritoryEffect> effects,
      final BattleOptions options) {
    final GameData data = location.getData();
    // Read the scalar game properties once, up front. Unlike the collection walks below, a racing
    // mutation of the HashMap-backed GameProperties would not throw a CME the retry could catch, so
    // snapshotting them here keeps their read out of the long iteration window.
    final int diceSides = data.getDiceSides();
    final boolean lowLuck = Properties.getLowLuck(data.getProperties());
    final RulesProfile rules = rulesProfile(data);
    final List<Unit> attackers = List.copyOf(attacking);
    final List<Unit> defenders = List.copyOf(defending);
    final List<Unit> bombarders = List.copyOf(bombarding);
    final SupportModel support = supportModel(data, attacker, defender);
    final boolean seaBattle = location.isWater();
    final boolean alliedAirIndependent = Properties.getAlliedAirIndependent(data.getProperties());
    final Map<CombatProfile, CombatProfile> attackerReplacements = new HashMap<>();
    final Map<CombatProfile, CombatProfile> defenderReplacements = new HashMap<>();
    return new BattleScenario(
        toForce(
            attackers,
            attacker,
            Side.OFFENSE,
            effects,
            support,
            seaBattle,
            rules.lhtrHeavyBombers(),
            options.amphibious(),
            true,
            alliedAirIndependent,
            attackerReplacements),
        toForce(
            defenders,
            defender,
            Side.DEFENSE,
            effects,
            support,
            seaBattle,
            rules.lhtrHeavyBombers(),
            false,
            false,
            true,
            defenderReplacements),
        seaBattle
            ? new Force(Map.of())
            : toBombardForce(bombarders, effects, support, rules.lhtrHeavyBombers()),
        dependents(attackers, defenders, seaBattle, effects, support, rules.lhtrHeavyBombers()),
        Map.copyOf(attackerReplacements),
        Map.copyOf(defenderReplacements),
        rules,
        support.rules(),
        costs(attacker, defender),
        anyAmphibious(attackers) || options.amphibious(),
        diceSides,
        lowLuck,
        seaBattle
            ? Properties.getSeaBattleRounds(data.getProperties())
            : Properties.getLandBattleRounds(data.getProperties()),
        // keepOneAttackingLandUnit rides in BattleOptions for interface parity but is not threaded
        // into the scenario — the simulator hardcodes it off (a deferred fidelity item).
        new ReferenceRetreatPolicy(
            options.retreatAfterRound(),
            options.retreatAfterXUnitsLeft(),
            options.retreatWhenOnlyAirLeft()),
        // The engine never offers a defender a general retreat, only a sub submerge, so the
        // caller's retreat thresholds are the attacker's alone.
        new ReferenceRetreatPolicy(-1, -1, false),
        casualtyOrder(options.attackerOol(), attackers),
        casualtyOrder(options.defenderOol(), defenders));
  }

  private static OolCasualtyOrder casualtyOrder(
      final List<UnitTypeId> orderOfLosses, final Collection<Unit> units) {
    final Map<UnitTypeId, Integer> unlisted = new HashMap<>();
    if (!orderOfLosses.isEmpty()) {
      units.forEach(
          unit -> unlisted.merge(new UnitTypeId(unit.getType().getName()), 1, Integer::sum));
      orderOfLosses.forEach(type -> unlisted.merge(type, -1, Integer::sum));
    }
    return new OolCasualtyOrder(orderOfLosses, unlisted);
  }

  /**
   * Groups a side's units into merged {@code (profile, ACTIVE)} buckets with summed counts. In a
   * sea battle a side's land units are non-combatant cargo, marked {@code IS_DEPENDENT} so they
   * neither fire nor are targeted and leave only through the carrier cascade — but only when the
   * side actually fields a carrier to tie them to, so a stray land unit with no transport is not
   * left an un-killable dependent.
   *
   * <p>Buckets are ordered by each unit type's last appearance in {@code units}, last first: the
   * casualty order breaks a full tie by taking the first bucket, matching the engine's stable sort
   * and reversal in {@code CasualtyOrderOfLosses}, which takes the last-listed unit first.
   *
   * <p>On the attacking side a combatant {@code player} does not own is marked {@link
   * CombatFlag#ALLIED_ATTACKER}, and also {@link CombatFlag#CANNOT_FIRE} unless {@code
   * alliedAirIndependent}.
   *
   * <p>What the units change into when killed is added to {@code replacements}.
   */
  private static Force toForce(
      final Collection<Unit> units,
      final GamePlayer player,
      final Side side,
      final Collection<TerritoryEffect> effects,
      final SupportModel support,
      final boolean seaBattle,
      final boolean lhtrHeavyBombers,
      final boolean amphibious,
      final boolean attacking,
      final boolean alliedAirIndependent,
      final Map<CombatProfile, CombatProfile> replacements) {
    final boolean hasCarrier = seaBattle && anyCarrier(units);
    final Map<Key, Integer> counts = new LinkedHashMap<>();
    for (final Unit unit : List.copyOf(units).reversed()) {
      final boolean dependent =
          hasCarrier && domainOf(unit.getType().getUnitAttachment()) == Domain.LAND;
      final CombatProfile baked =
          profileFor(
              unit.getType(),
              unit.getOwner(),
              side,
              effects,
              unit.getHits(),
              support,
              dependent,
              lhtrHeavyBombers,
              amphibious || unit.getWasAmphibious());
      final boolean allied =
          attacking
              && !unit.isOwnedBy(player)
              && !baked.flags().contains(CombatFlag.IS_DEPENDENT)
              && !baked.flags().contains(CombatFlag.IS_TRANSPORT);
      final CombatProfile profile =
          allied
              ? withFlags(
                  baked,
                  alliedAirIndependent
                      ? EnumSet.of(CombatFlag.ALLIED_ATTACKER)
                      : EnumSet.of(CombatFlag.ALLIED_ATTACKER, CombatFlag.CANNOT_FIRE))
              : baked;
      final Key key = new Key(profile, Lifecycle.ACTIVE);
      if (counts.merge(key, 1, Integer::sum) == 1) {
        addReplacements(
            replacements, profile, unit.getOwner(), side, effects, support, lhtrHeavyBombers);
      }
    }
    return new Force(counts);
  }

  /**
   * Adds what {@code profile}, or any damaged form of it, changes into when killed: the engine
   * looks up {@code whenHitPointsDamagedChangesInto} at the unit's full hit points ({@code
   * RemoveUnitsHistoryChange}). The new unit has the same owner and is not amphibious. It arrives
   * undamaged, unless the map translates attributes: then it has taken the hits that killed the old
   * one, but keeps a last hit point ({@code UnitUtils#translateAttributesToOtherUnits}). Cargo lost
   * with its transport never changes.
   */
  private static void addReplacements(
      final Map<CombatProfile, CombatProfile> replacements,
      final CombatProfile profile,
      final GamePlayer owner,
      final Side side,
      final Collection<TerritoryEffect> effects,
      final SupportModel support,
      final boolean lhtrHeavyBombers) {
    if (profile.flags().contains(CombatFlag.IS_DEPENDENT)) {
      return;
    }
    final var alliedFlags = EnumSet.of(CombatFlag.ALLIED_ATTACKER, CombatFlag.CANNOT_FIRE);
    alliedFlags.retainAll(profile.flags());
    for (CombatProfile form = profile; form != null; form = form.next()) {
      final UnitAttachment ua =
          owner
              .getData()
              .getUnitTypeList()
              .getUnitTypeOrThrow(form.type().name())
              .getUnitAttachment();
      final Tuple<Boolean, UnitType> change =
          ua.getWhenHitPointsDamagedChangesInto().get(ua.getHitPoints());
      if (change == null || replacements.containsKey(form)) {
        continue;
      }
      final UnitType newType = change.getSecond();
      final int hits =
          change.getFirst()
              ? Math.min(ua.getHitPoints(), newType.getUnitAttachment().getHitPoints() - 1)
              : 0;
      final CombatProfile replacement =
          withFlags(
              profileFor(
                  newType, owner, side, effects, hits, support, false, lhtrHeavyBombers, false),
              alliedFlags);
      replacements.put(form, replacement);
      addReplacements(replacements, replacement, owner, side, effects, support, lhtrHeavyBombers);
    }
  }

  /**
   * The shore-bombarding ships, each baked to fire at its bombard strength ({@code
   * UnitAttachment#getBombard}, which falls back to attack) plus the territory bonus, mirroring
   * {@code BombardmentCombatValue}. Bombard happens only in a land battle, so the caller passes an
   * empty force for a sea battle.
   */
  private static Force toBombardForce(
      final Collection<Unit> units,
      final Collection<TerritoryEffect> effects,
      final SupportModel support,
      final boolean lhtrHeavyBombers) {
    final Map<Key, Integer> counts = new LinkedHashMap<>();
    for (final Unit unit : units) {
      final CombatProfile base =
          profileFor(
              unit.getType(),
              unit.getOwner(),
              Side.OFFENSE,
              effects,
              unit.getHits(),
              support,
              false,
              lhtrHeavyBombers,
              false);
      final int bombard =
          unit.getType().getUnitAttachment().getBombard()
              + TerritoryEffectHelper.getTerritoryCombatBonus(unit.getType(), effects, false);
      final CombatProfile profile =
          new CombatProfile(
              base.type(),
              bombard,
              base.defense(),
              base.rolls(),
              base.maxRoundsAa(),
              base.maxAaAttacks(),
              base.hitPoints(),
              base.domain(),
              base.damage(),
              base.gives(),
              base.receives(),
              base.flags(),
              base.next());
      counts.merge(new Key(profile, Lifecycle.ACTIVE), 1, Integer::sum);
    }
    return new Force(Map.copyOf(counts));
  }

  /** The same profile, and every damaged successor, with {@code added} flags set. */
  private static CombatProfile withFlags(
      final CombatProfile profile, final EnumSet<CombatFlag> added) {
    final var flags = EnumSet.copyOf(profile.flags());
    flags.addAll(added);
    return new CombatProfile(
        profile.type(),
        profile.attack(),
        profile.defense(),
        profile.rolls(),
        profile.maxRoundsAa(),
        profile.maxAaAttacks(),
        profile.hitPoints(),
        profile.domain(),
        profile.damage(),
        profile.gives(),
        profile.receives(),
        flags,
        profile.next() == null ? null : withFlags(profile.next(), added));
  }

  private static boolean anyCarrier(final Collection<Unit> units) {
    return units.stream().anyMatch(unit -> isSeaCarrier(unit.getType().getUnitAttachment()));
  }

  /**
   * A ship that carries land units. An air transport's capacity (a v3 bomber's, for paratroopers)
   * carries nothing in a sea battle, so it never takes cargo down with it.
   */
  private static boolean isSeaCarrier(final UnitAttachment ua) {
    return ua.isSea() && ua.getTransportCapacity() > 0;
  }

  /**
   * Builds the {@link CombatProfile} for a unit type at a given cumulative damage level, recursing
   * along {@code whenHitPointsDamagedChangesInto} to produce the {@code onHit()} chain.
   *
   * <p>{@code hitPoints} counts down remaining hits (max HP minus hits taken); a profile with one
   * remaining HP has no successor and dies on its next hit. The damage total drives the countdown,
   * not the successor type's own HP: when the next hit crosses a {@code
   * whenHitPointsDamagedChangesInto} threshold the unit takes on that type's stats but keeps its
   * cumulative hit count, since the engine copies damage across the transform ({@code
   * TransformDamagedUnitsHistoryChange} keys the map on the unit's hit count and {@code
   * UnitUtils#translateAttributesToOtherUnits} carries the hits over).
   */
  private static CombatProfile profileFor(
      final UnitType type,
      final GamePlayer owner,
      final Side side,
      final Collection<TerritoryEffect> effects,
      final int hits,
      final SupportModel support,
      final boolean dependent,
      final boolean lhtrHeavyBombers,
      final boolean amphibious) {
    final UnitAttachment ua = type.getUnitAttachment();
    final int remaining = ua.getHitPoints() - hits;
    // AA fire draws from a stat family disjoint from normal combat: offensive AA from
    // 'getOffensiveAttackAa', defensive AA from 'getAttackAa', dice from 'getMaxAaAttacks' — never
    // the 'getAttack'/'getAttackRolls' family a pure gun would read as near-zero. Both AA strength
    // getters already fold the tech bonus and clamp to the AA die-sides, and no AA territory-combat
    // bonus exists, so the normal territory bonus is omitted. Standard AA leaves *AaMaxDieSides at
    // the game diceSides the single-scalar roller divides by, so strength/diceSides matches the
    // engine's probability; a map-set denominator that divides diceSides is rescaled to it, and one
    // that does not stays an unrepresentable, deferred gap.
    // A unit is modeled as an anti-air gun only when its combat AA can reach an air unit, since the
    // AA phase fires exclusively at air. A combat-AA unit whose targetsAa names no air type keeps
    // its ordinary combat profile and fires through the normal first-strike and main phases — a TWW
    // Substrike submarine, whose "AA" strikes enemy destroyers, is a first-strike combatant first.
    // Its destroyer-targeting AA is a deferred gap: the AA phase has no sea-target mode, so that
    // strike is unmodeled (unobserved in survivors — the engine does not clear the destroyer before
    // the sub trades with it in general combat).
    final boolean firstTurnLimited =
        side == Side.DEFENSE
            && RulesAttachment.isFirstTurnLimitedRoll(owner, type.getData().getSequence());
    final boolean aa = isAntiAirGun(ua, type.getData().getUnitTypeList());
    final int attack =
        aa
            ? scaleToGameDice(
                ua.getOffensiveAttackAa(owner),
                ua.getOffensiveAttackAaMaxDieSides(),
                type.getData().getDiceSides())
            : ua.getAttack(owner)
                + (amphibious ? ua.getIsMarine() : 0)
                + TerritoryEffectHelper.getTerritoryCombatBonus(type, effects, false);
    final int defense =
        aa
            ? scaleToGameDice(
                ua.getAttackAa(owner), ua.getAttackAaMaxDieSides(), type.getData().getDiceSides())
            : (firstTurnLimited ? Math.min(1, ua.getDefense(owner)) : ua.getDefense(owner))
                + TerritoryEffectHelper.getTerritoryCombatBonus(type, effects, true);
    // 'maxAaAttacks' defaults to -1 (infinite), not a representable static die count, so both -1
    // and
    // 0 collapse to 1; a map-set finite value (eg 3) is preserved.
    final int rolls =
        aa
            ? Math.max(1, ua.getMaxAaAttacks())
            : side == Side.OFFENSE ? ua.getAttackRolls(owner) : ua.getDefenseRolls(owner);
    return new CombatProfile(
        new UnitTypeId(type.getName()),
        attack,
        defense,
        rolls,
        // AA fires only through 'maxRoundsAa' (default 1 = round 1 only); -1 for non-AA units,
        // which
        // the resolver never reads. Gates the temporal AA re-fire the engine bounds per round.
        aa ? ua.getMaxRoundsAa() : -1,
        // Raw per-gun AA dice cap (-1 = infinite); the per-round cap against the live air count is
        // applied at fire time. Static per unit-type so identical guns still merge; non-AA units
        // bake
        // a constant -1, matching maxRoundsAa so no fungible profiles split on this merge-key
        // field.
        aa ? ua.getMaxAaAttacks() : -1,
        remaining,
        domainOf(ua),
        new DamageState(hits),
        Set.copyOf(support.gives().getOrDefault(type.getName(), Set.of())),
        support.receivedBy(type, firstTurnLimited),
        flagsOf(ua, side, aa, dependent, lhtrHeavyBombers, nonCombatant(type, owner, side)),
        successor(
            type,
            owner,
            side,
            effects,
            hits,
            remaining,
            support,
            dependent,
            lhtrHeavyBombers,
            amphibious));
  }

  /**
   * Re-expresses an AA strength rolled on a {@code aaSides}-sided die as the equal-probability
   * strength on the game's {@code gameSides}-sided die the single-scalar roller divides by (a 1 on
   * a d6 is a 2 on a d12). Only an exact rescale is applied; a non-dividing denominator is left
   * as-is.
   */
  private static int scaleToGameDice(final int strength, final int aaSides, final int gameSides) {
    return aaSides > 0 && aaSides < gameSides && gameSides % aaSides == 0
        ? strength * (gameSides / aaSides)
        : strength;
  }

  private static CombatProfile successor(
      final UnitType type,
      final GamePlayer owner,
      final Side side,
      final Collection<TerritoryEffect> effects,
      final int hits,
      final int remaining,
      final SupportModel support,
      final boolean dependent,
      final boolean lhtrHeavyBombers,
      final boolean amphibious) {
    if (remaining <= 1) {
      return null;
    }
    final int nextHits = hits + 1;
    final Map<Integer, Tuple<Boolean, UnitType>> changesInto =
        type.getUnitAttachment().getWhenHitPointsDamagedChangesInto();
    // Damage carries across a transform, so the successor keeps the cumulative hit count and only
    // its type and stats change.
    final UnitType nextType =
        changesInto.containsKey(nextHits) ? changesInto.get(nextHits).getSecond() : type;
    return profileFor(
        nextType, owner, side, effects, nextHits, support, dependent, lhtrHeavyBombers, amphibious);
  }

  private static Domain domainOf(final UnitAttachment ua) {
    if (ua.isSea()) {
      return Domain.SEA;
    }
    if (ua.isAir()) {
      return Domain.AIR;
    }
    return Domain.LAND;
  }

  /**
   * Whether a combat-AA unit belongs in the AA phase, which fires only at air. True when the unit
   * is {@code isAaForCombatOnly} and its {@code targetsAa} reaches at least one air unit type; an
   * unset {@code targetsAa} defaults to all air, so a stock gun stays AA. A combat-AA unit aimed
   * solely at non-air targets is a combatant whose AA the air-only phase cannot represent. A unit
   * that targets both air and non-air types still bakes as AA — any air target qualifies — and
   * drops its non-air strike as the same deferred gap.
   */
  private static boolean isAntiAirGun(final UnitAttachment ua, final UnitTypeList unitTypeList) {
    return ua.isAaForCombatOnly()
        && ua.getTargetsAa(unitTypeList).stream()
            .anyMatch(target -> target.getUnitAttachment().isAir());
  }

  /**
   * The intrinsic combat abilities baked from GameData, never string-matched in the core. {@code
   * CAN_SUBMERGE} tracks {@code canEvade} — the eligibility to submerge; whether it may actually do
   * so is relational (a blocking enemy destroyer) and computed downstream. {@code
   * CANNOT_BE_TARGETED_BY_ALL} tracks {@code canNotBeTargetedBy} separately: a Revised sub evades
   * but is still air-targetable, so air-immunity and the submerge-vs-air trigger cannot ride on
   * {@code canEvade} — see {@code AirVsNonSubsStep#airWillMissSubs} and {@code
   * DummyPlayer#retreatQuery}.
   */
  private static EnumSet<CombatFlag> flagsOf(
      final UnitAttachment ua,
      final Side side,
      final boolean antiAir,
      final boolean dependent,
      final boolean lhtrHeavyBombers,
      final boolean nonCombatant) {
    final var flags = EnumSet.noneOf(CombatFlag.class);
    if (ua.getIsFirstStrike()) {
      flags.add(CombatFlag.FIRST_STRIKE);
    }
    if (antiAir) {
      flags.add(CombatFlag.IS_AA);
    }
    // LHTR heavy bombers make a multi-roll unit take its best die, so the flag rides the map
    // property as well as the unit's own attribute — mirroring
    // MainOffenseCombatValue#chooseBestRoll.
    // Only AA fire is exempt: AaOffenseCombatValue and AaDefenseCombatValue force chooseBestRoll
    // off, while MainOffenseCombatValue and MainDefenseCombatValue honor it regardless of
    // isAaForCombatOnly. The exemption therefore keys on 'antiAir' (the air-reaching AA gate), not
    // isAaForCombatOnly: a combat-AA unit whose targetsAa names no air type is baked as an ordinary
    // combatant firing through the main phase, so it honors chooseBestRoll like the engine does.
    if ((lhtrHeavyBombers || ua.getChooseBestRoll()) && !antiAir) {
      flags.add(CombatFlag.CHOOSE_BEST_ROLL);
    }
    if (ua.getCanEvade()) {
      flags.add(CombatFlag.CAN_SUBMERGE);
    }
    if (!ua.getCanNotBeTargetedBy().isEmpty()) {
      flags.add(CombatFlag.CANNOT_BE_TARGETED_BY_ALL);
    }
    if (ua.isDestroyer()) {
      flags.add(CombatFlag.IS_DESTROYER);
    }
    // Mirrors Matches.unitIsSeaTransportButNotCombatSeaTransport: transportCapacity != -1 (a
    // carrier
    // uses carrierCapacity and stays at -1) and not a combat transport, which fights and so is
    // never
    // the protected casualty class. Distinct from the anyCarrier '> 0' cargo-cascade predicate.
    if (ua.getTransportCapacity() != -1 && ua.isSea() && !ua.isCombatTransport()) {
      flags.add(CombatFlag.IS_TRANSPORT);
    }
    if (dependent) {
      flags.add(CombatFlag.IS_DEPENDENT);
    }
    // Mirrors Matches.unitIsInfrastructure: a side that is all infrastructure is no battle, so the
    // simulator skips it before any AA fires (isAA sets isInfrastructure, so a stock AA gun carries
    // both).
    if (ua.isInfrastructure()) {
      flags.add(CombatFlag.IS_INFRASTRUCTURE);
    }
    if (nonCombatant) {
      flags.add(CombatFlag.NON_COMBATANT);
    }
    if (side == Side.OFFENSE ? ua.getIsSuicideOnAttack() : ua.getIsSuicideOnDefense()) {
      flags.add(CombatFlag.SUICIDE);
    }
    return flags;
  }

  /**
   * Mirrors the infrastructure half of {@code Matches.unitTypeCanBeInBattle}: infrastructure stays
   * in the battle only while it has attack (offense) or defense (defense), gives any support, or
   * can still fire AA. The AA clause is round-dependent, so it is left to the simulator; this bakes
   * the static part. The engine's "can be hit by enemy AA" clause is not modeled — no stock map
   * fields air infrastructure.
   */
  private static boolean nonCombatant(
      final UnitType type, final GamePlayer player, final Side side) {
    final UnitAttachment ua = type.getUnitAttachment();
    if (!ua.isInfrastructure()) {
      return false;
    }
    final int strength = side == Side.OFFENSE ? ua.getAttack(player) : ua.getDefense(player);
    return strength <= 0 && UnitSupportAttachment.get(type).isEmpty();
  }

  private static boolean anyAmphibious(final Collection<Unit> attacking) {
    return attacking.stream().anyMatch(Unit::getWasAmphibious);
  }

  /**
   * The cargo cascade for a sea battle: each side's transports become {@link CargoRule}s keyed by
   * the transport's own {@link CombatProfile}, so a sunk transport sheds the land units it carried.
   * A land battle carries no sea cargo, so it gets an empty map.
   *
   * <p>Compact loading: capacity is a transport's full load, and a side's land cargo is one pool
   * the greedy cascade empties transport-load by transport-load — early transport losses take a
   * full load rather than one unit spread across the fleet.
   *
   * <p>Every land type on the side is cargo, weighted by its transport cost against the transport's
   * capacity, so a mixed load sinks together. Rules key on undamaged transport profiles; per-unit
   * cargo linkage and damaged transports are unmodeled.
   */
  private static Dependents dependents(
      final Collection<Unit> attacking,
      final Collection<Unit> defending,
      final boolean seaBattle,
      final Collection<TerritoryEffect> effects,
      final SupportModel support,
      final boolean lhtrHeavyBombers) {
    if (!seaBattle) {
      return new Dependents(Map.of());
    }
    final Map<CombatProfile, CargoRule> rules = new LinkedHashMap<>();
    addCarrierRules(rules, attacking, Side.OFFENSE, effects, support, lhtrHeavyBombers);
    addCarrierRules(rules, defending, Side.DEFENSE, effects, support, lhtrHeavyBombers);
    return new Dependents(Map.copyOf(rules));
  }

  private static void addCarrierRules(
      final Map<CombatProfile, CargoRule> rules,
      final Collection<Unit> units,
      final Side side,
      final Collection<TerritoryEffect> effects,
      final SupportModel support,
      final boolean lhtrHeavyBombers) {
    final Map<UnitTypeId, Integer> cargoCost = new LinkedHashMap<>();
    for (final Unit unit : units) {
      final UnitAttachment ua = unit.getType().getUnitAttachment();
      if (domainOf(ua) == Domain.LAND) {
        cargoCost.putIfAbsent(
            new UnitTypeId(unit.getType().getName()), Math.max(1, ua.getTransportCost()));
      }
    }
    if (cargoCost.isEmpty()) {
      return;
    }
    for (final Unit unit : units) {
      final UnitAttachment ua = unit.getType().getUnitAttachment();
      if (isSeaCarrier(ua)) {
        final CombatProfile carrier =
            profileFor(
                unit.getType(),
                unit.getOwner(),
                side,
                effects,
                0,
                support,
                false,
                lhtrHeavyBombers,
                false);
        rules.put(carrier, new CargoRule(Map.copyOf(cargoCost), ua.getTransportCapacity()));
      }
    }
  }

  /**
   * Bakes the map's strength/roll support into the calc's {@link SupportRule} model plus the
   * per-unit-type give/receive categories the resolver keys on. Each {@link UnitSupportAttachment}
   * becomes one rule per battle side it applies to, gated to the side whose owner ({@code attacker}
   * or {@code defender}) the attachment lists — mirroring the engine's {@code SupportCalculator}
   * owner match. An {@code enemy} (debuff) attachment emits on the <em>opposite</em> side from the
   * giver, since the engine builds its enemy pool with {@code side.getOpposite()} and the
   * supporters come from the other force.
   *
   * <p>A unit carries every support category it gives or receives, and each rule records its {@code
   * bonusType}/{@code count} so the resolver caps a recipient's stacked support the way the engine
   * does. A single attachment that is both a strength and a roll support emits one rule for each,
   * mirroring the engine filtering its one {@code SupportCalculator} into independent strength and
   * roll pools. Deliberately unmodeled: allied support beyond the two calc players (including their
   * Improved-Artillery tech), and AA support ({@code aaStrength}/{@code aaRoll}): an attachment
   * flagged only for AA emits no rule here, so AA guns fire at their unsupported strength. Only a
   * few maps use it (eg warcraft_war_heroes, 1888a); modeling it needs an AA-phase support
   * partition in the core.
   */
  private static SupportModel supportModel(
      final GameData data, final GamePlayer attacker, final GamePlayer defender) {
    final List<SupportRule> rules = new ArrayList<>();
    final Map<String, Set<SupportCategory>> gives = new LinkedHashMap<>();
    final Map<String, Set<SupportCategory>> receives = new LinkedHashMap<>();
    for (final UnitSupportAttachment attachment :
        Set.copyOf(data.getUnitTypeList().getSupportRules())) {
      final UnitType giver = (UnitType) attachment.getAttachedTo();
      final SupportCategory category =
          new SupportCategory("support:" + giver.getName() + "/" + attachment.getName());
      if (attachment.getAllied()) {
        if (attachment.getOffence() && attachment.getPlayers().contains(attacker)) {
          addRules(rules, attachment, category, Side.OFFENSE, false, attacker);
          register(gives, receives, giver, attachment, category);
        }
        if (attachment.getDefence() && attachment.getPlayers().contains(defender)) {
          addRules(rules, attachment, category, Side.DEFENSE, false, defender);
          register(gives, receives, giver, attachment, category);
        }
      }
      if (attachment.getEnemy()) {
        // An attacking giver debuffs the defender, so the rule fires when the defender is the
        // evaluated side (and vice versa) — the engine's side.getOpposite() for the enemy pool.
        if (attachment.getOffence() && attachment.getPlayers().contains(attacker)) {
          addRules(rules, attachment, category, Side.DEFENSE, true, attacker);
          register(gives, receives, giver, attachment, category);
        }
        if (attachment.getDefence() && attachment.getPlayers().contains(defender)) {
          addRules(rules, attachment, category, Side.OFFENSE, true, defender);
          register(gives, receives, giver, attachment, category);
        }
      }
    }
    return new SupportModel(List.copyOf(rules), gives, receives);
  }

  /**
   * Emits a rule for each firing partition the attachment feeds: a strength rule when it is a
   * strength support and a roll rule when it is a roll support. An attachment that is both (dice
   * {@code "roll:strength"}) emits both — the engine builds one {@code SupportCalculator} and
   * filters it by {@code getStrength()} and {@code getRoll()} into two pools with independent caps,
   * so filing the rule into a single partition would silently drop the other half.
   */
  private static void addRules(
      final List<SupportRule> rules,
      final UnitSupportAttachment attachment,
      final SupportCategory category,
      final Side side,
      final boolean fromEnemy,
      final GamePlayer giverOwner) {
    if (attachment.getStrength()) {
      rules.add(supportRule(attachment, category, true, side, fromEnemy, giverOwner));
    }
    if (attachment.getRoll()) {
      rules.add(supportRule(attachment, category, false, side, fromEnemy, giverOwner));
    }
  }

  private static SupportRule supportRule(
      final UnitSupportAttachment attachment,
      final SupportCategory category,
      final boolean appliesToStrength,
      final Side side,
      final boolean fromEnemy,
      final GamePlayer giverOwner) {
    // Improved Artillery Support doubles how many recipients each giver supports, as the engine's
    // SupportCalculator does per giver owner. Only the two calc players' tech is read.
    final int usesPerGiver =
        attachment.getNumber()
            * (attachment.getImpArtTech() && TechTracker.hasImprovedArtillerySupport(giverOwner)
                ? 2
                : 1);
    final UnitSupportAttachment.BonusType bonusType = attachment.getBonusType();
    // firstRoundOnly is always false: the engine's support model has no first-round-only flag. A
    // missing bonusType (the engine would reject it) is treated as its own uncappable-but-single
    // group: a distinct name so it never shares a cap, count 1 as the standard-support default.
    return new SupportRule(
        category,
        category,
        attachment.getBonus(),
        appliesToStrength,
        usesPerGiver,
        side,
        false,
        new BonusTypeId(bonusType != null ? bonusType.getName() : category.name()),
        bonusType != null ? bonusType.getCount() : 1,
        attachment.getUnitType().size(),
        fromEnemy);
  }

  /**
   * Adds the giver's emitted category and each receiver type's consumed one to its category set.
   */
  private static void register(
      final Map<String, Set<SupportCategory>> gives,
      final Map<String, Set<SupportCategory>> receives,
      final UnitType giver,
      final UnitSupportAttachment attachment,
      final SupportCategory category) {
    gives.computeIfAbsent(giver.getName(), name -> new LinkedHashSet<>()).add(category);
    for (final UnitType receiver : attachment.getUnitType()) {
      receives.computeIfAbsent(receiver.getName(), name -> new LinkedHashSet<>()).add(category);
    }
  }

  /** The baked support: the rules plus the per-unit-type give/receive categories they key on. */
  private record SupportModel(
      List<SupportRule> rules,
      Map<String, Set<SupportCategory>> gives,
      Map<String, Set<SupportCategory>> receives) {

    /** What a unit type receives; a first-turn-limited defender gets no friendly strength. */
    Set<SupportCategory> receivedBy(final UnitType type, final boolean firstTurnLimited) {
      final Set<SupportCategory> received =
          new LinkedHashSet<>(receives.getOrDefault(type.getName(), Set.of()));
      if (firstTurnLimited) {
        received.removeIf(
            category ->
                rules.stream()
                    .filter(rule -> rule.side() == Side.DEFENSE && rule.to().equals(category))
                    .allMatch(rule -> rule.appliesToStrength() && !rule.fromEnemy()));
      }
      return Set.copyOf(received);
    }
  }

  private static RulesProfile rulesProfile(final GameData data) {
    final var properties = data.getProperties();
    return new RulesProfile(
        Properties.getWW2V2(properties),
        Properties.getDefendingSubsSneakAttack(properties),
        Properties.getTransportCasualtiesRestricted(properties),
        Properties.getSubmersibleSubs(properties),
        Properties.getSubmarinesDefendingMaySubmergeOrRetreat(properties),
        Properties.getLhtrHeavyBombers(properties),
        Properties.getNavalBombardCasualtiesReturnFire(properties),
        Properties.getLowLuckAaOnly(properties),
        Properties.getChooseAaCasualties(properties));
  }

  /** Per-unit-type PU cost for caller-side TUV, merged across both players' cost schedules. */
  private static Map<UnitTypeId, Integer> costs(
      final GamePlayer attacker, final GamePlayer defender) {
    final TuvCostsCalculator calculator = new TuvCostsCalculator();
    final Map<UnitTypeId, Integer> cost = new LinkedHashMap<>();
    addCosts(cost, calculator.getCostsForTuv(attacker));
    addCosts(cost, calculator.getCostsForTuv(defender));
    return Map.copyOf(cost);
  }

  private static void addCosts(
      final Map<UnitTypeId, Integer> cost, final IntegerMap<UnitType> schedule) {
    for (final UnitType type : schedule.keySet()) {
      cost.putIfAbsent(new UnitTypeId(type.getName()), schedule.getInt(type));
    }
  }
}
