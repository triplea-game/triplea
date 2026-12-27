package games.strategy.triplea.ai.pro;

import games.strategy.engine.framework.I18n;
import games.strategy.triplea.ai.AiPause;
import games.strategy.triplea.ui.TripleAFrame;
import games.strategy.triplea.ui.menubar.debug.AiPlayerDebugAction;
import games.strategy.triplea.ui.menubar.debug.AiPlayerDebugOption;
import games.strategy.triplea.ui.panels.map.MapPanel;
import games.strategy.triplea.ui.panels.map.MapRouteDrawer;
import java.awt.Graphics2D;
import java.util.List;
import java.util.function.BiConsumer;
import javax.swing.SwingUtilities;
import lombok.experimental.UtilityClass;
import org.triplea.swing.key.binding.KeyCode;

/** Builds the options that show on the map what the Pro AIs on this computer are about to do. */
@UtilityClass
public final class PlannedMovesDebugMenu {

  public static List<AiPlayerDebugOption> buildDebugOptions(final TripleAFrame frame) {
    final List<ProPlannedMoves> plans =
        frame.getLocalPlayers().getLocalPlayers().stream()
            .filter(AbstractProAi.class::isInstance)
            .map(player -> ((AbstractProAi) player).getProData().getPlannedMoves())
            .toList();
    return List.of(
        AiPlayerDebugOption.builder()
            .title(I18n.text("game.DebugMenu.showPlannedMoves"))
            .optionType(AiPlayerDebugOption.OptionType.ON_OFF)
            .actionListener(action -> showPlannedMoves(plans, frame.getMapPanel(), action))
            .mnemonic(KeyCode.M.getInputEventCode())
            .build(),
        AiPlayerDebugOption.builder()
            .title(I18n.text("game.DebugMenu.pauseWhenPlanned"))
            .optionType(AiPlayerDebugOption.OptionType.ON_OFF)
            .actionListener(action -> pauseWhenPlanned(plans, frame, action))
            .mnemonic(KeyCode.P.getInputEventCode())
            .build());
  }

  private static void showPlannedMoves(
      final List<ProPlannedMoves> plans,
      final MapPanel mapPanel,
      final AiPlayerDebugAction action) {
    // What the AI decides on again later is blue, the rest is red.
    final BiConsumer<Graphics2D, MapRouteDrawer> painter =
        (graphics, routeDrawer) ->
            plans.stream()
                .flatMap(plan -> plan.getMoves().stream())
                .forEach(
                    move ->
                        routeDrawer.drawPlannedRoute(
                            graphics, move.route(), move.forecast() ? 0 : move.route().size() - 1));
    mapPanel.addPainter(painter);
    plans.forEach(plan -> plan.setChangeListener(mapPanel::repaint));
    action.onDeselect(() -> mapPanel.removePainter(painter));
  }

  private static void pauseWhenPlanned(
      final List<ProPlannedMoves> plans,
      final TripleAFrame frame,
      final AiPlayerDebugAction action) {
    plans.forEach(
        plan ->
            plan.setTurnPlannedListener(
                () -> {
                  AiPause.pause();
                  SwingUtilities.invokeLater(() -> frame.getAiPauseModel().setSelected(true));
                }));
    action.onDeselect(() -> plans.forEach(plan -> plan.setTurnPlannedListener(() -> {})));
  }
}
