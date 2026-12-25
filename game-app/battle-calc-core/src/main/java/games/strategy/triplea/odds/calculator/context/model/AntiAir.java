package games.strategy.triplea.odds.calculator.context.model;

import java.util.Set;

/**
 * The anti-air fire of an IS_AA unit, separate from its attack and defense: a pure gun has only
 * this, while a cruiser or fighter with AA fires it and then fights in main combat too.
 *
 * @param strength the AA strength on the unit's own side, on the game's dice
 * @param maxRounds the last round it fires in ({@code maxRoundsAa}; -1 = every round)
 * @param maxAttacks dice per gun ({@code maxAaAttacks}; -1 = one per target); the cap at the live
 *     target count is applied at fire time
 * @param targets the air types it can shoot; empty means all of them
 * @param type the kind of gun ({@code typeAA}); guns of one kind fire together, apart from others
 * @param damageable whether a hit takes one hit point ({@code damageableAA}) instead of destroying
 *     the plane outright
 */
public record AntiAir(
    int strength,
    int maxRounds,
    int maxAttacks,
    Set<UnitTypeId> targets,
    String type,
    boolean damageable) {
  public static final AntiAir NONE = new AntiAir(0, -1, -1, Set.of(), "", false);

  public boolean canFireOnRound(final int round) {
    return maxRounds < 0 || round <= maxRounds;
  }

  public boolean canTarget(final CombatProfile target) {
    return target.domain() == Domain.AIR && (targets.isEmpty() || targets.contains(target.type()));
  }
}
