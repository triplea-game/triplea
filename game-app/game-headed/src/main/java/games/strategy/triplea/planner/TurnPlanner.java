package games.strategy.triplea.planner;

import com.google.common.collect.Iterables;
import games.strategy.engine.ClientFileSystemHelper;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.ResourceCollection;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.framework.I18n;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.UndoableMove;
import games.strategy.triplea.formatter.MyFormatter;
import games.strategy.triplea.planner.Badge.Button;
import games.strategy.triplea.planner.Badge.Hit;
import games.strategy.triplea.ui.MouseDetails;
import games.strategy.triplea.ui.PlannedProductionPanel;
import games.strategy.triplea.ui.TripleAFrame;
import games.strategy.triplea.ui.UnitChooser;
import games.strategy.triplea.ui.panels.map.MapOverlay;
import games.strategy.triplea.ui.panels.map.MapPanel;
import games.strategy.triplea.ui.panels.map.MapRouteDrawer;
import games.strategy.triplea.util.UnitSeparator;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import javax.swing.Action;
import javax.swing.ButtonModel;
import javax.swing.JButton;
import javax.swing.JOptionPane;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import lombok.Getter;
import org.triplea.java.collections.IntegerMap;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.SwingAction;

/**
 * Shows planned moves as arrows on the map and lets the player change and make them. While it is
 * switched on, clicks on the map plan moves instead of making them. Used on the EDT only.
 */
public class TurnPlanner implements MapOverlay {
  private static final int MULTI_SELECT_NUMBER = 10;
  private static final Color THIS_TURN_COLOR = new Color(200, 0, 0);
  private static final Color LATER_COLOR = new Color(0, 50, 180);

  /**
   * Units that wait for a destination.
   *
   * @param arrivals The planned moves that bring them to the start, empty if they are there now.
   */
  private record Selection(Set<UUID> arrivals, Territory start, Collection<Unit> units) {}

  private final TripleAFrame frame;
  private final GameData gameData;
  private final TurnPlans plans;
  @Getter private final ButtonModel switchModel = new JToggleButton.ToggleButtonModel();

  @Getter
  private final JButton makeAllButton =
      new JButtonBuilder()
          .title(I18n.text("actions.TurnPlanner.makeAll"))
          .actionListener(this::makeAllMoves)
          .build();

  @Getter
  private final Action planPurchaseAction =
      SwingAction.of(I18n.text("actions.TurnPlanner.planPurchase"), this::planPurchase);

  private final AtomicBoolean isRefreshPending = new AtomicBoolean(false);
  private List<PlannedTrip> trips = List.of();
  private Optional<Hit> hit = Optional.empty();
  private @Nullable Selection selection = null;
  private @Nullable Territory destination = null;

  public TurnPlanner(final TripleAFrame frame) {
    this.frame = frame;
    gameData = frame.getGame().getData();
    final List<GamePlayer> localPlayers =
        gameData.getPlayerList().getPlayers().stream()
            .filter(frame.getLocalPlayers()::playing)
            .toList();
    plans =
        new TurnPlans(
            gameData,
            localPlayers,
            new TurnPlanFiles(ClientFileSystemHelper.getUserRootFolder().resolve("turnPlans")));
    switchModel.setEnabled(!localPlayers.isEmpty());
    switchModel.addItemListener(event -> onSwitched());
    makeAllButton.setVisible(false);
    planPurchaseAction.setEnabled(false);
    gameData.addDataChangeListener(change -> refreshSoon());
  }

  private void onSwitched() {
    select(null);
    if (isOn()) {
      frame.prepareForPlanning();
    }
    makeAllButton.setVisible(isOn());
    enablePlanPurchase();
  }

  private void enablePlanPurchase() {
    planPurchaseAction.setEnabled(isOn() && !plans.getPurchasePlanners().isEmpty());
  }

  public boolean isOn() {
    return switchModel.isSelected();
  }

  /** The history shows another state of the game than the one that is planned for. */
  @Override
  public boolean isActive() {
    return isOn() && getMap().getData() == gameData;
  }

  /** Called when the game goes to another step. */
  public void updateStep() {
    final Map<PlannedMove, String> removed = plans.updateStep();
    if (!removed.isEmpty()) {
      frame.notifyMessageOffEdt(
          "<html>"
              + I18n.text("actions.TurnPlanner.removed")
              + "<br><br>"
              + removed.entrySet().stream()
                  .map(refusal -> describe(refusal.getKey(), refusal.getValue()))
                  .collect(Collectors.joining("<br>")),
          I18n.text("actions.TurnPlanner.removedTitle"));
    }
    enablePlanPurchase();
    refreshSoon();
  }

  /** Called with the moves made in the current phase, whenever they may have changed. */
  public void setMovesMade(final List<UndoableMove> movesMade) {
    plans.setMovesMade(movesMade);
    refreshSoon();
  }

  /** Changes to the game come in bursts, so this handles those that wait together. */
  private void refreshSoon() {
    if (!isRefreshPending.getAndSet(true)) {
      SwingUtilities.invokeLater(
          () -> {
            isRefreshPending.set(false);
            refresh();
          });
    }
  }

  private void refresh() {
    if (!isOn()) {
      return;
    }
    trips =
        getPreviewRoute()
            .map(route -> plans.getTripsWith(selection.arrivals(), selection.units(), route))
            .orElseGet(plans::getTripsLeft);
    makeAllButton.setEnabled(trips.stream().anyMatch(this::canMakeNow));
    getMap().repaint();
  }

  private Optional<Route> getPreviewRoute() {
    if (selection == null || destination == null || destination.equals(selection.start())) {
      return Optional.empty();
    }
    return plans.findRoute(selection.start(), destination, selection.units());
  }

  @Override
  public void paint(final Graphics2D graphics, final MapRouteDrawer routeDrawer) {
    for (final PlannedTrip trip : trips) {
      routeDrawer.drawPlannedRoute(
          graphics,
          trip.move().route().stream().map(gameData.getMap()::getTerritoryOrThrow).toList(),
          trip.legThisTurn().map(leg -> leg.route().size() - 1).orElse(0));
    }
    final List<Badge> badges = placeBadges();
    badges.forEach(badge -> drawBadge(graphics, routeDrawer, badge, List.of()));
    hit.map(Hit::badge)
        .filter(badges::contains)
        .ifPresent(badge -> drawBadge(graphics, routeDrawer, badge, List.of("+", "\u00D7")));
  }

  private void drawBadge(
      final Graphics2D graphics,
      final MapRouteDrawer routeDrawer,
      final Badge badge,
      final List<String> buttons) {
    final String number =
        badge.isEnd() && plans.getRefusal(badge.trip().move()).isPresent()
            ? "!"
            : badge.turn().map(String::valueOf).orElse("?");
    final boolean isThisTurn = badge.turn().filter(turn -> turn == 1).isPresent();
    routeDrawer.drawImage(
        graphics,
        BadgeImages.draw(
            Stream.concat(Stream.of(number), buttons.stream()).toList(),
            isThisTurn ? THIS_TURN_COLOR : LATER_COLOR),
        badge.position(),
        BadgeImages.ANCHOR);
  }

  private List<Badge> placeBadges() {
    return Badge.placeBadges(
        trips,
        territory ->
            getMap()
                .getUiContext()
                .getMapData()
                .getCenter(gameData.getMap().getTerritoryOrThrow(territory)),
        getMap().getScale());
  }

  /** While units wait for a destination, a click means the territory, also under a badge. */
  private Optional<Hit> findHit(final MouseDetails mouse) {
    if (selection != null) {
      return Optional.empty();
    }
    final Point2D point = mouse.getMapPoint();
    return Badge.findHit(placeBadges(), hit.map(Hit::badge), point, getMap().getScale());
  }

  @Override
  public void mouseMoved(@Nullable final Territory territory, final MouseDetails mouse) {
    final Optional<Hit> newHit = findHit(mouse);
    if (!newHit.equals(hit)) {
      hit = newHit;
      showStatus();
      getMap().repaint();
    }
    if (selection != null) {
      highlight(selection.units());
    }
    if (selection != null && territory != null && !territory.equals(destination)) {
      destination = territory;
      refresh();
    }
  }

  @Override
  public void mouseExited() {
    hit = Optional.empty();
    showStatus();
    getMap().repaint();
  }

  @Override
  public void mouseTaken() {
    select(null);
  }

  @Override
  public void mouseReleased(
      final List<Unit> units, @Nullable final Territory territory, final MouseDetails mouse) {
    if (mouse.isRightButton()) {
      if (selection != null && !getMap().wasLastActionDraggingAndReset()) {
        drop(mouse);
      }
      return;
    }
    if (mouse.getButton() != MouseEvent.BUTTON1) {
      return;
    }
    final Optional<Hit> clicked = findHit(mouse);
    if (clicked.isPresent()) {
      press(clicked.get());
    } else if (territory != null) {
      if (selection == null || territory.equals(selection.start())) {
        pick(units, territory, mouse);
      } else {
        destination = territory;
        getPreviewRoute()
            .ifPresent(route -> plans.addMove(selection.arrivals(), selection.units(), route));
        select(null);
      }
    }
  }

  private void press(final Hit clicked) {
    final PlannedTrip trip = clicked.badge().trip();
    if (clicked.button() == Button.REMOVE) {
      plans.removeMove(trip.move());
      select(null);
    } else if (clicked.button() == Button.NUMBER && canMakeNow(trip)) {
      makeMove(trip);
    } else {
      planOn(trip);
    }
  }

  private void planOn(final PlannedTrip trip) {
    final List<Unit> arrived = trip.move().units().stream().map(gameData.getUnits()::get).toList();
    final Territory start = gameData.getMap().getTerritoryOrThrow(trip.move().end());
    final Collection<Unit> units =
        arrived.size() == 1 ? arrived : letPlayerChoose(arrived, arrived, start);
    select(units.isEmpty() ? null : new Selection(Set.of(trip.move().id()), start, units));
  }

  private void pick(final List<Unit> stack, final Territory territory, final MouseDetails mouse) {
    final Collection<Unit> picked = selection == null ? List.of() : selection.units();
    final Collection<GamePlayer> players =
        picked.isEmpty() ? plans.getPlanningPlayers() : List.of(ownerOf(picked));
    final Collection<Unit> candidates;
    try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
      candidates =
          (stack.isEmpty() || mouse.isShiftDown() ? territory.getUnits() : stack)
              .stream()
                  .filter(Matches.unitCanMove())
                  .filter(unit -> players.contains(unit.getOwner()))
                  .toList();
    }
    if (candidates.isEmpty()) {
      return;
    }
    final Collection<Unit> units =
        stack.isEmpty() && !mouse.isShiftDown()
            ? letPlayerChoose(candidates, picked, territory)
            : UnitPicker.pickMore(
                picked,
                candidates.stream().filter(Matches.unitIsOwnedBy(ownerOf(candidates))).toList(),
                getPlannedUnits(),
                getPickCount(mouse));
    if (!units.isEmpty()) {
      final Set<UUID> arrivals = selection == null ? Set.of() : selection.arrivals();
      select(new Selection(arrivals, territory, units));
    }
  }

  private static int getPickCount(final MouseDetails mouse) {
    if (mouse.isShiftDown() || mouse.isControlDown()) {
      return Integer.MAX_VALUE;
    }
    return mouse.isAltDown() ? MULTI_SELECT_NUMBER : 1;
  }

  private Set<UUID> getPlannedUnits() {
    return trips.stream().flatMap(trip -> trip.move().units().stream()).collect(Collectors.toSet());
  }

  /** Returns no units if the player cancels. */
  private Collection<Unit> letPlayerChoose(
      final Collection<Unit> units, final Collection<Unit> defaults, final Territory territory) {
    final UnitChooser chooser =
        new UnitChooser(
            units,
            defaults,
            null,
            UnitSeparator.SeparatorCategories.builder().build(),
            false,
            getMap().getUiContext(),
            chosen -> chosen.stream().map(Unit::getOwner).distinct().count() <= 1);
    final int option =
        JOptionPane.showConfirmDialog(
            frame,
            chooser,
            I18n.text("actions.TurnPlanner.chooseUnits", territory.getName()),
            JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE);
    return option == JOptionPane.OK_OPTION ? chooser.getSelected(false) : List.of();
  }

  /** Drops the unit that was picked last, or all with the control key. */
  private void drop(final MouseDetails mouse) {
    final List<Unit> units = new ArrayList<>(selection.units());
    units.removeLast();
    select(
        units.isEmpty() || mouse.isControlDown()
            ? null
            : new Selection(selection.arrivals(), selection.start(), units));
  }

  private void select(@Nullable final Selection newSelection) {
    selection = newSelection;
    destination = null;
    hit = Optional.empty();
    highlight(selection == null ? List.of() : selection.units());
    showStatus();
    refresh();
  }

  /** The panel of the move phase highlights units too, so this must be repeated. */
  private void highlight(final Collection<Unit> units) {
    final Collection<Collection<Unit>> highlighted = units.isEmpty() ? List.of() : List.of(units);
    if (!getMap().getHighlightedUnits().equals(highlighted)) {
      getMap().setUnitHighlight(highlighted);
    }
  }

  private void showStatus() {
    frame.getBottomBar().setStatusAndClearIcon(getStatus());
  }

  private String getStatus() {
    if (hit.isPresent()) {
      final PlannedTrip trip = hit.get().badge().trip();
      final String help =
          switch (hit.get().button()) {
            case NUMBER ->
                plans
                    .getRefusal(trip.move())
                    .orElseGet(
                        () ->
                            canMakeNow(trip)
                                ? I18n.text("actions.TurnPlanner.clickToMove")
                                : I18n.text("actions.TurnPlanner.clickToPlanOn"));
            case PLAN_ON -> I18n.text("actions.TurnPlanner.clickToPlanOn");
            case REMOVE -> I18n.text("actions.TurnPlanner.clickToRemove");
          };
      return describe(trip.move(), help);
    }
    return selection == null
        ? ""
        : I18n.text(
            "actions.TurnPlanner.clickDestination",
            MyFormatter.unitsToTextNoOwner(selection.units()),
            selection.start().getName());
  }

  private String describe(final PlannedMove move, final String remark) {
    return I18n.text(
        "actions.TurnPlanner.move",
        MyFormatter.unitsToTextNoOwner(
            move.units().stream().map(gameData.getUnits()::get).toList()),
        move.start(),
        move.end(),
        remark);
  }

  private boolean canMakeNow(final PlannedTrip trip) {
    return frame.getMovePanel().isPresent()
        && gameData
            .getUnits()
            .get(trip.move().units().iterator().next())
            .isOwnedBy(getPlayerAtTurn())
        && plans.canStart(trip);
  }

  private void makeMove(final PlannedTrip trip) {
    final TurnPlan plan = plans.getPlan(getPlayerAtTurn());
    select(null);
    frame
        .getMovePanel()
        .ifPresent(
            panel ->
                panel.makePlannedMoves(
                    moveDelegate ->
                        new TurnPlanMover(gameData, moveDelegate).makeMove(plan, trip.move().id()),
                    this::showRefusals));
  }

  private void makeAllMoves() {
    final TurnPlan plan = plans.getPlan(getPlayerAtTurn());
    select(null);
    frame
        .getMovePanel()
        .ifPresent(
            panel ->
                panel.makePlannedMoves(
                    moveDelegate -> new TurnPlanMover(gameData, moveDelegate).makeAllMoves(plan),
                    this::showRefusals));
  }

  private void planPurchase() {
    final List<GamePlayer> players = plans.getPurchasePlanners();
    final Optional<GamePlayer> chosen =
        players.size() > 1 ? letPlayerChoose(players) : players.stream().findFirst();
    chosen.ifPresent(this::openPurchase);
  }

  private void openPurchase(final GamePlayer player) {
    final ResourceCollection budget = plans.getBudget(player);
    final IntegerMap<ProductionRule> shown = getPurchase(player);
    plans.changePurchase(
        player,
        shown,
        PlannedProductionPanel.getProduction(
            player, frame, gameData, budget, shown, getMap().getUiContext()));
  }

  private Optional<GamePlayer> letPlayerChoose(final List<GamePlayer> players) {
    final Object[] names = players.stream().map(GamePlayer::getName).toArray();
    final Object name =
        JOptionPane.showInputDialog(
            frame,
            I18n.text("actions.TurnPlanner.choosePlayer"),
            I18n.text("actions.TurnPlanner.planPurchase"),
            JOptionPane.PLAIN_MESSAGE,
            null,
            names,
            names[0]);
    return players.stream().filter(player -> player.getName().equals(name)).findFirst();
  }

  /** Returns what the player can buy of the planned purchase, after telling what they can't. */
  public IntegerMap<ProductionRule> getPurchase(final GamePlayer player) {
    final PlannedPurchase purchase = plans.getPurchase(player);
    if (!purchase.leftOut().isEmpty()) {
      JOptionPane.showMessageDialog(
          frame,
          I18n.text(
              "actions.TurnPlanner.leftOut",
              MyFormatter.integerDefaultNamedMapToString(purchase.leftOut(), ", ", " ", true)),
          I18n.text("actions.TurnPlanner.purchaseTitle", player.getName()),
          JOptionPane.INFORMATION_MESSAGE);
    }
    return purchase.rules();
  }

  private void showRefusals(final Map<PlannedMove, String> refusals) {
    plans.addRefusals(refusals);
    refreshSoon();
    if (refusals.size() == 1) {
      final Map.Entry<PlannedMove, String> refusal = Iterables.getOnlyElement(refusals.entrySet());
      frame.setStatusErrorMessage(describe(refusal.getKey(), refusal.getValue()));
    } else if (!refusals.isEmpty()) {
      frame.setStatusErrorMessage(I18n.text("actions.TurnPlanner.refused", refusals.size()));
    }
  }

  private GamePlayer getPlayerAtTurn() {
    try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
      return gameData.getSequence().getStep().getPlayerId();
    }
  }

  private static GamePlayer ownerOf(final Collection<Unit> units) {
    return units.iterator().next().getOwner();
  }

  private MapPanel getMap() {
    return frame.getMapPanel();
  }
}
