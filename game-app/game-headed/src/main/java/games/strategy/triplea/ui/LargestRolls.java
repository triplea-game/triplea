package games.strategy.triplea.ui;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.TransportTracker;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.data.CasualtyList;
import games.strategy.triplea.ui.panels.map.BattleCard.LargestRoll;
import games.strategy.triplea.ui.panels.map.BattleCard.UnitStrength;
import games.strategy.triplea.ui.panels.map.BattleQuestion;
import games.strategy.triplea.ui.panels.map.BattleQuestion.Answer;
import games.strategy.triplea.ui.panels.map.BattleQuestion.AnswerKind;
import games.strategy.triplea.ui.panels.map.LossSelection;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import lombok.AllArgsConstructor;

/** Works out from the units in a battle how much its card may have to show at once. */
@AllArgsConstructor
final class LargestRolls {
  private final GameData data;
  private final BattleType battleType;
  private final Territory territory;

  /** The sides that the player at this computer decides for. */
  private final Set<Side> askedSides;

  private final BattleStrengths strengths;

  List<LargestRoll> of(
      final GamePlayer attacker,
      final Collection<Unit> attackingUnits,
      final GamePlayer defender,
      final Collection<Unit> defendingUnits) {
    try (GameData.Unlocker ignored = data.acquireReadLock()) {
      final List<Unit> attackers = strengths.withoutBystanders(Side.OFFENSE, attackingUnits);
      final List<Unit> defenders = strengths.withoutBystanders(Side.DEFENSE, defendingUnits);
      if (battleType == BattleType.BOMBING_RAID) {
        return List.of(
            roll(Side.DEFENSE, Map.of(1, attackers.size()), attacker, attackers, List.of()),
            roll(Side.OFFENSE, Map.of(0, attackers.size()), defender, List.of(), List.of()));
      }
      final Map<Integer, Integer> attackDice = dice(Side.OFFENSE, attackers, defenders);
      final Map<Integer, Integer> defenseDice = dice(Side.DEFENSE, defenders, attackers);
      final List<BattleQuestion> dives = new ArrayList<>();
      if (canBeAskedToDive(Side.OFFENSE, attackers) || canBeAskedToDive(Side.DEFENSE, defenders)) {
        dives.add(dive(attacker, defender));
      }
      final List<BattleQuestion> afterRound = new ArrayList<>(dives);
      if (askedSides.contains(Side.OFFENSE)) {
        afterRound.add(retreat(attacker));
      }
      if (askedSides.contains(Side.DEFENSE) && battleType.isAirBattle()) {
        afterRound.add(retreat(defender));
      }
      // the last roll of a round is the attacker's when only subs, or nobody, can fire back
      final boolean attackCanBeLast =
          territory.isWater()
              || battleType.isAirBattle()
              || defenders.stream()
                  .anyMatch(unit -> unit.getUnitAttachment().getDefense(unit.getOwner()) <= 0);
      return List.of(
          roll(Side.DEFENSE, defenseDice, attacker, attackers, afterRound),
          roll(
              Side.OFFENSE, attackDice, defender, defenders, attackCanBeLast ? afterRound : dives));
    }
  }

  private List<Unit> withCargo(final List<Unit> units) {
    final List<Unit> withCargo = new ArrayList<>(units);
    if (territory.isWater()) {
      final Map<Unit, Collection<Unit>> cargo =
          TransportTracker.getTransportingInTerritory(territory);
      units.forEach(unit -> withCargo.addAll(cargo.getOrDefault(unit, List.of())));
    }
    return withCargo;
  }

  private LargestRoll roll(
      final Side side,
      final Map<Integer, Integer> dice,
      final GamePlayer target,
      final List<Unit> targets,
      final List<BattleQuestion> otherQuestions) {
    final List<BattleQuestion> questions = new ArrayList<>(otherQuestions);
    if (askedSides.contains(side)) {
      questions.add(
          BattleQuestion.builder()
              .answer(answer("calc.BattleCardDrawer.continue", AnswerKind.MAIN))
              .build());
    }
    if (askedSides.contains(side.getOpposite()) && !targets.isEmpty()) {
      questions.add(losses(side.getOpposite(), dice, target, targets));
    }
    return new LargestRoll(side, dice, withCargo(targets), questions);
  }

  private BattleQuestion losses(
      final Side side,
      final Map<Integer, Integer> dice,
      final GamePlayer player,
      final List<Unit> units) {
    final int hits = Math.max(1, dice.values().stream().mapToInt(i -> i).sum());
    final LossSelection losses =
        new LossSelection(
            units,
            TransportTracker.getTransportingInTerritory(territory),
            hits,
            player,
            new CasualtyList(),
            true);
    losses.setStrengthsWithout(killed -> strengths.of(side, units, List.of(), true));
    return BattleQuestion.builder()
        .side(side)
        .losses(losses)
        .answer(answer("calc.BattleCardDrawer.ok", AnswerKind.MAIN))
        .answer(answer("calc.BattleCardDrawer.fightToTheEnd", AnswerKind.FIGHT_TO_THE_END))
        .build();
  }

  private boolean canBeAskedToDive(final Side side, final List<Unit> units) {
    return territory.isWater()
        && askedSides.contains(side)
        && units.stream().anyMatch(Matches.unitCanEvade());
  }

  private static BattleQuestion dive(final GamePlayer attacker, final GamePlayer defender) {
    final String longestName =
        attacker.getName().length() > defender.getName().length()
            ? attacker.getName()
            : defender.getName();
    return BattleQuestion.builder()
        .text(I18n.text("calc.BattleCardDrawer.diveQuestion", longestName))
        .answer(answer("calc.BattleCardDrawer.stay", AnswerKind.MAIN))
        .answer(answer("calc.BattleCardDrawer.dive", AnswerKind.LEAVE))
        .build();
  }

  private BattleQuestion retreat(final GamePlayer player) {
    final Territory longestName =
        data.getMap().getNeighbors(territory).stream()
            .max(Comparator.comparingInt(neighbor -> neighbor.getName().length()))
            .orElse(territory);
    return BattleQuestion.builder()
        .side(Side.OFFENSE)
        .text(player.getName() + ' ' + I18n.text("actions.BattleDisplay.retreatQuestion"))
        .destinations(List.of(longestName, longestName))
        .destination(longestName)
        .answer(answer("calc.BattleCardDrawer.fightOn", AnswerKind.MAIN))
        .answer(
            new Answer(
                I18n.text("actions.BattleDisplay.retreatTo", longestName.getName()),
                AnswerKind.LEAVE,
                () -> {}))
        .answer(answer("calc.BattleCardDrawer.fightToTheEnd", AnswerKind.FIGHT_TO_THE_END))
        .build();
  }

  private static Answer answer(final String key, final AnswerKind kind) {
    return new Answer(I18n.text(key), kind, () -> {});
  }

  /** By the number they hit at, also the one of units that lose their support in the battle. */
  private Map<Integer, Integer> dice(
      final Side side, final List<Unit> units, final List<Unit> enemies) {
    final Map<Integer, Integer> dice = dice(strengths.of(side, units, enemies, true));
    dice(strengths.of(side, units, enemies, false))
        .forEach((power, count) -> dice.merge(power, count, Math::max));
    final int mostAtOnce =
        strengths.withFewerBoosts(side, units, enemies).stream()
            .mapToInt(left -> dice(left).size())
            .max()
            .orElse(0);
    return dice.entrySet().stream()
        .sorted(Map.Entry.<Integer, Integer>comparingByValue().reversed())
        .limit(mostAtOnce)
        .collect(
            Collectors.toMap(
                Map.Entry::getKey, Map.Entry::getValue, (first, second) -> first, TreeMap::new));
  }

  private static Map<Integer, Integer> dice(final Map<Unit, UnitStrength> strengths) {
    final Map<Integer, Integer> dice = new TreeMap<>();
    strengths.values().stream()
        .filter(strength -> strength.hitsAt() > 0)
        .forEach(strength -> dice.merge(strength.hitsAt(), strength.rolls(), Integer::sum));
    return dice;
  }
}
