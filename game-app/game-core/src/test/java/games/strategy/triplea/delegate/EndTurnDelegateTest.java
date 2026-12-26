package games.strategy.triplea.delegate;

import static games.strategy.triplea.Constants.NATIONAL_OBJECTIVES;
import static games.strategy.triplea.Constants.PUS;
import static games.strategy.triplea.Constants.USE_TRIGGERS;
import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.italians;
import static games.strategy.triplea.delegate.GameDataTestUtil.russians;
import static games.strategy.triplea.delegate.GameDataTestUtil.submarine;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static games.strategy.triplea.delegate.MockDelegateBridge.withDiceValues;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.properties.BooleanProperty;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.history.IDelegateHistoryWriter;
import games.strategy.engine.player.Player;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.triplea.io.IoUtils;

class EndTurnDelegateTest {
  @Test
  void turnSummaryIsAddedToTheHistory() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    final IDelegateHistoryWriter historyWriter = mock(IDelegateHistoryWriter.class);
    when(bridge.getHistoryWriter()).thenReturn(historyWriter);

    endTurnDelegate(gameData, bridge)
        .recordTurnSummary(List.of("Turn Summary: 1234", "Post Turn Summary to a forum"));

    verify(historyWriter).startEvent("Turn Summary: 1234");
    verify(historyWriter).startEvent("Post Turn Summary to a forum");
  }

  private static int pus(final GamePlayer player) {
    return player.getResources().getQuantity(PUS);
  }

  private static EndTurnDelegate endTurnDelegate(
      final GameData gameData, final IDelegateBridge bridge) {
    final EndTurnDelegate delegate = (EndTurnDelegate) gameData.getDelegate("endTurn");
    delegate.setDelegateBridgeAndPlayer(bridge);
    return delegate;
  }

  /** World War II Revised, where the German territories are worth 40 PUs. */
  @Nested
  class TerritoryIncome extends AbstractClientSettingTestCase {
    private final GameData gameData = TestMapGameData.REVISED.getGameData();
    private final GamePlayer germans = germans(gameData);
    private final IDelegateBridge bridge = newDelegateBridge(germans);
    private final EndTurnDelegate delegate = endTurnDelegate(gameData, bridge);
    private final int pusBefore = pus(germans);

    TerritoryIncome() {
      advanceToStep(bridge, "germanEndTurn");
    }

    @Test
    void playerCollectsTheValueOfItsTerritories() {
      delegate.start();

      assertThat(pus(germans)).isEqualTo(pusBefore + 40);
    }

    @Test
    void playerWhoseCapitalIsCapturedCollectsNothing() {
      territory("Germany", gameData).setOwner(russians(gameData));

      delegate.start();

      assertThat(pus(germans)).isEqualTo(pusBefore);
    }

    @Test
    void incomeIsNotCollectedAgainWhenTheGameIsLoadedDuringTheEndTurnStep() {
      delegate.start();
      final EndTurnDelegate loaded = new EndTurnDelegate();
      loaded.initialize("endTurn", "End Turn");
      loaded.loadState(delegate.saveState());
      loaded.setDelegateBridgeAndPlayer(bridge);

      loaded.start();

      assertThat(pus(germans)).isEqualTo(pusBefore + 40);
    }

    @Test
    void incomeIsCollectedAgainNextTurn() {
      delegate.start();
      delegate.end();

      delegate.start();

      assertThat(pus(germans)).isEqualTo(pusBefore + 40 + 40);
    }
  }

  @Nested
  class WarBonds extends AbstractClientSettingTestCase {
    private final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
    private final GamePlayer germans = germans(gameData);
    private final IDelegateBridge bridge = newDelegateBridge(germans);

    @Test
    void warBondsAddOneRollToTheIncome() {
      ((BooleanProperty)
              gameData.getProperties().getEditablePropertiesByName().get(NATIONAL_OBJECTIVES))
          .setValue(false);
      TechTracker.addAdvance(
          germans,
          bridge,
          TechAdvance.findAdvance(
              TechAdvance.TECH_PROPERTY_WAR_BONDS, gameData.getTechnologyFrontier(), germans));
      advanceToStep(bridge, "germanEndTurn");
      whenGetRandom(bridge).thenAnswer(withDiceValues(4));
      final int pusBefore = pus(germans);

      endTurnDelegate(gameData, bridge).start();

      assertThat(pus(germans)).isEqualTo(pusBefore + 31 + 4);
    }
  }

  /** Global 1940, where the British share their technology with UK_Pacific. */
  @Nested
  class WarBondsForAnAlly extends AbstractClientSettingTestCase {
    private final AtomicReference<byte[]> save = new AtomicReference<>();

    private GamePlayer ukPacific(final GameData gameData) {
      return gameData.getPlayerList().getPlayerId("UK_Pacific");
    }

    /** Rolls a 4, and saves the game while the British read about it. */
    private void startEndTurn(final GameData gameData) {
      final IDelegateBridge bridge = newDelegateBridge(british(gameData));
      final Player remotePlayer = bridge.getRemotePlayer();
      whenGetRandom(bridge).thenAnswer(withDiceValues(4));
      doAnswer(
              invocation -> {
                save.set(IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData)));
                return null;
              })
          .when(remotePlayer)
          .reportMessage(startsWith("British rolling to resolve War Bonds"), anyString());
      endTurnDelegate(gameData, bridge).start();
    }

    @Test
    void allyIsPaidOnceWhenGameSavedAtTheMessageIsLoaded() throws Exception {
      final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
      final IDelegateBridge bridge = newDelegateBridge(british(gameData));
      advanceToStep(bridge, "britishEndTurn");
      TechTracker.addAdvance(
          british(gameData),
          bridge,
          TechAdvance.findAdvance(
              TechAdvance.TECH_PROPERTY_WAR_BONDS,
              gameData.getTechnologyFrontier(),
              british(gameData)));
      territory("United Kingdom", gameData).setOwner(germans(gameData));
      final int pusBefore = pus(ukPacific(gameData));

      startEndTurn(gameData);
      final GameData loaded =
          IoUtils.readFromMemory(save.get(), GameDataManager::loadGame).orElseThrow();
      startEndTurn(loaded);

      assertThat(pus(ukPacific(gameData))).isEqualTo(pusBefore + 4);
      assertThat(pus(ukPacific(loaded))).isEqualTo(pusBefore + 4);
    }
  }

  /**
   * Global 1940, where the Italian territories are worth 10 PUs. Sea zone 97 is a convoy zone next
   * to Albania, Northern Italy and Southern Italy, together worth 8. A submarine there rolls two
   * dice, and each roll of 3 or less costs the Italians that many PUs.
   */
  @Nested
  class ConvoyBlockades extends AbstractClientSettingTestCase {
    private final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
    private final GamePlayer italians = italians(gameData);
    private final Territory convoyZone = territory("97 Sea Zone", gameData);
    private final IDelegateBridge bridge = newDelegateBridge(italians);
    private final EndTurnDelegate delegate = endTurnDelegate(gameData, bridge);
    private final int pusBefore = pus(italians);

    ConvoyBlockades() {
      gameData.getProperties().set(NATIONAL_OBJECTIVES, false);
      gameData.getProperties().set(USE_TRIGGERS, false);
      advanceToStep(bridge, "italiansEndTurn");
    }

    private void blockadeWithSubmarines(final int count) {
      addTo(convoyZone, submarine(gameData).create(count, british(gameData)));
    }

    @Test
    void nothingIsLostWithoutEnemyShips() {
      delegate.start();

      assertThat(pus(italians)).isEqualTo(pusBefore + 10);
    }

    @Test
    void onlyRollsOfThreeOrLessCostIncome() {
      blockadeWithSubmarines(1);
      whenGetRandom(bridge).thenAnswer(withDiceValues(3, 4));

      delegate.start();

      assertThat(pus(italians)).isEqualTo(pusBefore + 10 - 3);
    }

    @Test
    void lossIsLimitedToTheValueOfTheAdjacentTerritories() {
      blockadeWithSubmarines(2);
      whenGetRandom(bridge).thenAnswer(withDiceValues(3, 3, 3, 3));

      delegate.start();

      assertThat(pus(italians)).isEqualTo(pusBefore + 10 - 8);
    }
  }

  @Nested
  class RelationshipUpkeep extends AbstractClientSettingTestCase {
    private final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
    private final GamePlayer italians = italians(gameData);
    private final IDelegateBridge bridge = newDelegateBridge(italians);
    private final int pusBefore = pus(italians);

    RelationshipUpkeep() {
      gameData.getProperties().set(NATIONAL_OBJECTIVES, false);
      gameData.getProperties().set(USE_TRIGGERS, false);
      advanceToStep(bridge, "italiansEndTurn");
    }

    /** The Italians are allied with the Germans and the Japanese. */
    private void setUpkeepOfAlliances(final String upkeep) throws Exception {
      gameData
          .getRelationshipTypeList()
          .getRelationshipType("Allied")
          .getRelationshipTypeAttachment()
          .getPropertyOrThrow("upkeepCost")
          .setValue(upkeep);
    }

    @Test
    void flatUpkeepIsPaidForEachRelationship() throws Exception {
      setUpkeepOfAlliances("2");

      endTurnDelegate(gameData, bridge).start();

      assertThat(pus(italians)).isEqualTo(pusBefore + 10 - 2 - 2);
    }

    @Test
    void percentageUpkeepIsTakenFromTheIncomeOfTheTurn() throws Exception {
      setUpkeepOfAlliances("10:percentage");

      endTurnDelegate(gameData, bridge).start();

      assertThat(pus(italians)).isEqualTo(pusBefore + 10 - 2);
    }
  }
}
