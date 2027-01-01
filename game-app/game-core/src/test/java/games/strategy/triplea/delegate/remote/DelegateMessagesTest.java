package games.strategy.triplea.delegate.remote;

import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RelationshipType;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.TechnologyFrontier;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.engine.message.JsonReceiver;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.json.MessageRefusedException;
import games.strategy.net.Messengers;
import games.strategy.triplea.attachments.PoliticalActionAttachment;
import games.strategy.triplea.attachments.UserActionAttachment;
import games.strategy.triplea.delegate.AbstractUndoableMove;
import games.strategy.triplea.delegate.TechAdvance;
import games.strategy.triplea.delegate.UndoableMove;
import games.strategy.triplea.delegate.UndoablePlacement;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.data.BattleListing;
import games.strategy.triplea.delegate.data.PlaceableUnits;
import games.strategy.triplea.delegate.data.TechResults;
import games.strategy.triplea.delegate.remote.IAbstractPlaceDelegate.BidMode;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;
import org.triplea.util.Triple;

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
  void move() {
    final IMoveDelegate delegate = mock(IMoveDelegate.class);
    final MoveDescription move =
        new MoveDescription(
            units.subList(0, 5),
            new Route(germany, territory("Greater Southern Germany", playersGame), poland),
            Map.of(units.get(0), units.get(3), units.get(1), units.get(3)),
            Map.of(units.get(4), List.of(units.get(2))));
    when(delegate.performMove(any()))
        .thenAnswer(
            invocation -> {
              final MoveDescription received = invocation.getArgument(0);
              assertThat(received).isEqualTo(move);
              assertThat(received.getRoute().getEnd()).isSameAs(territory("Poland", delegatesGame));
              return Optional.of("Not allowed");
            });

    final Optional<String> error = linkTo(delegate, IMoveDelegate.class).performMove(move);

    assertThat(error).contains("Not allowed");
  }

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
  void addedUnitsAreCreatedInTheDelegatesGame() {
    final UnitType infantry = playersGame.getUnitTypeList().getUnitTypeOrThrow("infantry");
    final UnitType fighter = playersGame.getUnitTypeList().getUnitTypeOrThrow("fighter");
    final List<Unit> newUnits = new ArrayList<>(infantry.createTemp(2, germans));
    newUnits.addAll(fighter.createTemp(1, italians));
    final IEditDelegate delegate = mock(IEditDelegate.class);
    when(delegate.addUnits(eq(poland), any()))
        .thenAnswer(
            invocation -> {
              final Collection<Unit> added = invocation.getArgument(1);
              assertThat(added)
                  .extracting(Unit::getType, Unit::getOwner)
                  .containsExactly(
                      tuple(infantry, germans), tuple(infantry, germans), tuple(fighter, italians));
              assertThat(added)
                  .allMatch(unit -> delegatesGame.getUnits().get(unit.getId()) == unit);
              return "Too many units";
            });

    assertThat(linkTo(delegate, IEditDelegate.class).addUnits(poland, newUnits))
        .isEqualTo("Too many units");
  }

  @Test
  void refusesToCreateHugeNumbersOfUnits() {
    final UnitType infantry = playersGame.getUnitTypeList().getUnitTypeOrThrow("infantry");
    final IEditDelegate typedDelegate = linkTo(mock(IEditDelegate.class), IEditDelegate.class);

    assertThatThrownBy(() -> typedDelegate.addUnits(poland, infantry.createTemp(1001, germans)))
        .hasMessageContaining("Cannot add this number of units: 1001");
  }

  @Test
  void removeUnits() {
    final IEditDelegate delegate = mock(IEditDelegate.class);
    when(delegate.removeUnits(germany, units.subList(2, 4))).thenReturn("Not in edit mode");

    assertThat(linkTo(delegate, IEditDelegate.class).removeUnits(germany, units.subList(2, 4)))
        .isEqualTo("Not in edit mode");
  }

  @Test
  void changeOwnerAndResource() {
    final IEditDelegate delegate = mock(IEditDelegate.class);
    when(delegate.changeTerritoryOwner(poland, italians)).thenReturn("Not that territory");
    when(delegate.changeResource(italians, "PUs", 42)).thenReturn("Not that much");
    final IEditDelegate typedDelegate = linkTo(delegate, IEditDelegate.class);

    assertThat(typedDelegate.changeTerritoryOwner(poland, italians))
        .isEqualTo("Not that territory");
    assertThat(typedDelegate.changeResource(italians, "PUs", 42)).isEqualTo("Not that much");
  }

  @Test
  void changeTechs() {
    final List<TechAdvance> techs = playersGame.getTechnologyFrontier().getTechs().subList(0, 2);
    final IEditDelegate delegate = mock(IEditDelegate.class);
    when(delegate.addTechAdvance(germans, techs)).thenReturn("Has it");
    when(delegate.removeTechAdvance(italians, techs)).thenReturn("Lacks it");
    final IEditDelegate typedDelegate = linkTo(delegate, IEditDelegate.class);

    assertThat(typedDelegate.addTechAdvance(germans, techs)).isEqualTo("Has it");
    assertThat(typedDelegate.removeTechAdvance(italians, techs)).isEqualTo("Lacks it");
  }

  @Test
  void changeDamage() {
    final IntegerMap<Unit> damages = new IntegerMap<>(Map.of(units.get(0), 1, units.get(1), 0));
    final IEditDelegate delegate = mock(IEditDelegate.class);
    when(delegate.changeUnitHitDamage(damages, germany)).thenReturn("Too many hits");
    when(delegate.changeUnitBombingDamage(damages, poland)).thenReturn("Too much damage");
    final IEditDelegate typedDelegate = linkTo(delegate, IEditDelegate.class);

    assertThat(typedDelegate.changeUnitHitDamage(damages, germany)).isEqualTo("Too many hits");
    assertThat(typedDelegate.changeUnitBombingDamage(damages, poland)).isEqualTo("Too much damage");
  }

  @Test
  void changePoliticalRelationships() {
    final List<Triple<GamePlayer, GamePlayer, RelationshipType>> changes =
        List.of(
            Triple.of(
                germans,
                italians,
                playersGame.getRelationshipTypeList().getDefaultWarRelationship()));
    final IEditDelegate delegate = mock(IEditDelegate.class);
    when(delegate.changePoliticalRelationships(changes)).thenReturn("Friends forever");

    assertThat(linkTo(delegate, IEditDelegate.class).changePoliticalRelationships(changes))
        .isEqualTo("Friends forever");
  }

  @Test
  void editAfterTheEndOfTheStepIsAnErrorForThePlayer() {
    final Messengers messengers = mock(Messengers.class);
    when(messengers.invokeRemoteMessage(any(), any(), any()))
        .thenThrow(
            new RuntimeException("Exception on remote", new MessageRefusedException("Too late")));
    final RemoteName edit = new RemoteName("edit", IEditDelegate.class);

    assertThat(
            ((IEditDelegate) DelegateMessages.to(edit, messengers, playersGame))
                .addComment("Good game"))
        .isEqualTo("You can only do this during your turn");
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

  @Test
  void territoriesWhereUnitsWouldBeLost() {
    final IMoveDelegate moveDelegate = mock(IMoveDelegate.class);
    when(moveDelegate.getTerritoriesWhereAirCantLand(italians)).thenReturn(List.of(poland));
    when(moveDelegate.getTerritoriesWhereAirCantLand()).thenReturn(List.of(germany, poland));
    when(moveDelegate.getTerritoriesWhereUnitsCantFight()).thenReturn(List.of(germany));
    final IAbstractPlaceDelegate placeDelegate = mock(IAbstractPlaceDelegate.class);
    when(placeDelegate.getTerritoriesWhereAirCantLand()).thenReturn(List.of(poland));

    final IMoveDelegate typedMoveDelegate = linkTo(moveDelegate, IMoveDelegate.class);
    assertThat(typedMoveDelegate.getTerritoriesWhereAirCantLand(italians)).containsExactly(poland);
    assertThat(typedMoveDelegate.getTerritoriesWhereAirCantLand()).containsExactly(germany, poland);
    assertThat(typedMoveDelegate.getTerritoriesWhereUnitsCantFight()).containsExactly(germany);
    assertThat(linkTo(placeDelegate, IAbstractPlaceDelegate.class).getTerritoriesWhereAirCantLand())
        .containsExactly(poland);
  }

  @Test
  void placement() {
    final IAbstractPlaceDelegate delegate = mock(IAbstractPlaceDelegate.class);
    when(delegate.getPlaceableUnits(units, germany))
        .thenReturn(new PlaceableUnits(units.subList(0, 2), 2));
    when(delegate.getPlaceableUnits(units, poland)).thenReturn(new PlaceableUnits("No factory"));
    when(delegate.placeUnits(units.subList(0, 2), germany, BidMode.NOT_BID))
        .thenReturn(Optional.of("Too late"));
    final IAbstractPlaceDelegate typedDelegate = linkTo(delegate, IAbstractPlaceDelegate.class);

    assertThat(typedDelegate.getPlaceableUnits(units, germany))
        .usingRecursiveComparison()
        .isEqualTo(new PlaceableUnits(units.subList(0, 2), 2));
    assertThat(typedDelegate.getPlaceableUnits(units, poland).getErrorMessage())
        .isEqualTo("No factory");
    assertThat(typedDelegate.placeUnits(units.subList(0, 2), germany, BidMode.NOT_BID))
        .contains("Too late");
  }

  @Test
  void movesMade() {
    final UndoableMove landing = new UndoableMove(units.subList(0, 2), new Route(germany, poland));
    landing.unload(units.get(5));
    final UndoableMove shot = new UndoableMove(units.subList(2, 3), new Route(poland, germany));
    shot.setCantUndo("Move cannot be undone after AA has fired.");
    shot.setIndex(1);
    final IMoveDelegate delegate = mock(IMoveDelegate.class);
    when(delegate.getMovesMade()).thenReturn(List.of(landing, shot));

    final List<UndoableMove> moves = linkTo(delegate, IMoveDelegate.class).getMovesMade();

    assertThat(moves)
        .extracting(
            UndoableMove::getIndex,
            UndoableMove::getUnits,
            UndoableMove::getMoveLabel,
            UndoableMove::getRoute,
            UndoableMove::getCanUndo)
        .containsExactly(
            tuple(0, units.subList(0, 2), "Germany -> Poland", new Route(germany, poland), true),
            tuple(1, units.subList(2, 3), "Poland -> Germany", new Route(poland, germany), false));
    assertThat(moves.get(1).getReasonCantUndo())
        .isEqualTo("Move cannot be undone after AA has fired.");
    assertThat(moves.get(0).wasTransportUnloaded(units.get(5))).isTrue();
    assertThat(moves.get(0).wasTransportUnloaded(units.get(4))).isFalse();
  }

  /**
   * A message can't nest deeper than 255 levels, so moves that wait for each other must not nest.
   */
  @Test
  void movesThatDependOnEachOther() {
    final List<Unit> movedUnits = units.subList(0, 2);
    final List<UndoableMove> movesMade = new ArrayList<>();
    for (int i = 0; i < 300; i++) {
      final Route route = i % 2 == 0 ? new Route(germany, poland) : new Route(poland, germany);
      final UndoableMove move = new UndoableMove(movedUnits, route);
      move.initializeDependencies(movesMade);
      movesMade.add(move);
    }
    assertThat(movesMade).filteredOn(UndoableMove::getCanUndo).containsExactly(movesMade.get(299));
    final IMoveDelegate delegate = mock(IMoveDelegate.class);
    when(delegate.getMovesMade()).thenReturn(movesMade);

    assertThat(linkTo(delegate, IMoveDelegate.class).getMovesMade())
        .hasSize(300)
        .extracting(UndoableMove::getUnits)
        .containsOnly(movedUnits);
  }

  @Test
  void placementsMade() {
    final IAbstractPlaceDelegate delegate = mock(IAbstractPlaceDelegate.class);
    when(delegate.getMovesMade())
        .thenReturn(
            List.of(
                new UndoablePlacement(
                    new CompositeChange(), germany, poland, units.subList(0, 2))));

    final List<? extends AbstractUndoableMove> placements =
        linkTo(delegate, IAbstractPlaceDelegate.class).getMovesMade();

    assertThat(placements)
        .extracting(
            AbstractUndoableMove::getIndex,
            AbstractUndoableMove::getUnits,
            AbstractUndoableMove::getMoveLabel,
            AbstractUndoableMove::getEnd)
        .containsExactly(tuple(0, units.subList(0, 2), "Germany -> Poland", poland));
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
