package games.strategy.triplea.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.data.TechRoll;
import games.strategy.triplea.ui.panels.map.MapPanel;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.concurrent.CompletableFuture;
import javax.swing.JOptionPane;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;
import org.mockito.MockedStatic;

final class TechPanelTest {
  private final GameData ww2v3 = TestMapGameData.WW2V3_1941.getGameData();
  private final MapPanel mapPanel = mock(MapPanel.class);

  @BeforeEach
  void setUp() {
    final UiContext uiContext = mock(UiContext.class);
    when(mapPanel.getUiContext()).thenReturn(uiContext);
  }

  @Test
  void doneRollsTheTechTokensThePlayerHolds() {
    final GamePlayer germans = ww2v3.getPlayerList().getPlayerId("Germans");
    ww2v3.performChange(
        ChangeFactory.changeResourcesChange(
            germans, ww2v3.getResourceList().getResourceOrThrow(Constants.TECH_TOKENS), 2));
    final TechPanel techPanel = new TechPanel(ww2v3, mapPanel);
    techPanel.display(germans);

    final CompletableFuture<TechRoll> roll = CompletableFuture.supplyAsync(techPanel::waitForTech);
    // the panel asks which tech chart to roll for, with the first one selected
    try (MockedStatic<JOptionPane> ignored =
        mockStatic(JOptionPane.class, withSettings().mockMaker(MockMakers.INLINE))) {
      // done does nothing until the other thread waits for it
      await()
          .pollInSameThread()
          .until(
              () -> {
                techPanel.performDone();
                return roll.isDone();
              });
    }

    assertThat(roll.join()).isNotNull();
    assertThat(roll.join().getRolls()).isEqualTo(2);
  }

  @Test
  void doneBeforeTheFirstTechStepDoesNothing() {
    final TechPanel techPanel = new TechPanel(ww2v3, mapPanel);

    assertThatCode(techPanel::performDone).doesNotThrowAnyException();
  }
}
