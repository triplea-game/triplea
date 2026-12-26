package games.strategy.triplea.delegate;

import static games.strategy.triplea.Constants.PUS;
import static games.strategy.triplea.Constants.SELECTABLE_TECH_ROLL;
import static games.strategy.triplea.Constants.TECH_TOKENS;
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
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.TechnologyFrontier;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.history.IDelegateHistoryWriter;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.triplea.io.IoUtils;

/** The Germans pay 5 PUs for a tech roll and get a 6, which is a hit. */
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
}
