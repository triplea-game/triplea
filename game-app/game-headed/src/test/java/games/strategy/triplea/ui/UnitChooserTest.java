package games.strategy.triplea.ui;

import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ResourceLoader;
import games.strategy.triplea.delegate.data.CasualtyList;
import games.strategy.triplea.ui.UnitChooser.ChooserEntry.UnitChooserEntryIcon;
import games.strategy.triplea.xml.TestMapGameData;
import games.strategy.ui.ScrollableTextField;
import java.awt.Component;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;

class UnitChooserTest {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final List<Unit> twoHitBattleships = battleship(gameData).create(2, british(gameData));

  @Test
  void oneHitOffersNoDamagedBattleship() {
    final UnitChooser chooser = givenCasualtyChooser();

    chooser.setMax(1);

    assertThat(visibleIcons(chooser)).extracting(icon -> icon.damaged).containsExactly(false);
    assertThat(visibleHitFields(chooser)).hasSize(1);
  }

  @Test
  void twoHitsOfferDamagedBattleshipToSink() {
    final UnitChooser chooser = givenCasualtyChooser();

    chooser.setMax(2);

    assertThat(visibleIcons(chooser)).extracting(icon -> icon.damaged).containsExactly(false, true);
    assertThat(visibleHitFields(chooser)).hasSize(2);
  }

  @Test
  void singleHitDamagesBattleshipWithoutSinkingIt() {
    final UnitChooser chooser = givenCasualtyChooser();
    chooser.setMax(1);

    chooser.entries.get(0).set(1);

    assertThat(chooser.getSelectedDamagedMultipleHitPointUnits()).hasSize(1);
    assertThat(chooser.getSelected(false)).isEmpty();
  }

  private UnitChooser givenCasualtyChooser() {
    final UiContext uiContext = mock(UiContext.class);
    final ResourceLoader resourceLoader = mock(ResourceLoader.class);
    when(resourceLoader.loadPropertyFile(any())).thenReturn(new Properties());
    when(uiContext.getResourceLoader()).thenReturn(resourceLoader);
    final TooltipProperties tooltipProperties = new TooltipProperties(uiContext);
    when(uiContext.getTooltipProperties()).thenReturn(tooltipProperties);
    return new UnitChooser(
        twoHitBattleships, new CasualtyList(), Map.of(), false, false, true, uiContext);
  }

  private static List<UnitChooserEntryIcon> visibleIcons(final UnitChooser chooser) {
    return visibleComponents(chooser, UnitChooserEntryIcon.class);
  }

  private static List<ScrollableTextField> visibleHitFields(final UnitChooser chooser) {
    return visibleComponents(chooser, ScrollableTextField.class);
  }

  private static <T extends Component> List<T> visibleComponents(
      final UnitChooser chooser, final Class<T> type) {
    return Arrays.stream(chooser.getComponents())
        .filter(Component::isVisible)
        .filter(type::isInstance)
        .map(type::cast)
        .toList();
  }
}
