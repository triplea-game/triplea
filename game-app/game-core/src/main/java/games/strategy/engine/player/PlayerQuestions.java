package games.strategy.engine.player;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkNotNull;

import com.google.common.base.Throwables;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.history.Event;
import games.strategy.engine.history.EventChild;
import games.strategy.engine.history.HistoryNode;
import games.strategy.engine.message.RemoteFailureException;
import games.strategy.triplea.ai.weak.WeakAi;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.delegate.data.CasualtyList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import org.triplea.java.collections.CollectionUtils;
import org.triplea.java.collections.IntegerMap;
import org.triplea.util.Tuple;

/**
 * How a delegate asks a player, eg: for casualties. An answer that isn't possible, or a player's
 * program that fails, doesn't stop the game.
 */
@UtilityClass
@Slf4j
public class PlayerQuestions {
  /**
   * Asks a player, and asks once more if the answer isn't possible or the player's program fails.
   * After that the game goes on with a default answer, and its history says so. The loss of the
   * connection to the player is no answer, and ends the question.
   *
   * @param topic What the answer is about, for the player and the history.
   * @param check Throws an exception with the reason if the player can't choose this answer.
   */
  public static <T> T ask(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final String topic,
      final Function<Player, T> question,
      final Consumer<T> check,
      final Supplier<T> defaultAnswer) {
    final Player remotePlayer =
        player.isNull() ? new WeakAi(player.getName()) : bridge.getRemotePlayer(player);
    for (int attempt = 0; attempt < 2; attempt++) {
      final T answer;
      try {
        answer = question.apply(remotePlayer);
      } catch (final RuntimeException e) {
        rethrowUnlessPlayersProgramFailed(e, player, topic);
        continue;
      }
      try {
        check.accept(answer);
        return answer;
      } catch (final RuntimeException e) {
        log.info("{} gave an impossible answer about {}", player.getName(), topic, e);
        reportError(
            remotePlayer,
            player,
            String.format("Your answer about %s isn't possible: %s", topic, e.getMessage()));
      }
    }
    addToHistory(
        bridge,
        String.format(
            "%s gave no possible answer about %s, so the default was taken",
            player.getName(), topic));
    return defaultAnswer.get();
  }

  private static void reportError(
      final Player remotePlayer, final GamePlayer player, final String error) {
    try {
      remotePlayer.reportError(error);
    } catch (final RuntimeException e) {
      rethrowUnlessPlayersProgramFailed(e, player, "an error");
    }
  }

  private static void rethrowUnlessPlayersProgramFailed(
      final RuntimeException e, final GamePlayer player, final String topic) {
    if (Throwables.getCausalChain(e).stream().noneMatch(RemoteFailureException.class::isInstance)) {
      throw e;
    }
    // Not a warning, which would show a dialog to the host
    log.info("The program of {} failed to handle {}", player.getName(), topic, e);
  }

  private static void addToHistory(final IDelegateBridge bridge, final String text) {
    final HistoryNode lastNode = bridge.getData().getHistory().getLastNode();
    if (lastNode instanceof Event || lastNode instanceof EventChild) {
      // A new event would take what follows from the current one, eg: a battle
      bridge.getHistoryWriter().addChildToEvent(text);
    } else {
      bridge.getHistoryWriter().startEvent(text);
    }
  }

  public static boolean askYesOrNo(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final String topic,
      final Predicate<Player> question) {
    return ask(bridge, player, topic, question::test, answer -> {}, () -> false);
  }

  @Nullable
  public static Territory whereShouldRocketsAttack(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final Collection<Territory> candidates,
      final @Nullable Territory from) {
    return chooseOneOrNone(
        bridge,
        player,
        "the target of rockets",
        remote -> remote.whereShouldRocketsAttack(candidates, from),
        candidates,
        () -> null);
  }

  /** Returns null if the player chooses no target. */
  @Nullable
  public static Unit whatShouldBomberBomb(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final Territory territory,
      final Collection<Unit> potentialTargets,
      final Collection<Unit> bombers) {
    return chooseOneOrNone(
        bridge,
        player,
        "what to bomb in " + territory.getName(),
        remote -> remote.whatShouldBomberBomb(territory, potentialTargets, bombers),
        potentialTargets,
        () -> CollectionUtils.getAny(potentialTargets));
  }

  /** For bombers that are on their way already, so that the player has to choose a target. */
  public static Unit whatMustBomberBomb(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final Territory territory,
      final Collection<Unit> potentialTargets,
      final Collection<Unit> bombers) {
    return ask(
        bridge,
        player,
        "what to bomb in " + territory.getName(),
        remote -> remote.whatShouldBomberBomb(territory, potentialTargets, bombers),
        target -> checkOffered(List.of(checkNotNull(target, "Choose a target")), potentialTargets),
        () -> CollectionUtils.getAny(potentialTargets));
  }

  /** Returns null if the player chooses no territory. */
  @Nullable
  public static Territory selectTerritoryForAirToLand(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final Collection<Territory> candidates,
      final Territory currentTerritory,
      final String unitMessage) {
    return chooseOneOrNone(
        bridge,
        player,
        "where air units land",
        remote -> remote.selectTerritoryForAirToLand(candidates, currentTerritory, unitMessage),
        candidates,
        () ->
            candidates.contains(currentTerritory)
                ? currentTerritory
                : CollectionUtils.getAny(candidates));
  }

  @Nullable
  public static Territory selectBombardingTerritory(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final Unit unit,
      final Territory unitTerritory,
      final Collection<Territory> territories,
      final boolean noneAvailable) {
    return chooseOneOrNone(
        bridge,
        player,
        "the target of a bombardment",
        remote -> remote.selectBombardingTerritory(unit, unitTerritory, territories, noneAvailable),
        territories,
        () -> null);
  }

  public static Optional<Territory> retreatQuery(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final @Nullable UUID battleId,
      final boolean submerge,
      final Territory battleTerritory,
      final Collection<Territory> possibleTerritories,
      final String message) {
    return Optional.ofNullable(
        chooseOneOrNone(
            bridge,
            player,
            "a retreat from " + battleTerritory.getName(),
            remote ->
                remote
                    .retreatQuery(battleId, submerge, battleTerritory, possibleTerritories, message)
                    .orElse(null),
            possibleTerritories,
            () -> null));
  }

  @Nullable
  private static <T> T chooseOneOrNone(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final String topic,
      final Function<Player, T> question,
      final Collection<T> offered,
      final Supplier<T> defaultAnswer) {
    return ask(
        bridge,
        player,
        topic,
        question,
        answer ->
            checkArgument(
                answer == null || offered.contains(answer), "%s is not among the choices", answer),
        defaultAnswer);
  }

  public static Collection<Unit> getNumberOfFightersToMoveToNewCarrier(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final Collection<Unit> fightersThatCanBeMoved,
      final Territory from) {
    return selectUnits(
        bridge,
        player,
        "fighters for a new carrier",
        remote -> remote.getNumberOfFightersToMoveToNewCarrier(fightersThatCanBeMoved, from),
        fightersThatCanBeMoved,
        fightersThatCanBeMoved.size());
  }

  public static Collection<Unit> selectUnitsQuery(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final Territory current,
      final Collection<Unit> possible,
      final int maxUnits,
      final String message) {
    return selectUnits(
        bridge,
        player,
        "units in " + current.getName(),
        remote -> remote.selectUnitsQuery(current, possible, message),
        possible,
        maxUnits);
  }

  private static Collection<Unit> selectUnits(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final String topic,
      final Function<Player, Collection<Unit>> question,
      final Collection<Unit> possible,
      final int maxUnits) {
    return ask(
        bridge,
        player,
        topic,
        // A player may answer null for no units
        remote -> Optional.ofNullable(question.apply(remote)).orElse(List.of()),
        units -> {
          checkOffered(units, possible);
          checkArgument(units.size() <= maxUnits, "Choose at most %s units", maxUnits);
        },
        List::of);
  }

  /**
   * @param check Throws an exception with the reason if the player may not choose these.
   */
  public static CasualtyDetails selectCasualties(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final Collection<Unit> selectFrom,
      final Map<Unit, Collection<Unit>> dependents,
      final int count,
      final String message,
      final DiceRoll dice,
      final Collection<Unit> friendlyUnits,
      final Collection<Unit> enemyUnits,
      final CasualtyList defaultCasualties,
      final @Nullable UUID battleId,
      final Territory battlesite,
      final boolean allowMultipleHitsPerUnit,
      final Consumer<CasualtyDetails> check) {
    final CasualtyDetails casualties =
        ask(
            bridge,
            player,
            "casualties",
            remote ->
                remote.selectCasualties(
                    selectFrom,
                    dependents,
                    count,
                    message,
                    dice,
                    player,
                    friendlyUnits,
                    enemyUnits,
                    false,
                    List.of(),
                    defaultCasualties,
                    battleId,
                    battlesite,
                    allowMultipleHitsPerUnit),
            check,
            () -> new CasualtyDetails(defaultCasualties, true));
    if (!allowMultipleHitsPerUnit) {
      casualties.getDamaged().clear();
    }
    return casualties;
  }

  /**
   * Lets a player choose dice, from 0 to one less than the number of sides.
   *
   * @param realDice Rolls the dice if the player's choice isn't possible.
   */
  public static int[] selectFixedDice(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final int numDice,
      final int hitAt,
      final String title,
      final int diceSides,
      final Supplier<int[]> realDice) {
    return ask(
        bridge,
        player,
        "dice",
        remote -> remote.selectFixedDice(numDice, hitAt, title, diceSides),
        dice -> {
          checkArgument(dice.length == numDice, "Choose %s dice", numDice);
          checkArgument(
              Arrays.stream(dice).allMatch(die -> die >= 0 && die < diceSides),
              "A die has %s sides",
              diceSides);
        },
        realDice);
  }

  /**
   * Returns null if no unit scrambles.
   *
   * @param check Throws an exception with the reason if these units may not scramble together.
   */
  @Nullable
  public static Map<Territory, Collection<Unit>> scrambleUnitsQuery(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final Territory scrambleTo,
      final Map<Territory, Tuple<Collection<Unit>, Collection<Unit>>> possibleScramblers,
      final Consumer<Map<Territory, Collection<Unit>>> check) {
    return ask(
        bridge,
        player,
        "units that scramble to " + scrambleTo.getName(),
        remote -> remote.scrambleUnitsQuery(scrambleTo, possibleScramblers),
        scrambled -> {
          if (scrambled != null) {
            scrambled.forEach(
                (from, units) -> {
                  final var offered = possibleScramblers.get(from);
                  checkOffered(units, offered == null ? List.of() : offered.getSecond());
                });
            check.accept(scrambled);
          }
        },
        () -> null);
  }

  /**
   * Returns null if there are no attacks.
   *
   * @param tokens What the player can spend on attacks.
   */
  @Nullable
  public static Map<Territory, Map<Unit, IntegerMap<Resource>>> selectKamikazeSuicideAttacks(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final Map<Territory, Collection<Unit>> possibleUnitsToAttack,
      final IntegerMap<Resource> tokens) {
    return ask(
        bridge,
        player,
        "suicide attacks",
        remote -> remote.selectKamikazeSuicideAttacks(possibleUnitsToAttack),
        attacks -> {
          if (attacks != null) {
            checkAttacks(attacks, possibleUnitsToAttack, tokens);
          }
        },
        () -> null);
  }

  private static void checkAttacks(
      final Map<Territory, Map<Unit, IntegerMap<Resource>>> attacks,
      final Map<Territory, Collection<Unit>> possibleUnitsToAttack,
      final IntegerMap<Resource> tokens) {
    final IntegerMap<Resource> tokensLeft = new IntegerMap<>(tokens);
    attacks.forEach(
        (territory, attacksByUnit) -> {
          checkOffered(
              attacksByUnit.keySet(), possibleUnitsToAttack.getOrDefault(territory, List.of()));
          for (final IntegerMap<Resource> spent : attacksByUnit.values()) {
            checkArgument(spent.isPositive(), "Negative number of attacks");
            tokensLeft.subtract(spent);
            checkArgument(tokensLeft.isPositive(), "Not enough resources for that many attacks");
          }
        });
  }

  public static Tuple<Territory, Set<Unit>> pickTerritoryAndUnits(
      final IDelegateBridge bridge,
      final GamePlayer player,
      final List<Territory> territoryChoices,
      final List<Unit> unitChoices,
      final int unitsPerPick) {
    final int unitCount = Math.min(unitsPerPick, unitChoices.size());
    return ask(
        bridge,
        player,
        "a territory and units",
        remote -> remote.pickTerritoryAndUnits(territoryChoices, unitChoices, unitsPerPick),
        pick -> {
          checkArgument(territoryChoices.contains(pick.getFirst()), "Choose another territory");
          checkOffered(pick.getSecond(), unitChoices);
          checkArgument(pick.getSecond().size() == unitCount, "Choose %s units", unitCount);
        },
        () -> Tuple.of(territoryChoices.get(0), Set.copyOf(unitChoices.subList(0, unitCount))));
  }

  private static void checkOffered(final Collection<Unit> units, final Collection<Unit> offered) {
    final Set<Unit> distinctUnits = new HashSet<>(units);
    checkArgument(distinctUnits.size() == units.size(), "A unit was chosen twice");
    checkArgument(
        new HashSet<>(offered).containsAll(distinctUnits), "A unit is not among the choices");
  }
}
