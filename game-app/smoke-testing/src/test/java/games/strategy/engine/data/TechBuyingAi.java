package games.strategy.engine.data;

import games.strategy.engine.framework.startup.ui.PlayerTypes;
import games.strategy.engine.player.Player;
import games.strategy.triplea.Properties;
import games.strategy.triplea.ai.weak.WeakAi;
import games.strategy.triplea.delegate.TechAdvance;
import games.strategy.triplea.delegate.TechTracker;
import games.strategy.triplea.delegate.TechnologyDelegate;
import games.strategy.triplea.delegate.remote.IAbstractPlaceDelegate;
import games.strategy.triplea.delegate.remote.IBattleDelegate;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.delegate.remote.IPurchaseDelegate;
import games.strategy.triplea.delegate.remote.ITechDelegate;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.List;

/** Rolls for technology every turn, which the usual AIs rarely do, and can play on a client. */
final class TechBuyingAi extends WeakAi {
  private final boolean isOnHost;
  private final Runnable aroundCalls;

  private TechBuyingAi(
      final String name, final String label, final boolean isOnHost, final Runnable aroundCalls) {
    super(name, label);
    this.isOnHost = isOnHost;
    this.aroundCalls = aroundCalls;
  }

  /** Runs {@code aroundCalls} before and after everything that a player does in a step. */
  static PlayerTypes.Type forHost(final Runnable aroundCalls) {
    return new PlayerTypes.Type("Host's tech buying AI") {
      @Override
      public Player newPlayerWithName(final String name) {
        return new TechBuyingAi(name, getLabel(), true, aroundCalls);
      }
    };
  }

  /**
   * The answer to a call can reach a client before the changes that the host made during the call,
   * and an AI fails if the game changes while it looks at it. So {@code waitForChanges} runs before
   * the AI looks at the game again.
   */
  static PlayerTypes.Type forClient(final Runnable waitForChanges) {
    return new PlayerTypes.Type("Client's tech buying AI") {
      @Override
      public Player newPlayerWithName(final String name) {
        final var ai = new TechBuyingAi(name, getLabel(), false, waitForChanges);
        return ai.surroundCalls(Player.class, ai);
      }
    };
  }

  private <T> T surroundCalls(final Class<T> type, final T target) {
    return type.cast(
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) -> {
              if (method.getName().equals("equals")) {
                return proxy == args[0];
              }
              aroundCalls.run();
              try {
                return method.invoke(target, args);
              } catch (final InvocationTargetException e) {
                throw e.getCause();
              } finally {
                aroundCalls.run();
              }
            }));
  }

  @Override
  public void purchase(
      final boolean purchaseForBid,
      final int pusToSpend,
      final IPurchaseDelegate purchaseDelegate,
      final GameData data,
      final GamePlayer player) {
    final var delegate = surroundCalls(IPurchaseDelegate.class, purchaseDelegate);
    super.purchase(purchaseForBid, pusToSpend, delegate, data, player);
  }

  @Override
  protected void move(
      final boolean nonCombat,
      final IMoveDelegate moveDelegate,
      final GameData data,
      final GamePlayer player) {
    super.move(nonCombat, surroundCalls(IMoveDelegate.class, moveDelegate), data, player);
  }

  @Override
  protected void battle(final IBattleDelegate battleDelegate) {
    super.battle(surroundCalls(IBattleDelegate.class, battleDelegate));
  }

  @Override
  public void place(
      final boolean bid,
      final IAbstractPlaceDelegate placeDelegate,
      final GameState data,
      final GamePlayer player) {
    super.place(bid, surroundCalls(IAbstractPlaceDelegate.class, placeDelegate), data, player);
  }

  /** An AI tests political conditions in the delegates, which only work on the host. */
  @Override
  protected void politicalActions() {
    if (isOnHost) {
      super.politicalActions();
    }
  }

  @Override
  protected void tech(
      final ITechDelegate techDelegate, final GameData data, final GamePlayer player) {
    final int affordableRolls =
        player.getResources().getQuantity("PUs") / Math.max(1, TechTracker.getTechCost(player));
    final int rolls = Math.min(3, affordableRolls);
    if (rolls == 0) {
      return;
    }
    if (Properties.getWW2V3TechModel(data.getProperties())) {
      final List<TechnologyFrontier> categories = TechAdvance.getPlayerTechCategories(player);
      if (!categories.isEmpty()) {
        techDelegate.rollTech(rolls, categories.get(rolls % categories.size()), rolls, null);
      }
      return;
    }
    final List<TechAdvance> advances =
        TechnologyDelegate.getAvailableTechs(player, data.getTechnologyFrontier());
    if (!advances.isEmpty()) {
      Collections.shuffle(advances);
      final var wantedAdvance = new TechnologyFrontier("wanted", data);
      wantedAdvance.addAdvance(advances.get(0));
      techDelegate.rollTech(rolls, wantedAdvance, 0, null);
    }
  }
}
