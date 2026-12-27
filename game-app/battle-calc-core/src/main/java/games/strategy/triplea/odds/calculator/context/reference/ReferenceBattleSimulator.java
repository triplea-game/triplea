package games.strategy.triplea.odds.calculator.context.reference;

import games.strategy.triplea.odds.calculator.context.model.AntiAir;
import games.strategy.triplea.odds.calculator.context.model.BattleResult;
import games.strategy.triplea.odds.calculator.context.model.BattleRound;
import games.strategy.triplea.odds.calculator.context.model.BattleScenario;
import games.strategy.triplea.odds.calculator.context.model.BattleView;
import games.strategy.triplea.odds.calculator.context.model.CombatFlag;
import games.strategy.triplea.odds.calculator.context.model.CombatProfile;
import games.strategy.triplea.odds.calculator.context.model.Constraints;
import games.strategy.triplea.odds.calculator.context.model.Dependents;
import games.strategy.triplea.odds.calculator.context.model.Domain;
import games.strategy.triplea.odds.calculator.context.model.FireContext;
import games.strategy.triplea.odds.calculator.context.model.FiringMode;
import games.strategy.triplea.odds.calculator.context.model.Force;
import games.strategy.triplea.odds.calculator.context.model.Key;
import games.strategy.triplea.odds.calculator.context.model.Lifecycle;
import games.strategy.triplea.odds.calculator.context.model.Outcome;
import games.strategy.triplea.odds.calculator.context.model.Phase;
import games.strategy.triplea.odds.calculator.context.model.ProfileStats;
import games.strategy.triplea.odds.calculator.context.model.RetreatCheckpoint;
import games.strategy.triplea.odds.calculator.context.model.RollGroup;
import games.strategy.triplea.odds.calculator.context.model.RulesProfile;
import games.strategy.triplea.odds.calculator.context.model.Side;
import games.strategy.triplea.odds.calculator.context.model.SimulationResults;
import games.strategy.triplea.odds.calculator.context.model.SupportRule;
import games.strategy.triplea.odds.calculator.context.model.TargetFilter;
import games.strategy.triplea.odds.calculator.context.seam.BattleSimulator;
import games.strategy.triplea.odds.calculator.context.seam.CasualtyAllocator;
import games.strategy.triplea.odds.calculator.context.seam.CasualtyOrder;
import games.strategy.triplea.odds.calculator.context.seam.CombatRelations;
import games.strategy.triplea.odds.calculator.context.seam.HitRoller;
import games.strategy.triplea.odds.calculator.context.seam.RandomSource;
import games.strategy.triplea.odds.calculator.context.seam.RetreatPolicy;
import games.strategy.triplea.odds.calculator.context.seam.RollGroupResolver;
import games.strategy.triplea.odds.calculator.context.seam.SupportResolver;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The reference per-round battle pipeline (design §5): composes the reference resolver, roller,
 * allocator, and retreat/relations seams into the Monte-Carlo loop the vectorized simulator will
 * later replace behind the same {@link BattleSimulator} seam. Stays {@code GameData}-free — the
 * adapter bakes every rule into the scenario, so nothing here reaches back into the engine.
 *
 * <p>{@code plan} is per-firing-side: each round plans the attackers and the defenders separately,
 * then interleaves their groups into one true firing sequence (AA, then first strike, then main).
 * Each phase is a simultaneous exchange rolled off a frozen snapshot: first strike off the
 * round-start plan, main off a re-plan taken after first-strike casualties — so both sides fire
 * from a shared exchange-start view while casualties land on the live working map as they are
 * dealt.
 */
public class ReferenceBattleSimulator implements BattleSimulator {

  // A legitimate battle converges in a handful of rounds; the cap only bounds a pathological
  // scenario where neither side can eliminate the other (eg forces that can never target one
  // another) so a run cannot spin forever. Reaching it ends the round loop as a stalemate.
  private static final int MAX_ROUNDS = 100;

  private final RollGroupResolver resolver;
  private final SupportResolver supportResolver;
  private final HitRoller roller;
  private final CasualtyAllocator allocator;
  private final CombatRelations relations;

  public ReferenceBattleSimulator() {
    this(new DiceHitRoller());
  }

  /**
   * Runs the fixed reference pipeline against the given roller — the seam where dice vs low-luck vs
   * a batched-vector impl diverge — so the hit-rolling strategy can be swapped without disturbing
   * resolver, allocator, or retreat wiring.
   */
  public ReferenceBattleSimulator(final HitRoller roller) {
    this.relations = new ReferenceCombatRelations();
    this.supportResolver = new ReferenceSupportResolver();
    this.resolver = new ReferenceRollGroupResolver(supportResolver, relations);
    this.roller = roller;
    this.allocator = new ReferenceCasualtyAllocator();
  }

  @Override
  public SimulationResults simulate(
      final BattleScenario scenario, final int runCount, final RandomSource rng) {
    final ProfileStats stats = new ProfileStats(costByProfile(scenario));
    final List<BattleResult> results = new ArrayList<>(runCount);
    for (int run = 0; run < runCount; run++) {
      results.add(runOnce(scenario, stats, rng));
    }
    return new SimulationResults(results);
  }

  /**
   * One Monte-Carlo battle: rounds until a side is gone, a side withdraws, neither side can hurt
   * the other, or the cap is hit.
   */
  private BattleResult runOnce(
      final BattleScenario scenario, final ProfileStats stats, final RandomSource rng) {
    final Map<Key, Integer> attackers = new LinkedHashMap<>(scenario.attackers().counts());
    final Map<Key, Integer> defenders = new LinkedHashMap<>(scenario.defenders().counts());
    // No-battle short-circuit (engine MustFightBattle.fight): a side whose units are all
    // infrastructure cannot be taken as a combat casualty, so the engine skips the battle entirely
    // — no AA fires — and the other side takes the territory untouched. The engine tests the
    // attacker first, so an all-infrastructure attacker resolves as a defender win even against an
    // all-infrastructure defender.
    if (allInfrastructure(attackers)) {
      return noBattle(Map.of(), defenders, Outcome.DEFENDER_WINS);
    }
    if (allInfrastructure(defenders)) {
      return noBattle(attackers, defenders, Outcome.ATTACKER_WINS);
    }
    int round = 0;
    boolean ended = false;
    while (round < MAX_ROUNDS
        && activeCount(attackers) > 0
        && activeCount(defenders) > 0
        && !ended) {
      round++;
      ended = fightRound(scenario, attackers, defenders, round, stats, rng);
      // Reconcile: the working map is the next round's force — DEAD buckets drop, ACTIVE and
      // WITHDRAWN survive; support and stats re-evaluate next round off the reduced force.
      dropDead(attackers);
      dropDead(defenders);
    }
    final Outcome outcome = outcome(attackers, defenders);
    dropLostInfrastructure(outcome, attackers, defenders);
    attackers
        .keySet()
        .removeIf(
            key ->
                key.state() == Lifecycle.ACTIVE
                    && key.profile().flags().contains(CombatFlag.ALLIED_ATTACKER));
    return new BattleResult(
        new Force(new LinkedHashMap<>(attackers)),
        new Force(new LinkedHashMap<>(defenders)),
        round,
        outcome);
  }

  /**
   * Runs one round's firing sequence across both sides, returning whether the battle ended early: a
   * stalemate or either side withdrawing.
   *
   * <p>Each combat phase is a simultaneous exchange read off a snapshot taken at that phase's
   * start: AA and first strike fire off the round-start plan (nothing sea has died yet, so a first
   * striker the opposing first strike kills still gets its shot), then main combat is
   * <em>re-planned</em> from the post-first-strike working map so a unit killed in first strike
   * drops out and a unit damaged in first strike fires at its migrated profile. First-strike
   * negation is stable across the re-plan: a destroyer can die in neither AA (air only) nor first
   * strike (an un-negated sub implies the enemy fields no destroyer), so no group changes phase
   * mid-round.
   */
  private boolean fightRound(
      final BattleScenario scenario,
      final Map<Key, Integer> attackers,
      final Map<Key, Integer> defenders,
      final int round,
      final ProfileStats stats,
      final RandomSource rng) {
    final List<FireStep> aa = new ArrayList<>();
    final List<FireStep> firstStrike = new ArrayList<>();
    collectPhases(
        plan(scenario, Side.OFFENSE, attackers, defenders, round),
        true,
        EnumSet.of(Phase.AA, Phase.FIRST_STRIKE),
        aa,
        firstStrike);
    collectPhases(
        plan(scenario, Side.DEFENSE, defenders, attackers, round),
        false,
        EnumSet.of(Phase.AA, Phase.FIRST_STRIKE),
        aa,
        firstStrike);

    for (final FireStep step : aa) {
      fire(step, scenario, attackers, defenders, round, stats, rng);
    }
    replaceKilled(scenario, attackers, defenders);
    // Bombard rolls in round 1 after AA. Its casualties are removed at once, unless the rules let
    // them return fire, in which case they land only after main combat is planned, as the pinned
    // sub phase's do.
    final Volley bombard = round == 1 ? rollBombard(scenario, defenders, rng) : null;
    if (bombard != null && !scenario.rules().navalBombardCasualtiesReturnFire()) {
      applyBombard(bombard, scenario, attackers, defenders, stats);
      replaceKilled(scenario, attackers, defenders);
    }
    // Engine RemoveNonCombatants runs after AA, before first strike: idle infrastructure leaves the
    // battle so no later fire can land on it.
    removeNonCombatants(attackers, round);
    removeNonCombatants(defenders, round);
    // The submerge query comes before first strike (engine SUB_*_RETREAT_BEFORE_BATTLE); it only
    // ever dives subs facing nothing but air, which have no target in first strike anyway. Where
    // the engine asks after the round instead, the round-end stalemate check comes first and ends
    // any battle this could dive in. Gated relationally by CombatRelations, not by the retreat
    // preference alone; ACTIVE -> WITHDRAWN so no fire can touch them.
    submerge(
        Side.OFFENSE, scenario.attackerRetreat(), attackers, defenders, scenario.rules(), round);
    submerge(
        Side.DEFENSE, scenario.defenderRetreat(), defenders, attackers, scenario.rules(), round);
    submergeEvadersFacingOnlyAir(attackers, defenders);
    // A DEFERRED first strike (a WW2V2 destroyer-pinned sub) rolls now, beside the sneak attack,
    // but its victims are not cleared before main combat: they fire back first.
    final Map<FireStep, Integer> pinnedHits = new LinkedHashMap<>();
    for (final FireStep step : firstStrike) {
      if (step.group().firingMode() == FiringMode.DEFERRED) {
        pinnedHits.put(step, roll(step, scenario, attackers, defenders, round, rng));
      } else {
        fire(step, scenario, attackers, defenders, round, stats, rng);
      }
    }
    // Engine RemoveFirstStrikeSuicide, and RemoveGeneralSuicide after main combat.
    removeSuicideUnits(attackers, true, scenario.dependents());
    removeSuicideUnits(defenders, true, scenario.dependents());

    // Re-plan main off the post-first-strike forces: the fresh evaluated vectors are the shared
    // exchange-start snapshot both sides' main groups roll from, now free of first-strike
    // casualties.
    replaceKilled(scenario, attackers, defenders);
    final List<FireStep> main = new ArrayList<>();
    collectPhases(
        plan(scenario, Side.OFFENSE, notYetFired(attackers, true, firstStrike), defenders, round),
        true,
        EnumSet.of(Phase.GENERAL),
        main);
    collectPhases(
        plan(scenario, Side.DEFENSE, notYetFired(defenders, false, firstStrike), attackers, round),
        false,
        EnumSet.of(Phase.GENERAL),
        main);
    if (bombard != null && scenario.rules().navalBombardCasualtiesReturnFire()) {
      applyBombard(bombard, scenario, attackers, defenders, stats);
    }
    pinnedHits.forEach(
        (step, hits) ->
            applyHits(
                hits,
                step.offense(),
                step.group().target(),
                step.group().firingMode(),
                scenario,
                attackers,
                defenders,
                round,
                stats));
    for (final FireStep step : main) {
      fire(step, scenario, attackers, defenders, round, stats, rng);
    }
    removeSuicideUnits(attackers, false, scenario.dependents());
    removeSuicideUnits(defenders, false, scenario.dependents());

    // A side left with only unescorted transports loses them under the restriction (engine
    // RemoveUnprotectedUnitsGeneral), before the DEAD reconcile so their cargo cascades into the
    // same drop, and before the end checks and retreat.
    sweepUnescortedTransports(scenario, attackers, defenders);
    replaceKilled(scenario, attackers, defenders);
    if (isLastRound(scenario, round) || stalemate(attackers, defenders)) {
      return true;
    }
    final BattleView view = new BattleView(new Force(attackers), new Force(defenders), round);
    final boolean attackerWithdrew = retreat(scenario.attackerRetreat(), attackers, view);
    final boolean defenderWithdrew = retreat(scenario.defenderRetreat(), defenders, view);
    return attackerWithdrew || defenderWithdrew;
  }

  /**
   * Puts the replacement of every killed unit that has one into the battle, as the engine does each
   * time it removes casualties ({@code RemoveUnitsHistoryChange}): it can fight and be hit from the
   * next phase on.
   */
  private static void replaceKilled(
      final BattleScenario scenario,
      final Map<Key, Integer> attackers,
      final Map<Key, Integer> defenders) {
    replaceKilled(attackers, scenario.attackerReplacements());
    replaceKilled(defenders, scenario.defenderReplacements());
  }

  private static void replaceKilled(
      final Map<Key, Integer> working, final Map<CombatProfile, CombatProfile> replacements) {
    if (replacements.isEmpty()) {
      return;
    }
    for (final Key key : List.copyOf(working.keySet())) {
      final CombatProfile replacement = replacements.get(key.profile());
      if (key.state() == Lifecycle.DEAD && replacement != null) {
        working.merge(new Key(replacement, Lifecycle.ACTIVE), working.remove(key), Integer::sum);
      }
    }
  }

  /**
   * Whether the map's round limit ends the battle here (engine {@code BattleStatus#isLastRound}).
   */
  private static boolean isLastRound(final BattleScenario scenario, final int round) {
    return scenario.maxRounds() > 0 && round >= scenario.maxRounds();
  }

  private BattleRound plan(
      final BattleScenario scenario,
      final Side side,
      final Map<Key, Integer> firing,
      final Map<Key, Integer> enemy,
      final int round) {
    return resolver.plan(
        side, new Force(firing), new Force(enemy), scenario.rules(), scenario.support(), round);
  }

  /**
   * A side without the first strikers that have fired this round. An enemy casualty may since have
   * changed into a destroyer, which would otherwise send them into main combat as well.
   */
  private static Map<Key, Integer> notYetFired(
      final Map<Key, Integer> working, final boolean offense, final List<FireStep> firstStrike) {
    final Map<Key, Integer> units = new LinkedHashMap<>(working);
    if (firstStrike.stream().anyMatch(step -> step.offense() == offense)) {
      units.keySet().removeIf(key -> key.profile().flags().contains(CombatFlag.FIRST_STRIKE));
    }
    return units;
  }

  /** Bins the planned groups whose phase is in {@code wanted} into the matching output lists. */
  private static void collectPhases(
      final BattleRound plan,
      final boolean offense,
      final EnumSet<Phase> wanted,
      final List<FireStep> aaOrMain,
      final List<FireStep> firstStrike) {
    for (final RollGroup group : plan.firing().sequencedKeySet()) {
      if (group.firing().isEmpty()) {
        continue;
      }
      final Phase phase = group.phase();
      if (!wanted.contains(phase)) {
        continue;
      }
      final FireStep step = new FireStep(group, offense, phase);
      if (phase == Phase.FIRST_STRIKE) {
        firstStrike.add(step);
      } else {
        aaOrMain.add(step);
      }
    }
  }

  /** Single-list overload for the main phase, where no first-strike groups are collected. */
  private static void collectPhases(
      final BattleRound plan,
      final boolean offense,
      final EnumSet<Phase> wanted,
      final List<FireStep> main) {
    collectPhases(plan, offense, wanted, main, new ArrayList<>());
  }

  /** Rolls one group's hits and applies the casualties to the opposing working map. */
  private void fire(
      final FireStep step,
      final BattleScenario scenario,
      final Map<Key, Integer> attackers,
      final Map<Key, Integer> defenders,
      final int round,
      final ProfileStats stats,
      final RandomSource rng) {
    final int hits = roll(step, scenario, attackers, defenders, round, rng);
    if (step.phase() == Phase.AA) {
      applyAaHits(hits, step, scenario, attackers, defenders, round, stats, rng);
      return;
    }
    applyHits(
        hits,
        step.offense(),
        step.group().target(),
        step.group().firingMode(),
        scenario,
        attackers,
        defenders,
        round,
        stats);
  }

  /**
   * AA casualties are random, not by casualty order (engine {@code
   * AaCasualtySelector#findRandomTargets}), unless the map lets their owner choose them. Each
   * random hit is drawn the way the engine draws it over the targets in force order, where a plane
   * stands once, or once per hit point if all the guns are {@link AntiAir#damageable}. Under low
   * luck the engine first spreads the guaranteed hits over groups of like planes ({@link
   * #lowLuckAaTargets}).
   */
  private void applyAaHits(
      final int hits,
      final FireStep step,
      final BattleScenario scenario,
      final Map<Key, Integer> attackers,
      final Map<Key, Integer> defenders,
      final int round,
      final ProfileStats stats,
      final RandomSource rng) {
    if (hits <= 0) {
      return;
    }
    final boolean damageable =
        step.group().firing().keySet().stream().allMatch(gun -> gun.antiAir().damageable());
    if (scenario.rules().chooseAaCasualties()) {
      applyHits(
          hits,
          step.offense(),
          step.group().target(),
          step.group().firingMode(),
          new Constraints(false, scenario.rules().transportCasualtiesRestricted(), !damageable),
          scenario,
          attackers,
          defenders,
          round,
          stats);
      return;
    }
    final Map<Key, Integer> targetForce = step.offense() ? defenders : attackers;
    final Set<CombatProfile> eligible =
        ReferenceCasualtyAllocator.targetClosure(step.group().target());
    final List<Plane> targets = new ArrayList<>();
    targetForce.forEach(
        (key, count) -> {
          if (key.state() == Lifecycle.ACTIVE && eligible.contains(key.profile())) {
            for (int i = 0; i < count; i++) {
              final Plane plane = new Plane(key.profile(), i);
              targets.addAll(
                  Collections.nCopies(damageable ? key.profile().hitPoints() : 1, plane));
            }
          }
        });
    final List<Plane> hit =
        isLowLuck(scenario, Phase.AA)
            ? lowLuckAaTargets(targets, hits, step, scenario.diceSides(), rng)
            : randomTargets(targets, hits, rng);
    final Map<Plane, Integer> hitsByPlane = new LinkedHashMap<>();
    hit.forEach(plane -> hitsByPlane.merge(plane, 1, Integer::sum));
    hitsByPlane.forEach(
        (plane, planeHits) -> {
          if (damageable) {
            ReferenceCasualtyAllocator.hitOne(
                targetForce, plane.profile(), planeHits, scenario.dependents());
          } else {
            ReferenceCasualtyAllocator.killOne(targetForce, plane.profile(), scenario.dependents());
          }
        });
  }

  /**
   * Low-luck AA casualties (engine {@code AaCasualtySelector#getLowLuckAaCasualties} and {@code
   * LowLuckTargetGroups}): with every gun at one strength that divides the dice sides, each full
   * group of {@code diceSides / strength} like planes takes one guaranteed hit, and any further hit
   * falls at random on the planes left over. When no full group forms, every hit is random.
   */
  private static List<Plane> lowLuckAaTargets(
      final List<Plane> planes,
      final int hits,
      final FireStep step,
      final int diceSides,
      final RandomSource rng) {
    final int groupSize = guaranteedHitGroupSize(step, planes.size(), hits, diceSides);
    if (groupSize == 0) {
      return randomTargets(planes, hits, rng);
    }
    final Map<CombatProfile, List<Plane>> byProfile = new LinkedHashMap<>();
    planes.forEach(
        plane -> byProfile.computeIfAbsent(plane.profile(), key -> new ArrayList<>()).add(plane));
    final List<Plane> guaranteed = new ArrayList<>();
    final List<Plane> remainder = new ArrayList<>();
    byProfile
        .values()
        .forEach(
            likePlanes -> {
              final int fullGroups = likePlanes.size() / groupSize;
              for (int group = 0; group < fullGroups; group++) {
                guaranteed.add(likePlanes.get(group * groupSize));
              }
              remainder.addAll(likePlanes.subList(fullGroups * groupSize, likePlanes.size()));
            });
    if (guaranteed.isEmpty()) {
      return randomTargets(planes, hits, rng);
    }
    if (hits < guaranteed.size()) {
      return randomTargets(guaranteed, hits, rng);
    }
    final List<Plane> hit = new ArrayList<>(guaranteed);
    hit.addAll(randomTargets(remainder, hits - guaranteed.size(), rng));
    return hit;
  }

  /**
   * How many like planes guarantee one low-luck AA hit, or 0 when no such group size exists: the
   * guns differ in strength, their strength does not divide the dice sides, or there are more hits
   * than one per group could explain (engine {@code
   * LowLuckTargetGroups#calculateGuaranteeLowLuckHitGroupSize}).
   */
  private static int guaranteedHitGroupSize(
      final FireStep step, final int targets, final int hits, final int diceSides) {
    final Set<Integer> strengths = new LinkedHashSet<>();
    for (final CombatProfile gun : step.group().firing().keySet()) {
      strengths.add(gun.antiAir().strength());
    }
    if (strengths.size() != 1) {
      return 0;
    }
    final int strength = strengths.iterator().next();
    if (strength <= 0
        || diceSides % strength != 0
        || hits > Math.ceil((double) strength * targets / diceSides)) {
      return 0;
    }
    return diceSides / strength;
  }

  /**
   * {@code hits} distinct targets drawn the way the engine draws them ({@code
   * AaCasualtySelector#findRandomTargets}), or all of them when there are hits enough.
   */
  private static List<Plane> randomTargets(
      final List<Plane> targets, final int hits, final RandomSource rng) {
    if (hits <= 0) {
      return List.of();
    }
    if (hits >= targets.size()) {
      return targets;
    }
    final Set<Integer> chosen = new LinkedHashSet<>();
    int index = 0;
    for (final int draw : rng.getRandom(targets.size(), hits, "AA casualties")) {
      index = (index + draw) % targets.size();
      while (chosen.contains(index)) {
        index = (index + 1) % targets.size();
      }
      chosen.add(index);
    }
    final List<Plane> hit = new ArrayList<>();
    chosen.forEach(i -> hit.add(targets.get(i)));
    return hit;
  }

  /** Rolls one group's hits against the live opposing force without applying them. */
  private int roll(
      final FireStep step,
      final BattleScenario scenario,
      final Map<Key, Integer> attackers,
      final Map<Key, Integer> defenders,
      final int round,
      final RandomSource rng) {
    final Map<Key, Integer> targetForce = step.offense() ? defenders : attackers;
    // The group's evaluated vector is the phase-start snapshot: first-strike groups carry the
    // round-start counts (so paired first strikes roll simultaneously), main groups carry the
    // re-planned post-first-strike counts. Both sides thus roll off a frozen exchange snapshot
    // while
    // casualties land per hit on the live target map.
    Map<CombatProfile, Integer> firing = step.group().firing();
    if (firing.isEmpty()) {
      return 0;
    }
    // AA caps its total dice at the live air-target count each round (engine
    // AaPowerStrengthAndRolls): rebuild the firing vector so each gun carries its capped share as
    // its roll count, letting the ordinary roller roll the capped total. An infinite gun that
    // stably
    // baked one static die otherwise under-fires; a many-guns-vs-few-air stack over-fires.
    if (step.phase() == Phase.AA) {
      final int airTargets =
          liveAirTargetCount(
              targetForce, ReferenceCasualtyAllocator.targetClosure(step.group().target()));
      firing = AaFireCap.cappedFiring(firing, airTargets);
      if (firing.isEmpty()) {
        return 0;
      }
    }
    final FireContext ctx =
        new FireContext(
            round,
            step.phase(),
            step.offense(),
            isLowLuck(scenario, step.phase()),
            scenario.diceSides());
    return roller.roll(firing, ctx, rng);
  }

  private static boolean isLowLuck(final BattleScenario scenario, final Phase phase) {
    return scenario.lowLuck() || (phase == Phase.AA && scenario.rules().lowLuckAaOnly());
  }

  /**
   * Round-1 shore bombardment (engine {@code NavalBombardment}): the bombarding ships roll once at
   * their bombard strength before general combat, as one firing group. The ships are not in the
   * battle, so nothing targets them. Bombard may hit any non-infrastructure defender ({@code
   * FiringGroupSplitterBombard}). Returns null when nothing bombards or nothing can be hit.
   * Unmodeled, as no stock map needs it: support received by a bombarding ship.
   */
  private Volley rollBombard(
      final BattleScenario scenario, final Map<Key, Integer> defenders, final RandomSource rng) {
    final Map<CombatProfile, Integer> firing = activeProfileCounts(scenario.bombarding().counts());
    if (firing.isEmpty()) {
      return null;
    }
    final Set<CombatProfile> targets = new LinkedHashSet<>();
    for (final CombatProfile profile : activeProfileCounts(defenders).keySet()) {
      if (!isInfrastructure(profile) && !isDependent(profile)) {
        targets.add(profile);
      }
    }
    if (targets.isEmpty()) {
      return null;
    }
    final FireContext ctx =
        new FireContext(1, Phase.BOMBARD, true, scenario.lowLuck(), scenario.diceSides());
    return new Volley(roller.roll(firing, ctx, rng), new TargetFilter(targets));
  }

  private void applyBombard(
      final Volley bombard,
      final BattleScenario scenario,
      final Map<Key, Integer> attackers,
      final Map<Key, Integer> defenders,
      final ProfileStats stats) {
    applyHits(
        bombard.hits(),
        true,
        bombard.targets(),
        FiringMode.IMMEDIATE,
        scenario,
        attackers,
        defenders,
        1,
        stats);
  }

  /** Applies {@code hits} from the given side to the opposing working map. */
  private void applyHits(
      final int hits,
      final boolean offense,
      final TargetFilter target,
      final FiringMode firingMode,
      final BattleScenario scenario,
      final Map<Key, Integer> attackers,
      final Map<Key, Integer> defenders,
      final int round,
      final ProfileStats stats) {
    // keep-one-land gating (amphibious/retreat-aware) is a deferred fidelity item; a bare false
    // never withholds the last land unit, which is correct wherever no non-land alternative exists.
    applyHits(
        hits,
        offense,
        target,
        firingMode,
        new Constraints(false, scenario.rules().transportCasualtiesRestricted()),
        scenario,
        attackers,
        defenders,
        round,
        stats);
  }

  private void applyHits(
      final int hits,
      final boolean offense,
      final TargetFilter target,
      final FiringMode firingMode,
      final Constraints constraints,
      final BattleScenario scenario,
      final Map<Key, Integer> attackers,
      final Map<Key, Integer> defenders,
      final int round,
      final ProfileStats stats) {
    if (hits == 0) {
      return;
    }
    final Map<Key, Integer> targetForce = offense ? defenders : attackers;
    final Side targetSide = offense ? Side.DEFENSE : Side.OFFENSE;
    final CasualtyOrder order = offense ? scenario.defenderOrder() : scenario.attackerOrder();
    // Support-adjusted casualty order (engine CasualtyOrderOfLosses): rank the taking side by the
    // power its force loses when each unit dies, so a supported unit and a supporter both cost more
    // to lose than their bare stat. Computed off this exchange's live target force with the firing
    // side as its enemy (for enemy-debuff support), then handed to the order as effective power.
    final ProfileStats fireStats =
        new ProfileStats(
            stats.cost(),
            marginalPowerLoss(
                activeProfileCounts(targetForce),
                new Force(offense ? attackers : defenders),
                targetSide,
                scenario.support(),
                round,
                scenario.diceSides()));
    final Force after =
        allocator.allocate(
            new Force(targetForce),
            hits,
            target,
            scenario.dependents(),
            constraints,
            order,
            firingMode,
            targetSide,
            fireStats);
    targetForce.clear();
    targetForce.putAll(after.counts());
  }

  /** Dives the submergeable slice of a side when the rules and enemy composition allow it. */
  private void submerge(
      final Side side,
      final RetreatPolicy policy,
      final Map<Key, Integer> working,
      final Map<Key, Integer> enemy,
      final RulesProfile rules,
      final int round) {
    final Map<CombatProfile, Integer> cohort = activeProfileCounts(working);
    if (!relations.canSubmerge(side, cohort, new Force(enemy), rules)) {
      return;
    }
    final Map<CombatProfile, Integer> diving =
        policy.withdraw(cohort, RetreatCheckpoint.SUBMERGE, viewFor(working, enemy, round));
    migrate(working, diving);
  }

  /**
   * When one side is nothing but air, the other side's air-immune evaders (a v3 sub) submerge at
   * once, without asking and whatever the submerge rules (engine {@code
   * SubmergeSubsVsOnlyAirStep}); the rest of that side fights on.
   */
  private static void submergeEvadersFacingOnlyAir(
      final Map<Key, Integer> attackers, final Map<Key, Integer> defenders) {
    if (onlyAir(attackers)) {
      migrate(defenders, airImmuneEvaders(defenders));
    } else if (onlyAir(defenders)) {
      migrate(attackers, airImmuneEvaders(attackers));
    }
  }

  private static boolean onlyAir(final Map<Key, Integer> working) {
    final Map<CombatProfile, Integer> active = activeProfileCounts(working);
    active.keySet().removeIf(ReferenceBattleSimulator::isDependent);
    return !active.isEmpty()
        && active.keySet().stream().allMatch(profile -> profile.domain() == Domain.AIR);
  }

  private static Map<CombatProfile, Integer> airImmuneEvaders(final Map<Key, Integer> working) {
    final Map<CombatProfile, Integer> evaders = activeProfileCounts(working);
    evaders
        .keySet()
        .removeIf(
            profile ->
                !profile.flags().contains(CombatFlag.CAN_SUBMERGE)
                    || !profile.flags().contains(CombatFlag.CANNOT_BE_TARGETED_BY_ALL));
    return evaders;
  }

  /**
   * Whether neither side can hurt the other, so the battle ends in a draw (engine {@code
   * CheckGeneralBattleEnd#isStalemate}): no unit on either side has a target, or none that has one
   * has any firepower. Support is not counted here; no stock map lifts a zero-strength unit.
   */
  private boolean stalemate(final Map<Key, Integer> attackers, final Map<Key, Integer> defenders) {
    if (activeCount(attackers) == 0 || activeCount(defenders) == 0) {
      return false;
    }
    final Set<CombatProfile> attackerFirers = firers(attackers, defenders);
    final Set<CombatProfile> defenderFirers = firers(defenders, attackers);
    if (attackerFirers.isEmpty() && defenderFirers.isEmpty()) {
      return true;
    }
    return attackerFirers.stream().noneMatch(p -> p.attack() > 0 && p.rolls() > 0)
        && defenderFirers.stream().noneMatch(p -> p.defense() > 0 && p.rolls() > 0);
  }

  /** A side's active general-combat units that have at least one non-infrastructure target. */
  private Set<CombatProfile> firers(
      final Map<Key, Integer> friendly, final Map<Key, Integer> enemy) {
    final Set<CombatProfile> firers = new LinkedHashSet<>();
    for (final CombatProfile profile : activeProfileCounts(friendly).keySet()) {
      if (isDependent(profile) || profile.flags().contains(CombatFlag.CANNOT_FIRE)) {
        continue;
      }
      final boolean hasTarget =
          !relations
              .eligibleTargets(profile, new Force(friendly), new Force(enemy))
              .eligibleTargets()
              .isEmpty();
      if (hasTarget) {
        firers.add(profile);
      }
    }
    return firers;
  }

  /**
   * Parks a side's {@link CombatFlag#NON_COMBATANT} infrastructure as WITHDRAWN once it has no AA
   * left to fire: out of the battle (never targeted, never fires, never keeps its side alive) but
   * still in the territory. Mirrors {@code MustFightBattle#removeNonCombatants}, which judges AA
   * eligibility against the next round, so a stock gun (maxRoundsAa 1) leaves right after its
   * round-1 AA shot.
   */
  private static void removeNonCombatants(final Map<Key, Integer> working, final int round) {
    final Map<CombatProfile, Integer> leaving = new LinkedHashMap<>();
    activeProfileCounts(working)
        .forEach(
            (profile, count) -> {
              if (profile.flags().contains(CombatFlag.NON_COMBATANT)
                  && !aaCanFireOnRound(profile, round + 1)) {
                leaving.put(profile, count);
              }
            });
    migrate(working, leaving);
  }

  private static boolean aaCanFireOnRound(final CombatProfile profile, final int round) {
    return profile.flags().contains(CombatFlag.IS_AA) && profile.antiAir().canFireOnRound(round);
  }

  /**
   * End-of-battle survivor accounting for infrastructure, mirroring {@code
   * MustFightBattle#getRemainingDefendingUnits}/{@code getRemainingAttackingUnits}: an attacker
   * that wins with a non-air unit, even infrastructure, captures the defender's non-combatants, so
   * they are no longer defender survivors. The engine still counts one that joined the battle too
   * late to be taken out of it, such as the ruin a killed defender left in the last round. An
   * attacker left with nothing that fights, even when the defender has nothing left either, loses
   * all its infrastructure that did not retreat.
   */
  private static void dropLostInfrastructure(
      final Outcome outcome, final Map<Key, Integer> attackers, final Map<Key, Integer> defenders) {
    if (outcome == Outcome.ATTACKER_WINS && hasActiveNonAir(attackers)) {
      defenders
          .keySet()
          .removeIf(
              key ->
                  key.state() == Lifecycle.WITHDRAWN
                      && key.profile().flags().contains(CombatFlag.NON_COMBATANT));
    } else if (activeCount(attackers) == 0) {
      dropNonCombatants(attackers);
      attackers
          .keySet()
          .removeIf(key -> key.state() == Lifecycle.ACTIVE && isInfrastructure(key.profile()));
    }
  }

  private static boolean hasActiveNonAir(final Map<Key, Integer> working) {
    return working.entrySet().stream()
        .anyMatch(
            entry ->
                entry.getKey().state() == Lifecycle.ACTIVE
                    && entry.getValue() > 0
                    && entry.getKey().profile().domain() != Domain.AIR);
  }

  private static void dropNonCombatants(final Map<Key, Integer> working) {
    working.keySet().removeIf(key -> key.profile().flags().contains(CombatFlag.NON_COMBATANT));
  }

  /**
   * Withdraws a side at round end per its policy; returns whether anything withdrew. Nobody
   * retreats from a battle that is already decided: the engine checks for a winner before it asks.
   */
  private static boolean retreat(
      final RetreatPolicy policy, final Map<Key, Integer> side, final BattleView view) {
    final Map<CombatProfile, Integer> cohort = activeProfileCounts(side);
    if (cohort.isEmpty()
        || activeCount(view.attackers().counts()) == 0
        || activeCount(view.defenders().counts()) == 0) {
      return false;
    }
    final Map<CombatProfile, Integer> withdrawn =
        policy.withdraw(cohort, RetreatCheckpoint.END_OF_ROUND, view);
    if (withdrawn.isEmpty()) {
      return false;
    }
    migrate(side, withdrawn);
    return true;
  }

  /** Migrates the given profile counts from ACTIVE to WITHDRAWN on the working map. */
  private static void migrate(
      final Map<Key, Integer> working, final Map<CombatProfile, Integer> profiles) {
    profiles.forEach(
        (profile, count) -> {
          final Key activeKey = new Key(profile, Lifecycle.ACTIVE);
          final int available = working.getOrDefault(activeKey, 0);
          final int moved = Math.min(available, count);
          if (moved <= 0) {
            return;
          }
          final int remaining = available - moved;
          if (remaining == 0) {
            working.remove(activeKey);
          } else {
            working.put(activeKey, remaining);
          }
          working.merge(new Key(profile, Lifecycle.WITHDRAWN), moved, Integer::sum);
        });
  }

  private static BattleView viewFor(
      final Map<Key, Integer> side, final Map<Key, Integer> enemy, final int round) {
    return new BattleView(new Force(side), new Force(enemy), round);
  }

  /**
   * Round-end removal of a side left with only unescorted transports while the enemy can still
   * fire, cascading each swept transport's cargo. Mirrors {@code RemoveUnprotectedUnits}: gated on
   * the restriction, run DEFENSE then OFFENSE.
   *
   * <p>Two v1 fidelity gaps, both unobserved in the harness: only the transport-only case is
   * modeled, not the broad unprotected-units removal ({@code
   * RemoveUnprotectedUnits#checkUnprotectedUnits}); and the OFFENSE exemption keys on air alone
   * whereas the engine also exempts an attacker with a retreat territory, which the harness never
   * has since it has no movement routes.
   */
  private void sweepUnescortedTransports(
      final BattleScenario scenario,
      final Map<Key, Integer> attackers,
      final Map<Key, Integer> defenders) {
    if (!scenario.rules().transportCasualtiesRestricted()) {
      return;
    }
    sweepSide(Side.DEFENSE, defenders, attackers, scenario.dependents());
    sweepSide(Side.OFFENSE, attackers, defenders, scenario.dependents());
  }

  private void sweepSide(
      final Side side,
      final Map<Key, Integer> working,
      final Map<Key, Integer> enemy,
      final Dependents deps) {
    // The attacker can retreat rather than die, so an OFFENSE side still holding air is exempt
    // (RemoveUnprotectedUnits#attackerHasRetreat); retreat-territory availability is not modeled.
    if (side == Side.OFFENSE && hasActiveAir(working)) {
      return;
    }
    if (!onlyUnescortedTransportsLeft(working) || !enemyHasActiveFirepower(enemy)) {
      return;
    }
    // Engine parity (RemoveUnprotectedUnits#checkUndefendedTransports counts
    // getBattleSite().getUnits()): the territory still holds escorts killed this round but not yet
    // removed, so a transport is never swept the round its last escort dies — it outlives the
    // escort by a round, firing once more, and is swept only the following round (or falls to fire
    // first).
    // This map is read before the round's dead are dropped, so those just-killed escorts are still
    // present as DEAD; defer while any non-transport combatant among them remains.
    if (nonTransportCombatantDiedThisRound(working)) {
      return;
    }
    for (final CombatProfile transport : activeTransports(working)) {
      killAll(working, transport, deps);
    }
  }

  /** Cargo is out of a sea battle, so it stays. */
  private static void removeSuicideUnits(
      final Map<Key, Integer> working, final boolean firstStrike, final Dependents deps) {
    for (final CombatProfile profile : activeProfileCounts(working).keySet()) {
      if (profile.flags().contains(CombatFlag.SUICIDE)
          && !isDependent(profile)
          && profile.flags().contains(CombatFlag.FIRST_STRIKE) == firstStrike) {
        killAll(working, profile, deps);
      }
    }
  }

  private static void killAll(
      final Map<Key, Integer> working, final CombatProfile profile, final Dependents deps) {
    final int count = working.remove(new Key(profile, Lifecycle.ACTIVE));
    working.merge(new Key(profile, Lifecycle.DEAD), count, Integer::sum);
    for (int shed = 0; shed < count; shed++) {
      ReferenceCasualtyAllocator.cascade(working, profile, deps);
    }
  }

  /**
   * A side is sweepable when it holds at least one ACTIVE transport and no other ACTIVE fighter.
   * Package-private so {@code TransportSweepTest} can pin the trigger in isolation.
   */
  static boolean onlyUnescortedTransportsLeft(final Map<Key, Integer> working) {
    boolean anyTransport = false;
    for (final Map.Entry<Key, Integer> entry : working.entrySet()) {
      if (entry.getKey().state() != Lifecycle.ACTIVE || entry.getValue() <= 0) {
        continue;
      }
      final CombatProfile profile = entry.getKey().profile();
      if (isDependent(profile)) {
        continue;
      }
      if (isTransport(profile)) {
        anyTransport = true;
      } else {
        return false;
      }
    }
    return anyTransport;
  }

  // Approximates the engine's getEnemyUnitsThatCanFire: an active non-transport combatant. A
  // transport's attack of 0 makes it unable to shoot the swept fleet, so it is not firepower here.
  // Over-counts vs the engine, which also requires movement > 0 and a positive attack — a pure
  // attack-0 or immobile sea unit would be excluded there but is counted here; REVISED fields no
  // such unit, so the divergence is unobserved (a v1 gap).
  private static boolean enemyHasActiveFirepower(final Map<Key, Integer> enemy) {
    return enemy.entrySet().stream()
        .anyMatch(
            entry ->
                entry.getKey().state() == Lifecycle.ACTIVE
                    && entry.getValue() > 0
                    && !isTransport(entry.getKey().profile())
                    && !isDependent(entry.getKey().profile()));
  }

  private static boolean nonTransportCombatantDiedThisRound(final Map<Key, Integer> working) {
    return working.entrySet().stream()
        .anyMatch(
            entry ->
                entry.getKey().state() == Lifecycle.DEAD
                    && entry.getValue() > 0
                    && !isTransport(entry.getKey().profile())
                    && !isDependent(entry.getKey().profile()));
  }

  private static boolean hasActiveAir(final Map<Key, Integer> working) {
    return working.entrySet().stream()
        .anyMatch(
            entry ->
                entry.getKey().state() == Lifecycle.ACTIVE
                    && entry.getValue() > 0
                    && entry.getKey().profile().domain() == Domain.AIR);
  }

  private static List<CombatProfile> activeTransports(final Map<Key, Integer> working) {
    final List<CombatProfile> transports = new ArrayList<>();
    for (final Map.Entry<Key, Integer> entry : working.entrySet()) {
      if (entry.getKey().state() == Lifecycle.ACTIVE
          && entry.getValue() > 0
          && isTransport(entry.getKey().profile())) {
        transports.add(entry.getKey().profile());
      }
    }
    return transports;
  }

  private static boolean isTransport(final CombatProfile profile) {
    return profile.flags().contains(CombatFlag.IS_TRANSPORT);
  }

  private static boolean isDependent(final CombatProfile profile) {
    return profile.flags().contains(CombatFlag.IS_DEPENDENT);
  }

  /**
   * The battle verdict from what remains, mirroring the engine's end checks. A side with nothing
   * left loses; infrastructure and cargo never keep a side alive ({@code
   * CheckGeneralBattleEnd#hasSideLost}), but when both sides' combatants are gone the engine names
   * the defender the winner, and its leftover infrastructure keeps that from reading as an
   * empty-handed draw. A side whose combatants all withdrew (an attacker retreat, or every unit
   * submerged) while the other still fights loses ({@code OffensiveGeneralRetreat}, {@code
   * EvaderRetreat}); its withdrawn units still survive. Both sides still standing is a draw.
   */
  private static Outcome outcome(
      final Map<Key, Integer> attackers, final Map<Key, Integer> defenders) {
    final int attackerLeft = combatantCount(attackers);
    final int defenderLeft = combatantCount(defenders);
    if (defenderLeft == 0 && attackerLeft > 0) {
      return Outcome.ATTACKER_WINS;
    }
    if (attackerLeft == 0) {
      return defenderLeft > 0 || totalCount(defenders) > 0 ? Outcome.DEFENDER_WINS : Outcome.DRAW;
    }
    final int attackerFighting = activeCount(attackers);
    final int defenderFighting = activeCount(defenders);
    if (attackerFighting == 0 && defenderFighting > 0) {
      return Outcome.DEFENDER_WINS;
    }
    if (defenderFighting == 0 && attackerFighting > 0) {
      return Outcome.ATTACKER_WINS;
    }
    return Outcome.DRAW;
  }

  /** Surviving (ACTIVE or WITHDRAWN) units that are neither infrastructure nor cargo. */
  private static int combatantCount(final Map<Key, Integer> working) {
    return working.entrySet().stream()
        .filter(entry -> entry.getKey().state() != Lifecycle.DEAD)
        .filter(entry -> !isInfrastructure(entry.getKey().profile()))
        .filter(entry -> !isDependent(entry.getKey().profile()))
        .mapToInt(Map.Entry::getValue)
        .sum();
  }

  private static boolean isInfrastructure(final CombatProfile profile) {
    return profile.flags().contains(CombatFlag.IS_INFRASTRUCTURE);
  }

  /** The given units are left, with the given verdict and no rounds fought. */
  private static BattleResult noBattle(
      final Map<Key, Integer> attackers, final Map<Key, Integer> defenders, final Outcome outcome) {
    return new BattleResult(
        new Force(new LinkedHashMap<>(attackers)),
        new Force(new LinkedHashMap<>(defenders)),
        0,
        outcome);
  }

  /**
   * Whether a side fields at least one unit and every one is infrastructure — the engine's
   * no-battle trigger (all defenders match {@code Matches.unitIsInfrastructure}). An empty side
   * falls through to the ordinary outcome instead.
   */
  private static boolean allInfrastructure(final Map<Key, Integer> side) {
    boolean any = false;
    for (final Map.Entry<Key, Integer> entry : side.entrySet()) {
      if (entry.getKey().state() != Lifecycle.ACTIVE || entry.getValue() <= 0) {
        continue;
      }
      any = true;
      if (!entry.getKey().profile().flags().contains(CombatFlag.IS_INFRASTRUCTURE)) {
        return false;
      }
    }
    return any;
  }

  /**
   * Cost keyed by profile for the casualty order, walking each damage chain to its DEAD sentinel.
   */
  private static Map<CombatProfile, Integer> costByProfile(final BattleScenario scenario) {
    final Set<CombatProfile> profiles = new LinkedHashSet<>();
    for (final Force force :
        List.of(scenario.attackers(), scenario.defenders(), scenario.bombarding())) {
      force.counts().keySet().forEach(key -> profiles.add(key.profile()));
    }
    profiles.addAll(scenario.attackerReplacements().values());
    profiles.addAll(scenario.defenderReplacements().values());
    final Map<CombatProfile, Integer> byProfile = new LinkedHashMap<>();
    for (final CombatProfile undamaged : profiles) {
      for (CombatProfile profile = undamaged; profile != null; profile = profile.next()) {
        byProfile.putIfAbsent(profile, scenario.cost().getOrDefault(profile.type(), 0));
      }
    }
    return byProfile;
  }

  /**
   * The support-adjusted worth of each target profile: the side-relative power its force loses when
   * one such unit dies, re-resolving support with the unit removed. This folds both channels the
   * engine's {@code CasualtyOrderOfLosses} uses — the support a unit receives (its own boosted
   * power) and the support it gives others (their power drops when it is gone) — into one figure
   * the casualty order can rank on. Computed once per firing exchange; a supporter killed
   * mid-exchange is not re-scored until the next round (the engine re-scores per hit — a documented
   * v1 gap).
   */
  private Map<CombatProfile, Integer> marginalPowerLoss(
      final Map<CombatProfile, Integer> target,
      final Force enemy,
      final Side side,
      final List<SupportRule> support,
      final int round,
      final int diceSides) {
    if (target.isEmpty()) {
      return Map.of();
    }
    final int full = resolvedPower(target, enemy, side, support, round, diceSides);
    final Map<CombatProfile, Integer> marginal = new LinkedHashMap<>();
    for (final CombatProfile profile : target.keySet()) {
      final Map<CombatProfile, Integer> without = new LinkedHashMap<>(target);
      final int count = without.get(profile);
      if (count <= 1) {
        without.remove(profile);
      } else {
        without.put(profile, count - 1);
      }
      marginal.put(profile, full - resolvedPower(without, enemy, side, support, round, diceSides));
    }
    return marginal;
  }

  /** Total side-relative firing power of a profile cohort after support is resolved onto it. */
  private int resolvedPower(
      final Map<CombatProfile, Integer> cohort,
      final Force enemy,
      final Side side,
      final List<SupportRule> support,
      final int round,
      final int diceSides) {
    if (cohort.isEmpty()) {
      return 0;
    }
    final Map<CombatProfile, Integer> resolved =
        supportResolver.resolve(activeForceOf(cohort), enemy, side, support, round);
    int power = 0;
    for (final Map.Entry<CombatProfile, Integer> entry : resolved.entrySet()) {
      final CombatProfile profile = entry.getKey();
      final int stat = side == Side.OFFENSE ? profile.attack() : profile.defense();
      power += Math.min(Math.max(stat, 0), diceSides) * profile.rolls() * entry.getValue();
    }
    return power;
  }

  private static Force activeForceOf(final Map<CombatProfile, Integer> profiles) {
    final Map<Key, Integer> counts = new LinkedHashMap<>();
    profiles.forEach(
        (profile, count) -> {
          if (count > 0) {
            counts.put(new Key(profile, Lifecycle.ACTIVE), count);
          }
        });
    return new Force(counts);
  }

  /** Live count of ACTIVE enemy units this AA group may target — the round's air-target cap. */
  private static int liveAirTargetCount(
      final Map<Key, Integer> targetForce, final Set<CombatProfile> eligible) {
    int count = 0;
    for (final Map.Entry<Key, Integer> entry : targetForce.entrySet()) {
      if (entry.getKey().state() == Lifecycle.ACTIVE
          && eligible.contains(entry.getKey().profile())) {
        count += entry.getValue();
      }
    }
    return count;
  }

  private static Map<CombatProfile, Integer> activeProfileCounts(final Map<Key, Integer> working) {
    final Map<CombatProfile, Integer> counts = new LinkedHashMap<>();
    for (final Map.Entry<Key, Integer> entry : working.entrySet()) {
      if (entry.getKey().state() == Lifecycle.ACTIVE && entry.getValue() > 0) {
        counts.merge(entry.getKey().profile(), entry.getValue(), Integer::sum);
      }
    }
    return counts;
  }

  /** ACTIVE units that keep a side in the fight; infrastructure and cargo never do. */
  private static int activeCount(final Map<Key, Integer> working) {
    return working.entrySet().stream()
        .filter(entry -> entry.getKey().state() == Lifecycle.ACTIVE)
        .filter(entry -> !isInfrastructure(entry.getKey().profile()))
        .filter(entry -> !isDependent(entry.getKey().profile()))
        .mapToInt(Map.Entry::getValue)
        .sum();
  }

  private static int totalCount(final Map<Key, Integer> working) {
    return working.values().stream().mapToInt(Integer::intValue).sum();
  }

  private static void dropDead(final Map<Key, Integer> working) {
    working.keySet().removeIf(key -> key.state() == Lifecycle.DEAD);
  }

  /** One planned group tagged with the side firing it and the phase it belongs to. */
  private record FireStep(RollGroup group, boolean offense, Phase phase) {}

  /** One of the units of a profile, so that two hits on one plane differ from hits on two. */
  private record Plane(CombatProfile profile, int index) {}

  /** Hits rolled by one volley and the units they may land on. */
  private record Volley(int hits, TargetFilter targets) {}
}
