package games.strategy.triplea.delegate;

import static games.strategy.triplea.Constants.PUS;
import static games.strategy.triplea.Constants.SELECTABLE_TECH_ROLL;
import static games.strategy.triplea.Constants.TECH_TOKENS;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.techDelegate;
import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static games.strategy.triplea.delegate.MockDelegateBridge.whenGetRandom;
import static games.strategy.triplea.delegate.MockDelegateBridge.withDiceValues;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.TechnologyFrontier;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.history.IDelegateHistoryWriter;
import games.strategy.triplea.delegate.data.TechResults;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.triplea.io.IoUtils;
import org.triplea.java.collections.IntegerMap;

class TechnologyDelegateTest extends AbstractClientSettingTestCase {
  private final AtomicReference<byte[]> save = new AtomicReference<>();

  private void saveGame(final GameData gameData) throws Exception {
    save.set(IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, gameData)));
  }

  private GameData loadSave() throws Exception {
    return IoUtils.readFromMemory(save.get(), GameDataManager::loadGame).orElseThrow();
  }

  private static int quantity(final String resource, final GameData gameData) {
    return germans(gameData).getResources().getQuantity(resource);
  }

  private static TechnologyDelegate startTech(
      final GameData gameData, final IDelegateBridge bridge) {
    advanceToStep(bridge, "Tech");
    final TechnologyDelegate delegate = techDelegate(gameData);
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.start();
    return delegate;
  }

  /** The first category of World War II v3, whose second advance is jet power. */
  private static TechnologyFrontier landAndProduction(final GameData gameData) {
    return TechAdvance.getPlayerTechCategories(germans(gameData)).get(0);
  }

  @Test
  void techIsPaidOnceWhenGameSavedWhileThePlayerPicksItIsLoaded() throws Exception {
    final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
    gameData.getProperties().set(SELECTABLE_TECH_ROLL, true);
    final int pusBefore = quantity(PUS, gameData);
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    whenGetRandom(bridge).thenAnswer(withDiceValues(6));
    when(bridge.getRemotePlayer().selectFixedDice(anyInt(), anyInt(), any(), anyInt()))
        .thenAnswer(
            invocation -> {
              saveGame(gameData);
              return new int[] {1};
            });
    startTech(gameData, bridge).rollTech(1, landAndProduction(gameData), 1, null);

    final GameData loaded = loadSave();
    final IDelegateBridge loadedBridge = newDelegateBridge(germans(loaded));
    whenGetRandom(loadedBridge).thenAnswer(withDiceValues(6));
    when(loadedBridge.getRemotePlayer().selectFixedDice(anyInt(), anyInt(), any(), anyInt()))
        .thenReturn(new int[] {1});
    final TechnologyDelegate loadedDelegate = startTech(loaded, loadedBridge);
    loadedDelegate.rollTech(1, landAndProduction(loaded), 1, null);

    assertThat(quantity(PUS, loaded)).isEqualTo(pusBefore - 5);
    assertThat(quantity(TECH_TOKENS, loaded)).isZero();
    assertThat(loadedDelegate.getAdvances(germans(loaded)))
        .containsExactly(landAndProduction(loaded).getTechs().get(1));
  }

  @Test
  void rollIsNotPaidWhenGameSavedBeforeTheDiceAreRolledIsLoaded() throws Exception {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    final int pusBefore = quantity(PUS, gameData);
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    whenGetRandom(bridge)
        .thenAnswer(
            invocation -> {
              saveGame(gameData);
              return new int[] {5};
            });
    final TechnologyFrontier rockets = new TechnologyFrontier("", gameData);
    rockets.addAdvance(
        TechAdvance.findAdvance(
            TechAdvance.TECH_PROPERTY_ROCKETS, gameData.getTechnologyFrontier(), null));

    startTech(gameData, bridge).rollTech(1, rockets, 0, null);

    assertThat(quantity(PUS, gameData)).isEqualTo(pusBefore - 5);
    assertThat(quantity(PUS, loadSave())).isEqualTo(pusBefore);
  }

  @Test
  void historyTellsThePaymentBeforeTheRolls() {
    final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    final List<String> events = new ArrayList<>();
    final IDelegateHistoryWriter historyWriter = mock(IDelegateHistoryWriter.class);
    doAnswer(invocation -> events.add(invocation.getArgument(0)))
        .when(historyWriter)
        .startEvent(anyString());
    doAnswer(invocation -> events.add(invocation.getArgument(0)))
        .when(historyWriter)
        .startEvent(anyString(), any());
    when(bridge.getHistoryWriter()).thenReturn(historyWriter);
    whenGetRandom(bridge).thenAnswer(withDiceValues(6));
    when(bridge.getRandom(anyInt(), any(), any(), anyString())).thenReturn(1);

    startTech(gameData, bridge).rollTech(1, landAndProduction(gameData), 1, null);

    assertThat(events)
        .containsExactly(
            "Germans spend 5 on tech rolls",
            "Germans rolls : 6 and gets 1 hit",
            "Germans removing all Technology Tokens after successful research.",
            "Rolls to resolve tech hits: 2",
            "Germans discover Jet Power");
  }

  /** Starts the tech step, where the dice show a single 1 unless the test sets others. */
  private static TechnologyDelegate startTech(final IDelegateBridge bridge, final String step) {
    advanceToStep(bridge, step);
    whenGetRandom(bridge).thenReturn(new int[] {0});
    final TechnologyDelegate delegate = techDelegate(bridge.getData());
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.start();
    return delegate;
  }

  private static TechnologyFrontier firstChart(final GamePlayer player) {
    return TechAdvance.getPlayerTechCategories(player).get(0);
  }

  private static TechnologyFrontier rockets(final GameData gameData) {
    final TechnologyFrontier rockets = new TechnologyFrontier("", gameData);
    rockets.addAdvance(
        TechAdvance.findAdvance(
            TechAdvance.TECH_PROPERTY_ROCKETS, gameData.getTechnologyFrontier(), null));
    return rockets;
  }

  private static void assertRefused(final TechResults results, final IDelegateBridge bridge) {
    assertThat(results.isError()).isTrue();
    verify(bridge, never()).addChange(any());
  }

  @Test
  void rollIsRefusedWhenItHasMoreDiceThanTokens() {
    final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    final TechnologyDelegate delegate = startTech(bridge, "germanTech");

    assertRefused(delegate.rollTech(60, firstChart(germans(gameData)), 1, null), bridge);
  }

  @Test
  void heldAndNewTokensAreRolledTogether() {
    final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer germans = germans(gameData);
    gameData.performChange(
        ChangeFactory.changeResourcesChange(
            germans, gameData.getResourceList().getResourceOrThrow(TECH_TOKENS), 2));
    final int pusBefore = germans.getResources().getQuantity(PUS);
    final IDelegateBridge bridge = newDelegateBridge(germans);
    final TechnologyDelegate delegate = startTech(bridge, "germanTech");
    whenGetRandom(bridge).thenAnswer(withDiceValues(1, 2, 3));

    final TechResults results = delegate.rollTech(3, firstChart(germans), 1, null);

    assertThat(results.isError()).isFalse();
    assertThat(germans.getResources().getQuantity(PUS)).isEqualTo(pusBefore - 5);
  }

  @Test
  void rollIsRefusedWhenItsCountIsNegative() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    final TechnologyDelegate delegate = startTech(bridge, "germanTech");

    assertRefused(delegate.rollTech(-2, rockets(gameData), 0, null), bridge);
  }

  @Test
  void rollIsRefusedWhenItsCostIsAboveTheLargestInt() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    final TechnologyDelegate delegate = startTech(bridge, "germanTech");

    // 5 PUs for each of these rolls are 2^32 + 4 PUs.
    assertRefused(delegate.rollTech(858_993_460, rockets(gameData), 0, null), bridge);
  }

  @Test
  void rollIsRefusedWhenThePlayerCanNotResearchTheTech() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    final TechnologyFrontier rockets = rockets(gameData);
    firstChart(germans(gameData)).removeAdvance(rockets.getTechs().get(0));
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    final TechnologyDelegate delegate = startTech(bridge, "germanTech");

    assertRefused(delegate.rollTech(1, rockets, 0, null), bridge);
  }

  @Test
  void rollWithTokensIsRefusedWhenItIsForAPartOfAChart() {
    final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    final TechnologyDelegate delegate = startTech(bridge, "germanTech");

    assertRefused(delegate.rollTech(1, rockets(gameData), 1, null), bridge);
  }

  @Test
  void secondRollInTheSameStepIsRefused() {
    final GameData gameData = TestMapGameData.WW2V3_1941.getGameData();
    final GamePlayer germans = germans(gameData);
    final TechnologyDelegate delegate = startTech(newDelegateBridge(germans), "germanTech");

    // The miss leaves the token with the player.
    assertThat(delegate.rollTech(1, firstChart(germans), 1, null).isError()).isFalse();
    assertThat(germans.getResources().getQuantity(TECH_TOKENS)).isEqualTo(1);

    assertThat(delegate.rollTech(1, firstChart(germans), 0, null).isError()).isTrue();
  }

  @Test
  void rollIsRefusedWhenNoTechIsChosen() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    final IDelegateBridge bridge = newDelegateBridge(germans(gameData));
    final TechnologyDelegate delegate = startTech(bridge, "germanTech");

    assertRefused(delegate.rollTech(1, null, 0, null), bridge);
    assertRefused(delegate.rollTech(1, new TechnologyFrontier("", gameData), 0, null), bridge);
  }

  @Test
  void rollIsRefusedWhenThePlayerAlreadyHasTheTech() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    final GamePlayer germans = germans(gameData);
    final TechnologyFrontier rockets = rockets(gameData);
    TechTracker.addAdvance(germans, newDelegateBridge(germans), rockets.getTechs().get(0));
    final IDelegateBridge bridge = newDelegateBridge(germans);
    final TechnologyDelegate delegate = startTech(bridge, "germanTech");

    assertRefused(delegate.rollTech(1, rockets, 0, null), bridge);
  }

  @Test
  void rollIsRefusedWhenAPlayerWhoDoesNotHelpPays() {
    final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
    final GamePlayer british = british(gameData);
    final IDelegateBridge bridge = newDelegateBridge(british);
    final TechnologyDelegate delegate = startTech(bridge, "britishTech");

    assertRefused(
        delegate.rollTech(
            1, firstChart(british), 1, IntegerMap.of(Map.of(germans(gameData), 5, british, 0))),
        bridge);
  }

  @Test
  void helperMayPayAllOfTheRoll() {
    final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
    final GamePlayer british = british(gameData);
    final GamePlayer pacific = gameData.getPlayerList().getPlayerId("UK_Pacific");
    final int britishPus = british.getResources().getQuantity(PUS);
    final int pacificPus = pacific.getResources().getQuantity(PUS);
    final IDelegateBridge bridge = newDelegateBridge(british);

    final TechResults results =
        startTech(bridge, "britishTech")
            .rollTech(1, firstChart(british), 1, IntegerMap.of(Map.of(pacific, 5, british, 0)));

    assertThat(results.isError()).isFalse();
    assertThat(british.getResources().getQuantity(PUS)).isEqualTo(britishPus);
    assertThat(pacific.getResources().getQuantity(PUS)).isEqualTo(pacificPus - 5);
  }
}
