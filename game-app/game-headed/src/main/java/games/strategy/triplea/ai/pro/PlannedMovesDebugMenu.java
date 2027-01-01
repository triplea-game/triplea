package games.strategy.triplea.ai.pro;

import games.strategy.engine.framework.I18n;
import games.strategy.triplea.ai.AiPause;
import games.strategy.triplea.ui.TripleAFrame;
import games.strategy.triplea.ui.menubar.debug.AiPlayerDebugAction;
import games.strategy.triplea.ui.menubar.debug.AiPlayerDebugOption;
import games.strategy.triplea.ui.panels.map.MapPanel;
import games.strategy.triplea.ui.panels.map.MapRouteDrawer;
import java.awt.Graphics2D;
import java.awt.event.ItemListener;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import javax.swing.ButtonModel;
import javax.swing.SwingUtilities;
import lombok.experimental.UtilityClass;
import org.triplea.swing.key.binding.KeyCode;

/** Builds the options that show on the map what the Pro AIs on this computer are about to do. */
@UtilityClass
public final class PlannedMovesDebugMenu {

  public static List<AiPlayerDebugOption> buildDebugOptions(final TripleAFrame frame) {
    final List<AbstractProAi> ais =
        frame.getLocalPlayers().getLocalPlayers().stream()
            .filter(AbstractProAi.class::isInstance)
            .map(AbstractProAi.class::cast)
            .toList();
    final List<ProPlannedMoves> plans =
        ais.stream().map(ai -> ai.getProData().getPlannedMoves()).toList();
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
            .build(),
        AiPlayerDebugOption.builder()
            .title(I18n.text("game.DebugMenu.showPredictedBoard"))
            .optionType(AiPlayerDebugOption.OptionType.ON_OFF)
            .actionListener(action -> showPredictedBoard(ais, plans, frame, action))
            .mnemonic(KeyCode.B.getInputEventCode())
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
    final Runnable repaint = mapPanel::repaint;
    plans.forEach(plan -> plan.addChangeListener(repaint));
    action.onDeselect(
        () -> {
          plans.forEach(plan -> plan.removeChangeListener(repaint));
          mapPanel.removePainter(painter);
        });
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

  /** Only while the AI is paused: the map would otherwise not show what it is doing. */
  private static void showPredictedBoard(
      final List<AbstractProAi> ais,
      final List<ProPlannedMoves> plans,
      final TripleAFrame frame,
      final AiPlayerDebugAction action) {
    final ButtonModel pauseModel = frame.getAiPauseModel();
    final Runnable update =
        () ->
            frame.showBoard(
                ais.stream()
                    .filter(ai -> pauseModel.isSelected())
                    .filter(
                        ai -> ai.getGamePlayer().equals(frame.getUiContext().getCurrentPlayer()))
                    .map(
                        ai ->
                            ai.getProData()
                                .getPlannedMoves()
                                .getPredictedBoard(frame.getGame().getData()))
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse(null));
    final ItemListener pauseListener = event -> update.run();
    // A plan can get ready after the player has paused
    final Runnable planListener = () -> SwingUtilities.invokeLater(update);
    pauseModel.addItemListener(pauseListener);
    plans.forEach(plan -> plan.addChangeListener(planListener));
    update.run();
    action.onDeselect(
        () -> {
          pauseModel.removeItemListener(pauseListener);
          plans.forEach(plan -> plan.removeChangeListener(planListener));
          frame.showBoard(null);
        });
  }
}
