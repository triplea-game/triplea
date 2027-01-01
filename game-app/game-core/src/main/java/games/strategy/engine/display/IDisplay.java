package games.strategy.engine.display;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IChannelSubscriber;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.DiceRollData;
import games.strategy.engine.message.wire.DiceRollData.DieRollData;
import games.strategy.engine.message.wire.EntityRef;
import games.strategy.engine.message.wire.UnitDependents;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.Die;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import lombok.AllArgsConstructor;
import org.triplea.java.RemoveOnNextMajorRelease;

/**
 * A Display is a view of the game. Displays listen on the display channel for game events. A
 * Display may interact with many {@link games.strategy.engine.player.Player}s.
 */
public interface IDisplay extends IChannelSubscriber {
  static void registerHandlers(final Messengers messengers, final GameData gameData) {
    messengers.registerAction(ReportMessageToAllMessage.TYPE, ReportMessageToAllMessage::accept);
    messengers.registerAction(ListBattleStepsMessage.TYPE, ListBattleStepsMessage::accept);
    messengers.registerAction(BattleEndMessage.TYPE, BattleEndMessage::accept);
    messengers.registerAction(BombingResultsMessage.TYPE, BombingResultsMessage::accept);
    messengers.registerAction(NotifyDiceMessage.TYPE, NotifyDiceMessage::accept);
    messengers.registerAction(GoToBattleStepMessage.TYPE, GoToBattleStepMessage::accept);
    messengers.registerAction(
        ReportMessageToPlayersMessage.TYPE,
        (final ReportMessageToPlayersMessage message, final IDisplay display) ->
            message.accept(display, gameData));
    messengers.registerAction(
        ShowBattleMessage.TYPE,
        (final ShowBattleMessage message, final IDisplay display) ->
            message.accept(display, gameData));
    messengers.registerAction(
        CasualtyNotificationMessage.TYPE,
        (final CasualtyNotificationMessage message, final IDisplay display) ->
            message.accept(display, gameData));
    messengers.registerAction(
        DeadUnitNotificationMessage.TYPE,
        (final DeadUnitNotificationMessage message, final IDisplay display) ->
            message.accept(display, gameData));
    messengers.registerAction(
        ChangedUnitsNotificationMessage.TYPE,
        (final ChangedUnitsNotificationMessage message, final IDisplay display) ->
            message.accept(display, gameData));
    messengers.registerAction(
        NotifyRetreatMessage.TYPE,
        (final NotifyRetreatMessage message, final IDisplay display) ->
            message.accept(display, gameData));
    messengers.registerAction(
        NotifyUnitsRetreatingMessage.TYPE,
        (final NotifyUnitsRetreatingMessage message, final IDisplay display) ->
            message.accept(display, gameData));
  }

  /**
   * Sends a message to all TripleAFrame that have joined the game, possibly including observers.
   */
  @RemoteActionCode(10)
  void reportMessageToAll(
      String message,
      String title,
      boolean doNotIncludeHost,
      boolean doNotIncludeClients,
      boolean doNotIncludeObservers);

  @AllArgsConstructor
  class ReportMessageToAllMessage implements GameMessage {
    public static final GameMessageType<ReportMessageToAllMessage> TYPE =
        GameMessageType.of(
            "display.reportMessageToAll", SenderRule.ENGINE, ReportMessageToAllMessage.class);

    private final String message;
    private final String title;
    private final boolean doNotIncludeHost;
    private final boolean doNotIncludeClients;
    private final boolean doNotIncludeObservers;

    public void accept(final IDisplay display) {
      display.reportMessageToAll(
          message, title, doNotIncludeHost, doNotIncludeClients, doNotIncludeObservers);
    }
  }

  /**
   * Sends a message to all TripleAFrame's that are playing AND are controlling one or more of the
   * players listed but NOT any of the players listed as butNotThesePlayers. (No message to any
   * observers or players not in the list.)
   */
  @RemoteActionCode(11)
  void reportMessageToPlayers(
      Collection<GamePlayer> playersToSendTo,
      Collection<GamePlayer> butNotThesePlayers,
      String message,
      String title);

  /**
   * Display info about the battle. This is the first message to be displayed in a battle.
   *
   * @param battleId - a unique id for the battle
   * @param location - where the battle occurs
   * @param battleTitle - the title of the battle
   * @param attackingUnits - attacking units
   * @param defendingUnits - defending units
   * @param killedUnits - killed units
   * @param dependentUnits - unit dependencies, maps Unit->Collection of units
   * @param attacker - PlayerId of attacker
   * @param defender - PlayerId of defender
   */
  @RemoteActionCode(12)
  @RemoveOnNextMajorRelease(
      "Remove isAmphibious, amphibiousLandAttackers, dependentUnits, and battleTitle")
  void showBattle(
      UUID battleId,
      Territory location,
      String battleTitle,
      Collection<Unit> attackingUnits,
      Collection<Unit> defendingUnits,
      Collection<Unit> killedUnits,
      Collection<Unit> attackingWaitingToDie,
      Collection<Unit> defendingWaitingToDie,
      Map<Unit, Collection<Unit>> dependentUnits,
      GamePlayer attacker,
      GamePlayer defender,
      boolean isAmphibious,
      BattleType battleType,
      Collection<Unit> amphibiousLandAttackers);

  /**
   * Displays the steps for the specified battle.
   *
   * @param battleId - the battle we are listing steps for.
   * @param steps - a collection of strings denoting all steps in the battle
   */
  @RemoteActionCode(6)
  void listBattleSteps(UUID battleId, List<String> steps);

  /** The given battle has ended. */
  @RemoteActionCode(0)
  void battleEnd(UUID battleId, String message);

  /** Notify that the casualties occurred. */
  @RemoteActionCode(2)
  void casualtyNotification(
      UUID battleId,
      String step,
      DiceRoll dice,
      GamePlayer player,
      Collection<Unit> killed,
      Collection<Unit> damaged,
      Map<Unit, Collection<Unit>> dependents);

  /** Notify that the casualties occurred, and only the casualty. */
  @RemoteActionCode(4)
  void deadUnitNotification(
      UUID battleId,
      GamePlayer player,
      Collection<Unit> dead,
      Map<Unit, Collection<Unit>> dependents);

  @RemoteActionCode(3)
  void changedUnitsNotification(
      UUID battleId,
      GamePlayer player,
      Collection<Unit> removedUnits,
      Collection<Unit> addedUnits,
      Map<Unit, Collection<Unit>> dependents);

  /** Notification of the results of a bombing raid. */
  @RemoteActionCode(1)
  void bombingResults(UUID battleId, List<Die> dice, int cost);

  class BombingResultsMessage implements GameMessage {
    public static final GameMessageType<IDisplay.BombingResultsMessage> TYPE =
        GameMessageType.of(
            "display.bombingResults", SenderRule.ENGINE, IDisplay.BombingResultsMessage.class);

    private final String battleId;
    private final List<DieRollData> diceData;
    private final Integer cost;

    public BombingResultsMessage(final UUID battleId, final List<Die> dice, final int cost) {
      this.battleId = battleId.toString();
      this.diceData = DieRollData.of(dice);
      this.cost = cost;
    }

    public void accept(final IDisplay display) {
      display.bombingResults(UUID.fromString(battleId), DieRollData.toDice(diceData), cost);
    }
  }

  /** Notify that the given player has retreated some or all of his units. */
  @RemoteActionCode(9)
  void notifyRetreat(String shortMessage, String message, String step, GamePlayer retreatingPlayer);

  class NotifyRetreatMessage implements GameMessage {
    public static final GameMessageType<NotifyRetreatMessage> TYPE =
        GameMessageType.of("display.notifyRetreat", SenderRule.ENGINE, NotifyRetreatMessage.class);

    private final String shortMessage;
    private final String message;
    private final String step;
    private final EntityRef retreatingPlayer;

    public NotifyRetreatMessage(
        final String shortMessage,
        final String message,
        final String step,
        final GamePlayer retreatingPlayer) {
      this.shortMessage = shortMessage;
      this.message = message;
      this.step = step;
      this.retreatingPlayer = EntityRef.of(retreatingPlayer);
    }

    public void accept(final IDisplay display, final GameData gameData) {
      display.notifyRetreat(shortMessage, message, step, retreatingPlayer.resolvePlayer(gameData));
    }
  }

  @RemoteActionCode(8)
  void notifyRetreat(UUID battleId, Collection<Unit> retreating);

  class NotifyUnitsRetreatingMessage implements GameMessage {
    public static final GameMessageType<NotifyUnitsRetreatingMessage> TYPE =
        GameMessageType.of(
            "display.notifyUnitsRetreating", SenderRule.ENGINE, NotifyUnitsRetreatingMessage.class);

    private final String battleId;
    private final List<EntityRef> retreatingUnits;

    public NotifyUnitsRetreatingMessage(
        final UUID battleId, final Collection<Unit> retreatingUnits) {
      this.battleId = battleId.toString();
      this.retreatingUnits = EntityRef.ofUnits(retreatingUnits);
    }

    public void accept(final IDisplay display, final GameData gameData) {
      display.notifyRetreat(
          UUID.fromString(battleId), EntityRef.resolveUnits(retreatingUnits, gameData));
    }
  }

  /** Show dice for the given battle and step. */
  @RemoteActionCode(7)
  void notifyDice(DiceRoll dice, String stepName);

  class NotifyDiceMessage implements GameMessage {
    public static final GameMessageType<NotifyDiceMessage> TYPE =
        GameMessageType.of("display.notifyDice", SenderRule.ENGINE, NotifyDiceMessage.class);

    private final String stepName;
    private final DiceRollData dice;

    public NotifyDiceMessage(final DiceRoll dice, final String stepName) {
      this.stepName = stepName;
      this.dice = new DiceRollData(dice);
    }

    public void accept(final IDisplay display) {
      display.notifyDice(dice.toDiceRoll(), stepName);
    }
  }

  @RemoteActionCode(5)
  void gotoBattleStep(UUID battleId, String step);

  @AllArgsConstructor
  class GoToBattleStepMessage implements GameMessage {
    public static final GameMessageType<GoToBattleStepMessage> TYPE =
        GameMessageType.of(
            "display.goToBattleStep", SenderRule.ENGINE, GoToBattleStepMessage.class);

    private final String battleStepUuid;
    private final String battleStepName;

    public void accept(final IDisplay display) {
      display.gotoBattleStep(UUID.fromString(battleStepUuid), battleStepName);
    }
  }

  @RemoteActionCode(13)
  void shutDown();

  class ReportMessageToPlayersMessage implements GameMessage {
    public static final GameMessageType<ReportMessageToPlayersMessage> TYPE =
        GameMessageType.of(
            "display.reportMessageToPlayers",
            SenderRule.ENGINE,
            ReportMessageToPlayersMessage.class);

    private final List<EntityRef> playersToSendTo;
    @Nullable private final List<EntityRef> butNotThesePlayers;
    private final String message;
    private final String title;

    public ReportMessageToPlayersMessage(
        final Collection<GamePlayer> playersToSendTo,
        @Nullable final Collection<GamePlayer> butNotThesePlayers,
        final String message,
        final String title) {
      this.playersToSendTo = EntityRef.ofPlayers(playersToSendTo);
      this.butNotThesePlayers = EntityRef.ofPlayers(butNotThesePlayers);
      this.message = message;
      this.title = title;
    }

    public void accept(final IDisplay display, final GameData gameData) {
      display.reportMessageToPlayers(
          EntityRef.resolvePlayers(playersToSendTo, gameData),
          EntityRef.resolvePlayers(butNotThesePlayers, gameData),
          message,
          title);
    }
  }

  class ShowBattleMessage implements GameMessage {
    public static final GameMessageType<ShowBattleMessage> TYPE =
        GameMessageType.of("display.showBattle", SenderRule.ENGINE, ShowBattleMessage.class);

    private final String battleId;
    private final EntityRef location;
    private final String battleTitle;
    private final List<EntityRef> attackingUnits;
    private final List<EntityRef> defendingUnits;
    private final List<EntityRef> killedUnits;
    private final List<EntityRef> attackingWaitingToDie;
    private final List<EntityRef> defendingWaitingToDie;
    private final List<UnitDependents> dependentUnits;
    private final EntityRef attacker;
    private final EntityRef defender;
    private final boolean isAmphibious;
    private final String battleType;
    private final List<EntityRef> amphibiousLandAttackers;

    public ShowBattleMessage(
        final UUID battleId,
        final Territory location,
        final String battleTitle,
        final Collection<Unit> attackingUnits,
        final Collection<Unit> defendingUnits,
        final Collection<Unit> killedUnits,
        final Collection<Unit> attackingWaitingToDie,
        final Collection<Unit> defendingWaitingToDie,
        final Map<Unit, Collection<Unit>> dependentUnits,
        final GamePlayer attacker,
        final GamePlayer defender,
        final boolean isAmphibious,
        final BattleType battleType,
        final Collection<Unit> amphibiousLandAttackers) {
      this.battleId = battleId.toString();
      this.location = EntityRef.of(location);
      this.battleTitle = battleTitle;
      this.attackingUnits = EntityRef.ofUnits(attackingUnits);
      this.defendingUnits = EntityRef.ofUnits(defendingUnits);
      this.killedUnits = EntityRef.ofUnits(killedUnits);
      this.attackingWaitingToDie = EntityRef.ofUnits(attackingWaitingToDie);
      this.defendingWaitingToDie = EntityRef.ofUnits(defendingWaitingToDie);
      this.dependentUnits = UnitDependents.of(dependentUnits);
      this.attacker = EntityRef.of(attacker);
      this.defender = EntityRef.of(defender);
      this.isAmphibious = isAmphibious;
      this.battleType = battleType.name();
      this.amphibiousLandAttackers = EntityRef.ofUnits(amphibiousLandAttackers);
    }

    public void accept(final IDisplay display, final GameData gameData) {
      display.showBattle(
          UUID.fromString(battleId),
          location.resolveTerritory(gameData),
          battleTitle,
          EntityRef.resolveUnits(attackingUnits, gameData),
          EntityRef.resolveUnits(defendingUnits, gameData),
          EntityRef.resolveUnits(killedUnits, gameData),
          EntityRef.resolveUnits(attackingWaitingToDie, gameData),
          EntityRef.resolveUnits(defendingWaitingToDie, gameData),
          UnitDependents.resolve(dependentUnits, gameData),
          attacker.resolvePlayer(gameData),
          defender.resolvePlayer(gameData),
          isAmphibious,
          BattleType.valueOf(battleType),
          EntityRef.resolveUnits(amphibiousLandAttackers, gameData));
    }
  }

  class ListBattleStepsMessage implements GameMessage {
    public static final GameMessageType<ListBattleStepsMessage> TYPE =
        GameMessageType.of(
            "display.listBattleSteps", SenderRule.ENGINE, ListBattleStepsMessage.class);

    private final String battleId;
    private final List<String> steps;

    public ListBattleStepsMessage(final UUID battleId, final List<String> steps) {
      this.battleId = battleId.toString();
      this.steps = List.copyOf(steps);
    }

    public void accept(final IDisplay display) {
      display.listBattleSteps(UUID.fromString(battleId), steps);
    }
  }

  class BattleEndMessage implements GameMessage {
    public static final GameMessageType<BattleEndMessage> TYPE =
        GameMessageType.of("display.battleEnd", SenderRule.ENGINE, BattleEndMessage.class);

    private final String battleId;
    private final String message;

    public BattleEndMessage(final UUID battleId, final String message) {
      this.battleId = battleId.toString();
      this.message = message;
    }

    public void accept(final IDisplay display) {
      display.battleEnd(UUID.fromString(battleId), message);
    }
  }

  class CasualtyNotificationMessage implements GameMessage {
    public static final GameMessageType<CasualtyNotificationMessage> TYPE =
        GameMessageType.of(
            "display.casualtyNotification", SenderRule.ENGINE, CasualtyNotificationMessage.class);

    private final String battleId;
    private final String step;
    private final DiceRollData dice;
    private final EntityRef player;
    private final List<EntityRef> killed;
    private final List<EntityRef> damaged;
    private final List<UnitDependents> dependents;

    public CasualtyNotificationMessage(
        final UUID battleId,
        final String step,
        final DiceRoll dice,
        final GamePlayer player,
        final Collection<Unit> killed,
        final Collection<Unit> damaged,
        final Map<Unit, Collection<Unit>> dependents) {
      this.battleId = battleId.toString();
      this.step = step;
      this.dice = new DiceRollData(dice);
      this.player = EntityRef.of(player);
      this.killed = EntityRef.ofUnits(killed);
      this.damaged = EntityRef.ofUnits(damaged);
      this.dependents = UnitDependents.of(dependents);
    }

    public void accept(final IDisplay display, final GameData gameData) {
      display.casualtyNotification(
          UUID.fromString(battleId),
          step,
          dice.toDiceRoll(),
          player.resolvePlayer(gameData),
          EntityRef.resolveUnits(killed, gameData),
          EntityRef.resolveUnits(damaged, gameData),
          UnitDependents.resolve(dependents, gameData));
    }
  }

  class DeadUnitNotificationMessage implements GameMessage {
    public static final GameMessageType<DeadUnitNotificationMessage> TYPE =
        GameMessageType.of(
            "display.deadUnitNotification", SenderRule.ENGINE, DeadUnitNotificationMessage.class);

    private final String battleId;
    private final EntityRef player;
    private final List<EntityRef> dead;
    private final List<UnitDependents> dependents;

    public DeadUnitNotificationMessage(
        final UUID battleId,
        final GamePlayer player,
        final Collection<Unit> dead,
        final Map<Unit, Collection<Unit>> dependents) {
      this.battleId = battleId.toString();
      this.player = EntityRef.of(player);
      this.dead = EntityRef.ofUnits(dead);
      this.dependents = UnitDependents.of(dependents);
    }

    public void accept(final IDisplay display, final GameData gameData) {
      display.deadUnitNotification(
          UUID.fromString(battleId),
          player.resolvePlayer(gameData),
          EntityRef.resolveUnits(dead, gameData),
          UnitDependents.resolve(dependents, gameData));
    }
  }

  class ChangedUnitsNotificationMessage implements GameMessage {
    public static final GameMessageType<ChangedUnitsNotificationMessage> TYPE =
        GameMessageType.of(
            "display.changedUnitsNotification",
            SenderRule.ENGINE,
            ChangedUnitsNotificationMessage.class);

    private final String battleId;
    private final EntityRef player;
    private final List<EntityRef> removedUnits;
    @Nullable private final List<EntityRef> addedUnits;
    @Nullable private final List<UnitDependents> dependents;

    public ChangedUnitsNotificationMessage(
        final UUID battleId,
        final GamePlayer player,
        final Collection<Unit> removedUnits,
        @Nullable final Collection<Unit> addedUnits,
        @Nullable final Map<Unit, Collection<Unit>> dependents) {
      this.battleId = battleId.toString();
      this.player = EntityRef.of(player);
      this.removedUnits = EntityRef.ofUnits(removedUnits);
      this.addedUnits = EntityRef.ofUnits(addedUnits);
      this.dependents = UnitDependents.of(dependents);
    }

    public void accept(final IDisplay display, final GameData gameData) {
      display.changedUnitsNotification(
          UUID.fromString(battleId),
          player.resolvePlayer(gameData),
          EntityRef.resolveUnits(removedUnits, gameData),
          EntityRef.resolveUnits(addedUnits, gameData),
          UnitDependents.resolve(dependents, gameData));
    }
  }
}
