package games.strategy.triplea.delegate.remote;

import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.TechnologyFrontier;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.engine.message.JsonReceiver;
import games.strategy.engine.message.RemoteName;
import games.strategy.net.Messengers;
import games.strategy.triplea.attachments.PoliticalActionAttachment;
import games.strategy.triplea.attachments.UserActionAttachment;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.data.BattleListing;
import games.strategy.triplea.delegate.data.TechResults;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

/**
 * What a player tells or asks a delegate on another node arrives as it was sent, and names things
 * of the receiver's own game.
 */
class DelegateMessagesTest {
  private final GameData playersGame = TestMapGameData.GLOBAL1940.getGameData();
  private final GameData delegatesGame =
      GameDataUtils.cloneGameData(playersGame, GameDataManager.Options.forSaveGame()).orElseThrow();
  private final GamePlayer germans = playersGame.getPlayerList().getPlayerId("Germans");
  private final GamePlayer italians = playersGame.getPlayerList().getPlayerId("Italians");
  private final Territory germany = territory("Germany", playersGame);
  private final Territory poland = territory("Poland", playersGame);
  private final List<Unit> units = List.copyOf(germany.getUnits());

  @Test
  void purchase() {
    final Iterator<ProductionRule> rules = germans.getProductionFrontier().getRules().iterator();
    final IntegerMap<ProductionRule> purchase = new IntegerMap<>();
    purchase.put(rules.next(), 3);
    purchase.put(rules.next(), 1);
    final IPurchaseDelegate delegate = mock(IPurchaseDelegate.class);
    when(delegate.purchase(purchase)).thenReturn("Too expensive");

    assertThat(linkTo(delegate, IPurchaseDelegate.class).purchase(purchase))
        .isEqualTo("Too expensive");
  }

  @Test
  void purchaseRepair() {
    final RepairRule rule = playersGame.getRepairRules().getRepairRules().iterator().next();
    final Map<Unit, IntegerMap<RepairRule>> repairs =
        Map.of(
            units.get(0), new IntegerMap<>(Map.of(rule, 2)),
            units.get(1), new IntegerMap<>(Map.of(rule, 1)));
    final IPurchaseDelegate delegate = mock(IPurchaseDelegate.class);
    when(delegate.purchaseRepair(repairs)).thenReturn("Too expensive");

    assertThat(linkTo(delegate, IPurchaseDelegate.class).purchaseRepair(repairs))
        .isEqualTo("Too expensive");
  }

  @Test
  void rollForOneTechThatIsNoCategoryOfTheGame() {
    final TechnologyFrontier heavyBomber = new TechnologyFrontier("", playersGame);
    heavyBomber.addAdvance(playersGame.getTechnologyFrontier().getAdvanceByName("Heavy Bomber"));
    final IntegerMap<GamePlayer> payments = new IntegerMap<>(Map.of(germans, 5, italians, 10));
    final ITechDelegate delegate = mock(ITechDelegate.class);
    when(delegate.rollTech(anyInt(), any(), anyInt(), any()))
        .thenAnswer(
            invocation -> {
              assertThat(invocation.<Integer>getArgument(0)).isEqualTo(3);
              assertThat(invocation.<TechnologyFrontier>getArgument(1).getTechs())
                  .isEqualTo(heavyBomber.getTechs());
              assertThat(invocation.<Integer>getArgument(2)).isEqualTo(2);
              assertThat(invocation.<IntegerMap<GamePlayer>>getArgument(3)).isEqualTo(payments);
              return new TechResults(new int[] {5, 0, 2}, 4, 1, List.of("Heavy Bomber"));
            });

    final TechResults results =
        linkTo(delegate, ITechDelegate.class).rollTech(3, heavyBomber, 2, payments);

    assertThat(results)
        .usingRecursiveComparison()
        .isEqualTo(new TechResults(new int[] {5, 0, 2}, 4, 1, List.of("Heavy Bomber")));
  }

  @Test
  void rollForAnyTech() {
    final ITechDelegate delegate = mock(ITechDelegate.class);
    when(delegate.rollTech(1, null, 0, null)).thenReturn(new TechResults("No money"));

    assertThat(linkTo(delegate, ITechDelegate.class).rollTech(1, null, 0, null).getErrorString())
        .isEqualTo("No money");
  }

  @Test
  void politicalActions() {
    final PoliticalActionAttachment action =
        PoliticalActionAttachment.getPoliticalActionAttachments(germans).iterator().next();
    final PoliticalActionAttachment delegatesAction =
        PoliticalActionAttachment.get(
            delegatesGame.getPlayerList().getPlayerId("Germans"), action.getName());
    final IPoliticsDelegate delegate = mock(IPoliticsDelegate.class);
    when(delegate.getValidActions()).thenReturn(List.of(delegatesAction));
    final IPoliticsDelegate typedDelegate = linkTo(delegate, IPoliticsDelegate.class);

    typedDelegate.attemptAction(action);

    assertThat(typedDelegate.getValidActions()).singleElement().isSameAs(action);
    verify(delegate).attemptAction(delegatesAction);
  }

  @Test
  void userActions() {
    final UserActionAttachment action = addUserAction(playersGame);
    final UserActionAttachment delegatesAction = addUserAction(delegatesGame);
    final IUserActionDelegate delegate = mock(IUserActionDelegate.class);
    when(delegate.getValidActions()).thenReturn(List.of(delegatesAction));
    final IUserActionDelegate typedDelegate = linkTo(delegate, IUserActionDelegate.class);

    typedDelegate.attemptAction(action);

    assertThat(typedDelegate.getValidActions()).singleElement().isSameAs(action);
    verify(delegate).attemptAction(delegatesAction);
  }

  private static UserActionAttachment addUserAction(final GameData gameData) {
    final GamePlayer player = gameData.getPlayerList().getPlayerId("Germans");
    final String name = "userActionAttachmentFireV2s";
    final var action = new UserActionAttachment(name, player, gameData);
    player.addAttachment(name, action);
    return action;
  }

  @Test
  void refusesActionThatTheGameDoesNotHave() {
    final UserActionAttachment action = addUserAction(playersGame);
    final IUserActionDelegate typedDelegate =
        linkTo(mock(IUserActionDelegate.class), IUserActionDelegate.class);

    assertThatThrownBy(() -> typedDelegate.attemptAction(action))
        .hasMessageContaining("Unknown name: userActionAttachmentFireV2s");
  }

  @Test
  void turnSummary() {
    final IAbstractForumPosterDelegate delegate = mock(IAbstractForumPosterDelegate.class);

    linkTo(delegate, IAbstractForumPosterDelegate.class)
        .recordTurnSummary(List.of("Turn Summary: 1", "Post Turn Summary to AxisAndAllies.org"));

    verify(delegate)
        .recordTurnSummary(List.of("Turn Summary: 1", "Post Turn Summary to AxisAndAllies.org"));
  }

  @Test
  void battles() {
    final IBattleDelegate delegate = mock(IBattleDelegate.class);
    when(delegate.getBattleListing())
        .thenReturn(
            new BattleListing(
                Map.of(
                    BattleType.NORMAL, List.of(germany, poland),
                    BattleType.BOMBING_RAID, List.of(germany))));
    when(delegate.fightBattle(poland, false, BattleType.NORMAL)).thenReturn("No battle there");
    final IBattleDelegate typedDelegate = linkTo(delegate, IBattleDelegate.class);

    final BattleListing battles = typedDelegate.getBattleListing();

    assertThat(battles.getNormalBattlesIncludingAirBattles())
        .containsExactlyInAnyOrder(germany, poland);
    assertThat(battles.getStrategicBombingRaidsIncludingAirBattles()).containsExactly(germany);
    assertThat(typedDelegate.fightBattle(poland, false, BattleType.NORMAL))
        .isEqualTo("No battle there");
  }

  /** Returns the player's side of a link to a delegate on another node. */
  private <T> T linkTo(final T delegate, final Class<T> type) {
    final JsonReceiver delegatesNode = new JsonReceiver();
    DelegateMessages.registerHandlers(delegatesNode.getMessengers(), delegatesGame);
    final Messengers messengers = mock(Messengers.class);
    when(messengers.invokeRemoteMessage(any(), any(), any()))
        .thenAnswer(invocation -> delegatesNode.handle(invocation.getArgument(1), delegate));
    return type.cast(
        DelegateMessages.to(new RemoteName("delegate", type), messengers, playersGame));
  }
}
