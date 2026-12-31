package games.strategy.triplea.odds.calculator;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.util.TuvCostsCalculator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import lombok.With;
import org.triplea.java.collections.IntegerMap;

/**
 * How one battle is fought on its odds card: the battle options of the full calculator that a
 * player can pick from the card. {@link #NEVER} turns a retreat threshold off.
 */
@With
public record BattleOddsOptions(
    boolean retreatWhenOnlyAirLeft,
    int retreatAfterRound,
    int retreatWhenUnitsLeft,
    boolean keepOneAttackingLandUnit,
    LossOrder attackerLossOrder,
    LossOrder defenderLossOrder) {

  public static final int NEVER = -1;

  /** Order of losses presets; the full calculator takes any order. */
  public enum LossOrder {
    DEFAULT("calc.BattleOddsCardDrawer.lossOrderWeakestFirst"),
    AIR_LAST("calc.BattleOddsCardDrawer.lossOrderAirLast"),
    TANKS_LAST("calc.BattleOddsCardDrawer.lossOrderTanksLast");

    private final String textKey;

    LossOrder(final String textKey) {
      this.textKey = textKey;
    }

    public String text() {
      return I18n.text(textKey);
    }

    public static LossOrder fromSetting(final String value) {
      return Arrays.stream(values())
          .filter(lossOrder -> lossOrder.name().equals(value))
          .findAny()
          .orElse(DEFAULT);
    }
  }

  /** The rows of the expanded card, in the order shown: losses, then retreats. */
  public enum Option {
    ATTACKER_LOSS_ORDER,
    DEFENDER_LOSS_ORDER,
    KEEP_ONE_ATTACKING_LAND_UNIT,
    RETREAT_AFTER_ROUND,
    RETREAT_WHEN_UNITS_LEFT,
    RETREAT_WHEN_ONLY_AIR_LEFT;

    public boolean isCheckBox() {
      return this == RETREAT_WHEN_ONLY_AIR_LEFT || this == KEEP_ONE_ATTACKING_LAND_UNIT;
    }

    public boolean isRetreat() {
      return this == RETREAT_WHEN_ONLY_AIR_LEFT
          || this == RETREAT_AFTER_ROUND
          || this == RETREAT_WHEN_UNITS_LEFT;
    }
  }

  /**
   * What a battle starts with. Only the habits a player keeps from battle to battle are saved; a
   * card's own choices never change them.
   */
  public static BattleOddsOptions defaults() {
    return new BattleOddsOptions(
        false,
        NEVER,
        NEVER,
        ClientSetting.popupKeepOneAttackingLandUnit.getValue().orElse(false),
        LossOrder.fromSetting(ClientSetting.popupAttackerLossOrder.getValue().orElse("")),
        LossOrder.DEFAULT);
  }

  /** Can be read again with {@link #fromText}. */
  public String toText() {
    return String.join(
        ",",
        String.valueOf(retreatWhenOnlyAirLeft),
        String.valueOf(retreatAfterRound),
        String.valueOf(retreatWhenUnitsLeft),
        String.valueOf(keepOneAttackingLandUnit),
        attackerLossOrder.name(),
        defenderLossOrder.name());
  }

  public static Optional<BattleOddsOptions> fromText(final String text) {
    final String[] values = text.split(",");
    if (values.length != 6) {
      return Optional.empty();
    }
    try {
      return Optional.of(
          new BattleOddsOptions(
              Boolean.parseBoolean(values[0]),
              Integer.parseInt(values[1]),
              Integer.parseInt(values[2]),
              Boolean.parseBoolean(values[3]),
              LossOrder.fromSetting(values[4]),
              LossOrder.fromSetting(values[5])));
    } catch (final NumberFormatException e) {
      return Optional.empty();
    }
  }

  /**
   * The options that change how a battle is fought, which are all a card shows. Troops that landed
   * from the sea can't retreat, which the calculators don't know. Planes on their own would retreat
   * after the first round when only air is left, so that box would only mislead.
   */
  public static Set<Option> optionsFor(final PendingBattleSetup battle) {
    final Set<Option> options = EnumSet.allOf(Option.class);
    if (battle.amphibious()) {
      options.removeIf(Option::isRetreat);
    }
    final boolean onlyAir = battle.attackingUnits().stream().allMatch(Matches.unitIsAir());
    if (onlyAir) {
      options.remove(Option.RETREAT_WHEN_ONLY_AIR_LEFT);
    }
    if (onlyAir || battle.territory().isWater()) {
      options.remove(Option.KEEP_ONE_ATTACKING_LAND_UNIT);
    }
    return options;
  }

  public BattleOddsOptions forBattle(final PendingBattleSetup battle) {
    final Set<Option> fought = optionsFor(battle);
    return new BattleOddsOptions(
        retreatWhenOnlyAirLeft && fought.contains(Option.RETREAT_WHEN_ONLY_AIR_LEFT),
        fought.contains(Option.RETREAT_AFTER_ROUND) ? retreatAfterRound : NEVER,
        fought.contains(Option.RETREAT_WHEN_UNITS_LEFT) ? retreatWhenUnitsLeft : NEVER,
        keepOneAttackingLandUnit && fought.contains(Option.KEEP_ONE_ATTACKING_LAND_UNIT),
        attackerLossOrder,
        defenderLossOrder);
  }

  /** Sets up the calculator to fight the battle with these options, and returns what it got. */
  public BattleOddsOptions applyTo(
      final IBattleCalculator calc, final PendingBattleSetup battle, final GameData data) {
    final BattleOddsOptions options = forBattle(battle);
    calc.setRetreatAfterRound(options.retreatAfterRound());
    calc.setRetreatAfterXUnitsLeft(options.retreatWhenUnitsLeft());
    calc.setKeepOneAttackingLandUnit(options.keepOneAttackingLandUnit());
    calc.setAttackerOrderOfLosses(attackerOrderOfLosses(battle, data).orElse(null));
    calc.setDefenderOrderOfLosses(defenderOrderOfLosses(battle, data).orElse(null));
    return options;
  }

  /** The units a side loses with these options, as many as suggested. */
  public List<Unit> chooseKilled(
      final Side side,
      final PendingBattleSetup battle,
      final Collection<Unit> selectFrom,
      final List<Unit> suggested,
      final GameData data) {
    final boolean attacks = side == Side.OFFENSE;
    final Optional<String> order =
        attacks ? attackerOrderOfLosses(battle, data) : defenderOrderOfLosses(battle, data);
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      return FightRules.chooseKilled(
          selectFrom,
          suggested,
          attacks && forBattle(battle).keepOneAttackingLandUnit(),
          OrderOfLoss.getUnitListByOrderOfLoss(order.orElse(null), selectFrom, data));
    }
  }

  /** Whether the attacker retreats after that round. */
  public boolean isRetreatDue(
      final PendingBattleSetup battle, final int round, final Collection<Unit> unitsLeft) {
    final BattleOddsOptions options = forBattle(battle);
    return FightRules.isRetreatDue(
        round,
        unitsLeft,
        options.retreatAfterRound,
        options.retreatWhenUnitsLeft,
        options.retreatWhenOnlyAirLeft);
  }

  Optional<String> attackerOrderOfLosses(final PendingBattleSetup battle, final GameData data) {
    return orderOfLosses(
        attackerLossOrder,
        forBattle(battle).keepOneAttackingLandUnit(),
        battle.attacker(),
        battle.attackingUnits(),
        data);
  }

  Optional<String> defenderOrderOfLosses(final PendingBattleSetup battle, final GameData data) {
    return orderOfLosses(
        defenderLossOrder, false, battle.defender(), battle.defendingUnits(), data);
  }

  /**
   * The calculator loses the units an order of losses names before any other, so naming every other
   * type keeps the planes, or the tanks, until last. Cheapest first is what most players pick by
   * hand. Tanks are the land units that can blitz. An order of losses overrides keeping a land
   * unit, so with planes kept last one land unit is named after them.
   */
  private static Optional<String> orderOfLosses(
      final LossOrder lossOrder,
      final boolean keepOneLandUnit,
      final GamePlayer player,
      final Collection<Unit> units,
      final GameData data) {
    if (lossOrder == LossOrder.DEFAULT) {
      return Optional.empty();
    }
    final Predicate<Unit> keptLast =
        lossOrder == LossOrder.AIR_LAST
            ? Matches.unitIsAir()
            : Matches.unitIsLand().and(Matches.unitCanBlitz());
    final List<String> sections = new ArrayList<>();
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      final IntegerMap<UnitType> costs = new TuvCostsCalculator().getCostsForTuv(player);
      final List<UnitType> lostFirst = typesByCost(units, keptLast.negate(), costs);
      lostFirst.forEach(type -> sections.add(OrderOfLoss.OOL_ALL + section(type)));
      final Optional<UnitType> keptLand =
          lostFirst.stream().filter(Matches.unitTypeIsLand()).reduce((a, b) -> b);
      if (!sections.isEmpty()
          && keepOneLandUnit
          && keptLand.isPresent()
          && units.stream().filter(keptLast).noneMatch(Matches.unitIsLand())) {
        typesByCost(units, keptLast, costs)
            .forEach(type -> sections.add(OrderOfLoss.OOL_ALL + section(type)));
        sections.add("1" + section(keptLand.get()));
      }
    }
    return sections.isEmpty()
        ? Optional.empty()
        : Optional.of(String.join(String.valueOf(OrderOfLoss.OOL_SEPARATOR), sections));
  }

  private static List<UnitType> typesByCost(
      final Collection<Unit> units, final Predicate<Unit> match, final IntegerMap<UnitType> costs) {
    return units.stream()
        .filter(match)
        .map(Unit::getType)
        .distinct()
        .sorted(Comparator.comparingInt(costs::getInt))
        .toList();
  }

  private static String section(final UnitType type) {
    return OrderOfLoss.OOL_AMOUNT_DESCRIPTOR + type.getName();
  }

  public BattleOddsOptions toggled(final Option option) {
    return switch (option) {
      case RETREAT_WHEN_ONLY_AIR_LEFT -> withRetreatWhenOnlyAirLeft(!retreatWhenOnlyAirLeft);
      case KEEP_ONE_ATTACKING_LAND_UNIT -> withKeepOneAttackingLandUnit(!keepOneAttackingLandUnit);
      default -> throw new IllegalArgumentException(option + " is a menu, not a check box");
    };
  }
}
