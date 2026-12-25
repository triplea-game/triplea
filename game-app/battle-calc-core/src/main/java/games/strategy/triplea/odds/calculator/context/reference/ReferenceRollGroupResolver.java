package games.strategy.triplea.odds.calculator.context.reference;

import games.strategy.triplea.odds.calculator.context.model.BattleRound;
import games.strategy.triplea.odds.calculator.context.model.CombatFlag;
import games.strategy.triplea.odds.calculator.context.model.CombatProfile;
import games.strategy.triplea.odds.calculator.context.model.DiceMode;
import games.strategy.triplea.odds.calculator.context.model.FiringMode;
import games.strategy.triplea.odds.calculator.context.model.Force;
import games.strategy.triplea.odds.calculator.context.model.Key;
import games.strategy.triplea.odds.calculator.context.model.Lifecycle;
import games.strategy.triplea.odds.calculator.context.model.Phase;
import games.strategy.triplea.odds.calculator.context.model.RollGroup;
import games.strategy.triplea.odds.calculator.context.model.RulesProfile;
import games.strategy.triplea.odds.calculator.context.model.Side;
import games.strategy.triplea.odds.calculator.context.model.SupportRule;
import games.strategy.triplea.odds.calculator.context.model.TargetFilter;
import games.strategy.triplea.odds.calculator.context.seam.CombatRelations;
import games.strategy.triplea.odds.calculator.context.seam.RollGroupResolver;
import games.strategy.triplea.odds.calculator.context.seam.SupportResolver;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;
import java.util.Set;

/**
 * Reference firing-plan resolver; partitions the firing side into the engine's fixed firing
 * sequence (AA, then first strike, then main combat — mirroring {@code MustFightBattle}'s aa ->
 * firststrike -> general step order) and evaluates each partition's support through the injected
 * seams rather than matching unit names.
 */
public class ReferenceRollGroupResolver implements RollGroupResolver {
  private final SupportResolver supportResolver;
  private final CombatRelations relations;

  public ReferenceRollGroupResolver(
      final SupportResolver supportResolver, final CombatRelations relations) {
    this.supportResolver = supportResolver;
    this.relations = relations;
  }

  /**
   * Plans the firing side ({@code friendly}) for one round; first-strike eligibility is recomputed
   * from {@link CombatRelations} every call, so a round whose enemy destroyer has died restores the
   * IMMEDIATE first strike the previous round denied.
   */
  @Override
  public BattleRound plan(
      final Side side,
      final Force friendly,
      final Force enemy,
      final RulesProfile rules,
      final List<SupportRule> support,
      final int round) {
    final Map<CombatProfile, Integer> active = activeProfileCounts(friendly);
    final boolean firstStrikeNegated = relations.firstStrikeNegated(side, friendly, enemy, rules);

    final Map<CombatProfile, Integer> aa = new LinkedHashMap<>();
    final Map<CombatProfile, Integer> firstStrike = new LinkedHashMap<>();
    final Map<CombatProfile, Integer> pinnedFirstStrike = new LinkedHashMap<>();
    final Map<CombatProfile, Integer> main = new LinkedHashMap<>();
    for (final Map.Entry<CombatProfile, Integer> entry : active.entrySet()) {
      final CombatProfile profile = entry.getKey();
      if (profile.flags().contains(CombatFlag.IS_AA)) {
        // AA fire comes on top of the unit's normal fire: a cruiser or fighter with AA still fights
        // in the phases below, while a pure gun joins them with no strength.
        if (profile.antiAir().canFireOnRound(round)) {
          aa.put(profile, entry.getValue());
        }
      }
      if (profile.flags().contains(CombatFlag.CANNOT_FIRE)) {
        continue;
      } else if (profile.flags().contains(CombatFlag.FIRST_STRIKE) && !firstStrikeNegated) {
        firstStrike.put(profile, entry.getValue());
      } else if (profile.flags().contains(CombatFlag.FIRST_STRIKE) && rules.ww2v2()) {
        // WW2V2 subs always fire in the sub phase (engine
        // OffensiveFirstStrike/DefensiveFirstStrike);
        // an enemy destroyer only stops their victims from being cleared before they fire back.
        pinnedFirstStrike.put(profile, entry.getValue());
      } else {
        // A negated first striker joins main combat, where it fires DEFERRED off the snapshot.
        main.put(profile, entry.getValue());
      }
    }

    final SequencedMap<RollGroup, Set<RollGroup>> firing = new LinkedHashMap<>();
    addGroup(firing, side, friendly, enemy, aa, support, FiringMode.IMMEDIATE, Phase.AA, round);
    addGroup(
        firing,
        side,
        friendly,
        enemy,
        firstStrike,
        support,
        FiringMode.IMMEDIATE,
        Phase.FIRST_STRIKE,
        round);
    addGroup(
        firing,
        side,
        friendly,
        enemy,
        pinnedFirstStrike,
        support,
        FiringMode.DEFERRED,
        Phase.FIRST_STRIKE,
        round);
    addGroup(
        firing, side, friendly, enemy, main, support, FiringMode.DEFERRED, Phase.GENERAL, round);
    return new BattleRound(firing);
  }

  private void addGroup(
      final SequencedMap<RollGroup, Set<RollGroup>> firing,
      final Side side,
      final Force friendly,
      final Force enemy,
      final Map<CombatProfile, Integer> partition,
      final List<SupportRule> support,
      final FiringMode mode,
      final Phase phase,
      final int round) {
    if (partition.isEmpty()) {
      return;
    }
    final Force partitionForce = activeForce(partition);
    // Only main-combat support is modeled, and it does not reach AA fire.
    final Map<CombatProfile, Integer> evaluated =
        phase == Phase.AA
            ? partition
            : supportResolver.resolve(partitionForce, enemy, side, support, round);
    // An empty evaluation means the support resolver applied nothing — eg no rule matched — so the
    // group falls back to its base counts.
    final Map<CombatProfile, Integer> fired = evaluated.isEmpty() ? partition : evaluated;

    // Split the partition per firer by its eligible-target set, mirroring
    // TargetGroup.newTargetGroups: firers that reach the same enemy profiles share one RollGroup.
    // The load-bearing invariant is collapse — a homogeneous partition, every firer eligible for
    // the same targets, yields exactly ONE group identical to the pre-split plan, so dice and
    // casualty flow are unchanged wherever no sub/air asymmetry applies; fragmentation here would
    // perturb every scenario, not just the immunity ones. A firer whose eligible set is empty
    // shoots nothing this round and contributes no group (the engine's 'if (targets.isEmpty())
    // continue'). AA guns are split by their kind too, as FiringGroupSplitterAa does: each kind has
    // its own dice cap, and hits that damage or kill.
    final Map<FiringKey, Map<CombatProfile, Integer>> buckets = new LinkedHashMap<>();
    for (final Map.Entry<CombatProfile, Integer> entry : fired.entrySet()) {
      final Set<CombatProfile> eligible =
          (phase == Phase.AA
                  ? relations.antiAirTargets(entry.getKey(), enemy)
                  : relations.eligibleTargets(entry.getKey(), friendly, enemy))
              .eligibleTargets();
      if (eligible.isEmpty()) {
        continue;
      }
      buckets
          .computeIfAbsent(
              new FiringKey(phase == Phase.AA ? entry.getKey().antiAir().type() : "", eligible),
              key -> new LinkedHashMap<>())
          .put(entry.getKey(), entry.getValue());
    }

    // AA fires in the order of its kinds; the rest fewest-targets-first. Sub-group order is
    // observable through target depletion as casualties land on the live map, so it must match the
    // engine — but the engine's key is not size: 'FiringGroupSplitterGeneral' fires the air-vs-sub
    // group ('AIR_FIRE_NON_SUBS') first, then the rest. Fewest-first coincides with that only
    // because the air group's target set is always a subset of every surface firer's (air targets =
    // all enemies minus immune subs), so "air-first" and "fewest-first" pick the same order in any
    // air+surface partition; this relies on that subset coincidence, not on size being the engine's
    // ordering key.
    buckets.entrySet().stream()
        .sorted(
            Map.Entry.comparingByKey(
                Comparator.comparing(FiringKey::aaType)
                    .thenComparingInt(key -> key.targets().size())))
        .forEach(
            bucket ->
                firing.put(
                    new RollGroup(
                        side,
                        bucket.getValue(),
                        new TargetFilter(bucket.getKey().targets()),
                        mode,
                        DiceMode.NORMAL,
                        phase),
                    Set.of()));
  }

  /**
   * The firing side's active profiles. Dependent cargo is a non-combatant and is dropped here, so
   * it never joins an AA, first-strike, or main partition and thus never fires.
   */
  private static Map<CombatProfile, Integer> activeProfileCounts(final Force force) {
    final Map<CombatProfile, Integer> counts = new LinkedHashMap<>();
    for (final Map.Entry<Key, Integer> entry : force.counts().entrySet()) {
      if (entry.getKey().state() == Lifecycle.ACTIVE
          && !entry.getKey().profile().flags().contains(CombatFlag.IS_DEPENDENT)) {
        counts.merge(entry.getKey().profile(), entry.getValue(), Integer::sum);
      }
    }
    return counts;
  }

  private static Force activeForce(final Map<CombatProfile, Integer> partition) {
    final Map<Key, Integer> counts = new LinkedHashMap<>();
    partition.forEach((profile, count) -> counts.put(new Key(profile, Lifecycle.ACTIVE), count));
    return new Force(counts);
  }

  /** What the units of a firing group share; {@code aaType} is empty outside AA fire. */
  private record FiringKey(String aaType, Set<CombatProfile> targets) {}
}
