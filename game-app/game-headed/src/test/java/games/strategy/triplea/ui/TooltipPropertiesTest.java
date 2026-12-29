package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.ResourceLoader;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Properties;
import org.junit.jupiter.api.Test;

class TooltipPropertiesTest {
  private final GameData gameData = TestMapGameData.GLOBAL1940.getGameData();
  private final GamePlayer germans = gameData.getPlayerList().getPlayerId("Germans");
  private final UnitType carrier = gameData.getUnitTypeList().getUnitTypeOrThrow("carrier");

  @Test
  void unitHoverShowsTuvBelowTheName() {
    final UiContext uiContext = givenUiContext(new Properties());

    assertThat(MapUnitTooltipManager.getTooltipTextForUnit(carrier, germans, 2, uiContext))
        .startsWith("<b>2 Carrier (Germans)</b><br />TUV: <b>16</b><br />Type: <b>Sea</b>");
  }

  @Test
  void tuvIsShownWithTheMapsOwnText() {
    final Properties mapTexts = new Properties();
    mapTexts.setProperty("tooltip.unit.carrier", "Carries two planes");

    assertThat(givenUiContext(mapTexts).getTooltipProperties().getTooltipWithTuv(carrier, germans))
        .isEqualTo("TUV: <b>16</b><br />Carries two planes");
  }

  @Test
  void tuvFollowsThePlayersPrices() {
    final TooltipProperties tooltips = givenUiContext(new Properties()).getTooltipProperties();
    assertThat(tooltips.getTooltipWithTuv(carrier, germans)).startsWith("TUV: <b>16</b>");

    final ProductionRule normal = productionRule("buyCarrier");
    final ProductionRule cheaper = productionRule("buyCarrierShipyards");
    gameData.performChange(
        ChangeFactory.removeProductionRule(normal, germans.getProductionFrontier()));
    gameData.performChange(
        ChangeFactory.addProductionRule(cheaper, germans.getProductionFrontier()));

    assertThat(tooltips.getTooltipWithTuv(carrier, germans)).startsWith("TUV: <b>13</b>");
  }

  @Test
  void unitWithoutTuvShowsNone() {
    final GameData delegateTest = TestMapGameData.DELEGATE_TEST.getGameData();
    final GamePlayer british = delegateTest.getPlayerList().getPlayerId("British");
    final TooltipProperties tooltips = givenUiContext(new Properties()).getTooltipProperties();
    final UnitType unpriced = delegateTest.getUnitTypeList().getUnitTypeOrThrow("factory2");

    assertThat(tooltips.getTooltipWithTuv(unpriced, british))
        .isEqualTo(tooltips.getTooltip(unpriced, british));
  }

  @Test
  void mapWithoutPusShowsNoTuv() {
    final GameData noPus = TestMapGameData.GAME_EXAMPLE.getGameData();
    final GamePlayer player = noPus.getPlayerList().getPlayers().getFirst();
    final UnitType unitType = noPus.getUnitTypeList().iterator().next();
    final TooltipProperties tooltips = givenUiContext(new Properties()).getTooltipProperties();

    assertThat(tooltips.getTooltipWithTuv(unitType, player))
        .isEqualTo(tooltips.getTooltip(unitType, player));
  }

  private ProductionRule productionRule(final String name) {
    return gameData.getProductionRuleList().getProductionRule(name);
  }

  private static UiContext givenUiContext(final Properties mapTexts) {
    final UiContext uiContext = mock(UiContext.class);
    final ResourceLoader resourceLoader = mock(ResourceLoader.class);
    when(resourceLoader.loadPropertyFile(any())).thenReturn(mapTexts);
    when(uiContext.getResourceLoader()).thenReturn(resourceLoader);
    final TooltipProperties tooltipProperties = new TooltipProperties(uiContext);
    when(uiContext.getTooltipProperties()).thenReturn(tooltipProperties);
    return uiContext;
  }
}
