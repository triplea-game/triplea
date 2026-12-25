package games.strategy.triplea.odds.calculator.context.model;

/**
 * The hard casualty rules the allocator must honor regardless of the chosen preference.
 *
 * @param hitsKillOutright each hit destroys a unit, however many hit points it has left
 */
public record Constraints(
    boolean keepOneLand, boolean transportCasualtiesRestricted, boolean hitsKillOutright) {

  public Constraints(final boolean keepOneLand, final boolean transportCasualtiesRestricted) {
    this(keepOneLand, transportCasualtiesRestricted, false);
  }
}
