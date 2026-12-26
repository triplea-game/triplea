package games.strategy.triplea.delegate;

import static games.strategy.triplea.Constants.PUS;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.TechnologyFrontier;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.triplea.delegate.data.TechResults;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

/** A tech roll costs 5 PUs. In World War II v3 and Global 1940 it's paid through a tech token. */
class TechnologyDelegateTest extends AbstractClientSettingTestCase {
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
