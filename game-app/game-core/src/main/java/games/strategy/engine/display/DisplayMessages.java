package games.strategy.engine.display;

import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.framework.AbstractGame;
import games.strategy.engine.message.GameMessage;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.Die;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.AllArgsConstructor;

/** Sends what every node of the game shows as messages. */
@AllArgsConstructor
public class DisplayMessages implements IDisplay {
  private final Messengers messengers;

  private void send(final GameMessage message) {
    messengers.sendChannelMessage(AbstractGame.getDisplayChannel(), message);
  }

  @Override
  public void reportMessageToAll(
      final String message,
      final String title,
      final boolean doNotIncludeHost,
      final boolean doNotIncludeClients,
      final boolean doNotIncludeObservers) {
    send(
        new ReportMessageToAllMessage(
            message, title, doNotIncludeHost, doNotIncludeClients, doNotIncludeObservers));
  }

  @Override
  public void reportMessageToPlayers(
      final Collection<GamePlayer> playersToSendTo,
      final Collection<GamePlayer> butNotThesePlayers,
      final String message,
      final String title) {
    send(new ReportMessageToPlayersMessage(playersToSendTo, butNotThesePlayers, message, title));
  }

  @Override
  public void showBattle(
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
    send(
        new ShowBattleMessage(
            battleId,
            location,
            battleTitle,
            attackingUnits,
            defendingUnits,
            killedUnits,
            attackingWaitingToDie,
            defendingWaitingToDie,
            dependentUnits,
            attacker,
            defender,
            isAmphibious,
            battleType,
            amphibiousLandAttackers));
  }

  @Override
  public void listBattleSteps(final UUID battleId, final List<String> steps) {
    send(new ListBattleStepsMessage(battleId, steps));
  }

  @Override
  public void battleEnd(final UUID battleId, final String message) {
    send(new BattleEndMessage(battleId, message));
  }

  @Override
  public void casualtyNotification(
      final UUID battleId,
      final String step,
      final DiceRoll dice,
      final GamePlayer player,
      final Collection<Unit> killed,
      final Collection<Unit> damaged,
      final Map<Unit, Collection<Unit>> dependents) {
    send(
        new CasualtyNotificationMessage(battleId, step, dice, player, killed, damaged, dependents));
  }

  @Override
  public void deadUnitNotification(
      final UUID battleId,
      final GamePlayer player,
      final Collection<Unit> dead,
      final Map<Unit, Collection<Unit>> dependents) {
    send(new DeadUnitNotificationMessage(battleId, player, dead, dependents));
  }

  @Override
  public void changedUnitsNotification(
      final UUID battleId,
      final GamePlayer player,
      final Collection<Unit> removedUnits,
      final Collection<Unit> addedUnits,
      final Map<Unit, Collection<Unit>> dependents) {
    send(
        new ChangedUnitsNotificationMessage(
            battleId, player, removedUnits, addedUnits, dependents));
  }

  @Override
  public void bombingResults(final UUID battleId, final List<Die> dice, final int cost) {
    send(new BombingResultsMessage(battleId, dice, cost));
  }

  @Override
  public void notifyRetreat(
      final String shortMessage,
      final String message,
      final String step,
      final GamePlayer retreatingPlayer) {
    send(new NotifyRetreatMessage(shortMessage, message, step, retreatingPlayer));
  }

  @Override
  public void notifyRetreat(final UUID battleId, final Collection<Unit> retreating) {
    send(new NotifyUnitsRetreatingMessage(battleId, retreating));
  }

  @Override
  public void notifyDice(final DiceRoll dice, final String stepName) {
    send(new NotifyDiceMessage(dice, stepName));
  }

  @Override
  public void gotoBattleStep(final UUID battleId, final String step) {
    send(new GoToBattleStepMessage(battleId.toString(), step));
  }

  @Override
  public void shutDown() {
    throw new UnsupportedOperationException("Each node closes its own display");
  }
}
