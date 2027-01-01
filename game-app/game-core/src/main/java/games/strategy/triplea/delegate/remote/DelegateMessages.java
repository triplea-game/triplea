package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.IRemote;
import games.strategy.engine.message.RemoteName;
import games.strategy.net.Messengers;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** Sends the calls of a player to a delegate as messages. */
@AllArgsConstructor(access = AccessLevel.PACKAGE)
@Getter(AccessLevel.PACKAGE)
public abstract class DelegateMessages implements IRemote {
  private final RemoteName delegate;
  private final Messengers messengers;

  /** The game of this node, in which it looks up what a reply names. */
  private final GameData gameData;

  <R extends GameMessage> R ask(final GameMessage request, final GameMessageType<R> replyType) {
    return messengers.invokeRemoteMessage(delegate, request, replyType);
  }

  /** Registers the messages between the players and the delegates. */
  public static void registerHandlers(final Messengers messengers, final GameData gameData) {
    IAbstractForumPosterDelegate.registerHandlers(messengers);
    IAbstractMoveDelegate.registerHandlers(messengers);
    IAbstractPlaceDelegate.registerHandlers(messengers, gameData);
    IBattleDelegate.registerHandlers(messengers, gameData);
    IEditDelegate.registerHandlers(messengers, gameData);
    IMoveDelegate.registerHandlers(messengers, gameData);
    IPoliticsDelegate.registerHandlers(messengers, gameData);
    IPurchaseDelegate.registerHandlers(messengers, gameData);
    ITechDelegate.registerHandlers(messengers, gameData);
    IUserActionDelegate.registerHandlers(messengers, gameData);
  }

  /** Returns what sends each call to the delegate, with the interface that the name declares. */
  public static IRemote to(
      final RemoteName delegate, final Messengers messengers, final GameData gameData) {
    final Class<?> type = delegate.getClazz();
    if (type == IBattleDelegate.class) {
      return new BattleDelegateMessages(delegate, messengers, gameData);
    } else if (type == IEditDelegate.class) {
      return new EditDelegateMessages(delegate, messengers, gameData);
    } else if (type == IMoveDelegate.class) {
      return new MoveDelegateMessages(delegate, messengers, gameData);
    } else if (type == IAbstractPlaceDelegate.class) {
      return new PlaceDelegateMessages(delegate, messengers, gameData);
    } else if (type == IPoliticsDelegate.class) {
      return new PoliticsDelegateMessages(delegate, messengers, gameData);
    } else if (type == IPurchaseDelegate.class) {
      return new PurchaseDelegateMessages(delegate, messengers, gameData);
    } else if (type == ITechDelegate.class) {
      return new TechDelegateMessages(delegate, messengers, gameData);
    } else if (type == IUserActionDelegate.class) {
      return new UserActionDelegateMessages(delegate, messengers, gameData);
    } else if (type == IAbstractForumPosterDelegate.class) {
      return new ForumPosterMessages(delegate, messengers, gameData);
    }
    throw new IllegalArgumentException("No player calls a delegate of this type: " + type);
  }
}
