package games.strategy.engine.framework;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.triplea.java.collections.CollectionUtils.getAny;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.framework.IGameModifiedChannel.AddChildToEventMessage;
import games.strategy.engine.framework.IGameModifiedChannel.GameDataChangedMessage;
import games.strategy.engine.framework.IGameModifiedChannel.StartHistoryEventMessage;
import games.strategy.engine.message.JsonReceiver;
import games.strategy.engine.message.wire.EntityRef;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** The host sends changes and history events as JSON to a client with a game of its own. */
class GameModifiedChannelMessagesTest {
  private final GameData hostsGame = TestMapGameData.REVISED.getGameData();
  private final GameData clientsGame =
      GameDataUtils.cloneGameData(hostsGame, GameDataManager.Options.forSaveGame()).orElseThrow();
  private final JsonReceiver client = new JsonReceiver();
  private final IGameModifiedChannel clientsChannel = mock(IGameModifiedChannel.class);
  private final List<Unit> newUnits = infantry(hostsGame).createTemp(2, germans(hostsGame));

  @BeforeEach
  void registerHandlers() {
    IGameModifiedChannel.registerHandlers(client.getMessengers(), clientsGame);
  }

  @Test
  void clientPerformsTheHostsChange() {
    final Change change =
        new CompositeChange(
            ChangeFactory.addUnits(territory("Germany", hostsGame), newUnits),
            ChangeFactory.changeOwner(territory("Ukraine S.S.R.", hostsGame), germans(hostsGame)));

    client.handle(new GameDataChangedMessage(change, hostsGame), clientsChannel);

    final ArgumentCaptor<Change> received = forClass(Change.class);
    verify(clientsChannel).gameDataChanged(received.capture());
    clientsGame.performChange(received.getValue());
    assertThat(territory("Germany", clientsGame).getUnits()).containsAll(newUnits);
    assertThat(territory("Ukraine S.S.R.", clientsGame).getOwner()).isSameAs(germans(clientsGame));
  }

  /** A message can't nest deeper than 255 levels, but a change can. */
  @Test
  void changeThatNestsDeeply() {
    Change change = ChangeFactory.addUnits(territory("Germany", hostsGame), newUnits);
    for (int i = 0; i < 1000; i++) {
      change = new CompositeChange(change);
    }

    client.handle(new GameDataChangedMessage(change, hostsGame), clientsChannel);

    final ArgumentCaptor<Change> received = forClass(Change.class);
    verify(clientsChannel).gameDataChanged(received.capture());
    clientsGame.performChange(received.getValue());
    assertThat(territory("Germany", clientsGame).getUnits()).containsAll(newUnits);
  }

  /** A unit that was never transported before has no old value, and a change must say so. */
  @Test
  void changeOfAPropertyThatHadNoValue() {
    final Unit transport = getAny(territory("5 Sea Zone", hostsGame).getUnits());
    final Unit infantry = getAny(territory("Germany", hostsGame).getUnits());
    final Change change =
        ChangeFactory.unitPropertyChange(infantry, transport, Unit.PropertyName.TRANSPORTED_BY);

    client.handle(new GameDataChangedMessage(change, hostsGame), clientsChannel);

    final ArgumentCaptor<Change> received = forClass(Change.class);
    verify(clientsChannel).gameDataChanged(received.capture());
    clientsGame.performChange(received.getValue());
    assertThat(clientsGame.getUnits().get(infantry.getId()).getTransportedBy())
        .isSameAs(clientsGame.getUnits().get(transport.getId()));
  }

  /** Edit mode, and the property with which a bid step tells how much was spent. */
  @Test
  void changeOfAGameProperty() {
    final Change change =
        new CompositeChange(
            ChangeFactory.setProperty(Constants.EDIT_MODE, true, hostsGame),
            ChangeFactory.setProperty("Bid Spent", 7, hostsGame));

    client.handle(new GameDataChangedMessage(change, hostsGame), clientsChannel);

    final ArgumentCaptor<Change> received = forClass(Change.class);
    verify(clientsChannel).gameDataChanged(received.capture());
    clientsGame.performChange(received.getValue());
    assertThat(clientsGame.getProperties().get(Constants.EDIT_MODE, false)).isTrue();
    assertThat(clientsGame.getProperties().get("Bid Spent", 0)).isEqualTo(7);
    clientsGame.performChange(received.getValue().invert());
    assertThat(clientsGame.getProperties().get("Bid Spent", 0)).isZero();
  }

  @Test
  void historyEvents() {
    final List<Unit> units = List.copyOf(territory("Germany", hostsGame).getUnits());

    client.handle(new StartHistoryEventMessage("Battle", units, hostsGame), clientsChannel);
    client.handle(new StartHistoryEventMessage("No details", null, hostsGame), clientsChannel);
    client.handle(new AddChildToEventMessage("Round 1", null, hostsGame), clientsChannel);

    verify(clientsChannel).startHistoryEvent("Battle", units);
    verify(clientsChannel).startHistoryEvent("No details", null);
    verify(clientsChannel).addChildToEvent("Round 1", null);
  }

  @Test
  void diceOfAnEvent() {
    final DiceRoll dice = new DiceRoll(new int[] {0, 5}, 1, 2, false, "Germans");

    client.handle(new AddChildToEventMessage("Germans roll", dice, hostsGame), clientsChannel);

    final ArgumentCaptor<Object> received = forClass(Object.class);
    verify(clientsChannel).addChildToEvent(eq("Germans roll"), received.capture());
    assertThat(received.getValue()).usingRecursiveComparison().isEqualTo(dice);
  }

  /** A display message right after a change names new units, and can be handled before it. */
  @Test
  void unitsOfAChangeAreKnownBeforeItIsPerformed() {
    final Change change = ChangeFactory.addUnits(territory("Germany", hostsGame), newUnits);

    client.arrive(
        new GameDataChangedMessage(new CompositeChange(new CompositeChange(change)), hostsGame));

    assertThat(EntityRef.resolveUnits(EntityRef.ofUnits(newUnits), clientsGame))
        .isEqualTo(newUnits)
        .allMatch(unit -> unit.getOwner() == germans(clientsGame));
    assertThat(territory("Germany", clientsGame).getUnits()).doesNotContainAnyElementsOf(newUnits);
  }

  @Test
  void unitsOfAnEventAreKnownBeforeItIsAdded() {
    client.arrive(new StartHistoryEventMessage("Germans buy", newUnits.subList(0, 1), hostsGame));
    client.arrive(new AddChildToEventMessage("one more", newUnits.get(1), hostsGame));

    assertThat(EntityRef.resolveUnits(EntityRef.ofUnits(newUnits), clientsGame))
        .isEqualTo(newUnits);
  }

  @Test
  void arrivalOfAChangeWithoutNewUnitsAddsNothing() {
    final int unitCount = clientsGame.getUnits().getUnits().size();

    client.arrive(
        new GameDataChangedMessage(
            ChangeFactory.removeUnits(
                territory("Germany", hostsGame), territory("Germany", hostsGame).getUnits()),
            hostsGame));

    assertThat(clientsGame.getUnits().getUnits()).hasSize(unitCount);
  }
}
