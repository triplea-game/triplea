package games.strategy.triplea.ui.panels.map;

import static com.google.common.base.Preconditions.checkNotNull;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.Change;
import games.strategy.engine.data.ChangeAttachmentChange;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ResourceCollection;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.events.GameDataChangeListener;
import games.strategy.engine.data.events.TerritoryListener;
import games.strategy.engine.data.events.ZoomMapListener;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.triplea.Constants;
import games.strategy.triplea.delegate.EditDelegate;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.image.UnitImageFactory;
import games.strategy.triplea.odds.calculator.BattleOddsOptions;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.settings.GameSetting;
import games.strategy.triplea.ui.MouseDetails;
import games.strategy.triplea.ui.UiContext;
import games.strategy.triplea.ui.mapdata.MapData;
import games.strategy.triplea.ui.screen.SmallMapImageManager;
import games.strategy.triplea.ui.screen.Tile;
import games.strategy.triplea.ui.screen.TileManager;
import games.strategy.triplea.ui.screen.UnitsDrawer;
import games.strategy.triplea.util.UnitCategory;
import games.strategy.triplea.util.UnitSeparator;
import games.strategy.ui.ImageScrollModel;
import games.strategy.ui.ImageScrollerLargeView;
import games.strategy.ui.ImageScrollerSmallView;
import games.strategy.ui.Util;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.KeyboardFocusManager;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.text.JTextComponent;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.Range;
import org.triplea.java.Interruptibles;
import org.triplea.java.ObjectUtils;
import org.triplea.java.ThreadRunner;
import org.triplea.java.collections.CollectionUtils;
import org.triplea.java.concurrency.AsyncRunner;
import org.triplea.swing.SwingAction;
import org.triplea.util.Tuple;

/** Responsible for drawing the large map and keeping it updated. */
@Slf4j
public class MapPanel extends ImageScrollerLargeView {
  private static final double VIEW_PARTS_AT_EDGE = 6;
  private static final int POP_UP_FRAME_MS = 16;
  private static final int ZOOM_MS = 350;
  private static final long serialVersionUID = -3571551538356292556L;
  private final List<MapSelectionListener> mapSelectionListeners = new ArrayList<>();
  private final List<UnitSelectionListener> unitSelectionListeners = new ArrayList<>();
  private final List<MouseOverUnitListener> mouseOverUnitsListeners = new ArrayList<>();
  private final List<ZoomMapListener> zoomMapListeners = new ArrayList<>();
  private GameData gameData;
  // the territory that the mouse is currently over
  @Getter private @Nullable Territory currentTerritory;

  private @Nullable Territory highlightedTerritory;
  private final TerritoryHighlighter territoryHighlighter = new TerritoryHighlighter();
  private final ImageScrollerSmallView smallView;
  // units the mouse is currently over
  private @Nullable Tuple<Territory, List<Unit>> currentUnits;
  private final SmallMapImageManager smallMapImageManager;
  private @Nullable RouteDescription routeDescription;
  private final TileManager tileManager;
  private @Nullable BufferedImage mouseShadowImage = null;
  private String movementLeftForCurrentUnits = "";
  private ResourceCollection movementFuelCost;
  @Getter private volatile UiContext uiContext;
  private final ExecutorService executor =
      Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors());
  @Getter private Collection<Collection<Unit>> highlightedUnits = List.of();
  private volatile List<BattleOddsCard> battleOddsCards = List.of();
  private volatile boolean battleOddsCardsVisible = true;
  private final BattleOddsCardMouseHandler battleOddsCardMouse =
      new BattleOddsCardMouseHandler(this::repaint, () -> mouseShadowImage != null);
  private @Nullable BiConsumer<Territory, BattleOddsOptions> battleOddsOptionsListener;
  private volatile List<BattleCard> battleCards = List.of();
  private @Nullable BattleQuestion lastBattleQuestion;
  private final BattleStory battleStory = new BattleStory(this::centerOn);
  private final BattleCardControls battleCardControls =
      new BattleCardControls(
          this::repaintBattleCards,
          () -> mouseShadowImage != null,
          battleStory,
          MapPanel::currentTimeMillis);
  private final Consumer<GameSetting<Boolean>> battleCardLookChanged = setting -> repaint();
  private final Consumer<GameSetting<Integer>> battleCardUnitSizeChanged = setting -> repaint();
  private volatile boolean waitingBattlesUsable = true;
  private @Nullable JPopupMenu oddsOptionsMenu;
  private @Nullable Territory oddsOptionsMenuOf;
  private @Nullable JPopupMenu fightOptionsMenu;
  private volatile boolean farBattlesListed;
  private List<BattleCardDrawer.Hint> waitingBattleHints = List.of();
  private final WaitingBattles waitingBattles =
      new WaitingBattles(
          this::moveToNextBattle,
          this::distanceBetween,
          MapPanel::isPlayingBattlesInARow,
          MapPanel::currentTimeMillis);
  private final WaitingBattlePlaces waitingBattlePlaces = new WaitingBattlePlaces();
  private final BattleOddsCardMouseHandler waitingBattleMouse =
      new BattleOddsCardMouseHandler(this::repaint, () -> mouseShadowImage != null);
  private final Timer popUpTimer = new Timer(POP_UP_FRAME_MS, e -> showNextPopUpFrame());
  private final BattleZoom battleZoom = new BattleZoom();
  private @Nullable Timer zoomTimer;
  private Runnable lastZoomFrame = () -> {};
  private @Nullable Cursor hiddenCursor = null;
  private volatile MapRouteDrawer routeDrawer;
  private Set<Territory> countriesToUpdate = new HashSet<>();
  private final Object countriesToUpdateLock = new Object();

  private final TerritoryListener territoryListener =
      new TerritoryListener() {
        @Override
        public void unitsChanged(final Territory territory) {
          updateCountries(Set.of(territory));
        }

        @Override
        public void ownerChanged(final Territory territory) {
          smallMapImageManager.updateTerritoryOwner(territory, gameData, uiContext.getMapData());
          updateCountries(Set.of(territory));
        }

        @Override
        public void attachmentChanged(final Territory territory) {
          updateCountries(Set.of(territory));
        }
      };

  private final GameDataChangeListener dataChangeListener =
      new GameDataChangeListener() {
        @Override
        public void gameDataChanged(final Change change) {
          // find the players with tech changes
          final Set<GamePlayer> playersWithTechChange = new HashSet<>();
          getPlayersWithTechChanges(change, playersWithTechChange);
          if (!playersWithTechChange.isEmpty()
              || uiContext
                  .getUnitIconImageFactory()
                  .getUnitIconProperties()
                  .testIfConditionsHaveChanged(gameData)) {
            tileManager.resetTiles(gameData, uiContext.getMapData());
            SwingUtilities.invokeLater(MapPanel.this::repaint);
          }
        }

        private void getPlayersWithTechChanges(final Change change, final Set<GamePlayer> players) {
          if (change instanceof CompositeChange) {
            final CompositeChange composite = (CompositeChange) change;
            for (final Change item : composite.getChanges()) {
              getPlayersWithTechChanges(item, players);
            }
          } else {
            if (change instanceof ChangeAttachmentChange) {
              final ChangeAttachmentChange changeAttachment = (ChangeAttachmentChange) change;
              if (changeAttachment.getAttachmentName().equals(Constants.TECH_ATTACHMENT_NAME)) {
                players.add((GamePlayer) changeAttachment.getAttachedTo());
              }
            }
          }
        }
      };

  public MapPanel(
      final GameData data,
      final ImageScrollerSmallView smallView,
      final UiContext uiContext,
      final ImageScrollModel model,
      final Supplier<Integer> computeScrollSpeed) {
    super(uiContext.getMapData().getMapDimensions(), model);
    battleOddsCardMouse.setOptionListener(this::battleOddsOptionClicked);
    waitingBattleMouse.setClickListener(waitingBattles::clicked);
    this.uiContext = uiContext;
    this.smallView = smallView;
    tileManager = new TileManager(uiContext);
    scale = uiContext.getScale();
    routeDrawer = new MapRouteDrawer(this, uiContext.getMapData());
    smallMapImageManager =
        new SmallMapImageManager(
            smallView, uiContext.getMapImage().getSmallMapImage(), tileManager);
    movementFuelCost = new ResourceCollection(data);
    setGameData(data);

    ((ThreadPoolExecutor) executor).setKeepAliveTime(2L, TimeUnit.SECONDS);
    ((ThreadPoolExecutor) executor).allowCoreThreadTimeOut(true);

    setCursor(uiContext.getCursor());
    setDoubleBuffered(false);
    // the tab key can be for a battle card
    setFocusTraversalKeysEnabled(false);
    addFocusListener(
        new FocusAdapter() {
          @Override
          public void focusGained(final FocusEvent e) {
            battleCardControls.focusGained();
            waitingBattles.focusGained();
            repaintBattleCardHighlight();
          }

          @Override
          public void focusLost(final FocusEvent e) {
            repaintBattleCardHighlight();
          }
        });
    addMouseListener(
        new MouseAdapter() {

          private boolean is4Pressed = false;
          private boolean is5Pressed = false;
          private volatile int lastActive = -1;

          @Override
          public void mouseExited(final MouseEvent e) {
            battleCardControls.mouseMoved(new Point(-1, -1));
            if (unitsChanged(null)) {
              currentUnits = null;
              notifyMouseEnterUnit(List.of(), getTerritory(e.getX(), e.getY()));
            }
          }

          // this can't be mouseClicked, since a lot of people complain that clicking doesn't work
          // well
          @Override
          public void mouseReleased(final MouseEvent e) {
            if (battleCardControls.mouseReleased(e)
                || waitingBattleMouse.mouseReleased(e)
                || battleOddsCardMouse.mouseReleased(e)) {
              return;
            }
            final MouseDetails md = convert(e);
            final double scaledMouseX = e.getX() / scale;
            final double scaledMouseY = e.getY() / scale;
            final double x = normalizeX(scaledMouseX + getXOffset());
            final double y = normalizeY(scaledMouseY + getYOffset());
            final @Nullable Territory terr = getTerritory(x, y);
            if (terr != null) {
              notifyTerritorySelected(terr, md);
            }
            if (e.getButton() == 4 || e.getButton() == 5) {
              // the numbers 4 and 5 stand for the corresponding mouse button
              lastActive = is4Pressed && is5Pressed ? (e.getButton() == 4 ? 5 : 4) : -1;
              // we only want to change the variables if the corresponding button was released
              is4Pressed = e.getButton() != 4 && is4Pressed;
              is5Pressed = e.getButton() != 5 && is5Pressed;
              // we want to return here, because otherwise a menu might be opened
              return;
            }
            if (!unitSelectionListeners.isEmpty()) {
              Tuple<Territory, List<Unit>> tuple = tileManager.getUnitsAtPoint(x, y, gameData);
              if (tuple == null) {
                tuple = Tuple.of(terr, List.of());
              }
              notifyUnitSelected(tuple.getSecond(), tuple.getFirst(), md);
            }
          }

          @Override
          public void mousePressed(final MouseEvent e) {
            if (e.getButton() != 4 && e.getButton() != 5) {
              // The release of button 4 or 5 may not arrive here, eg: when it is let go outside
              // this panel, so pressing any other button also ends the scrolling.
              is4Pressed = false;
              is5Pressed = false;
              lastActive = -1;
              if (battleCardControls.mousePressed(e)) {
                requestFocusInWindow();
              } else if (!waitingBattleMouse.mousePressed(e)) {
                battleOddsCardMouse.mousePressed(e);
              }
              return;
            }
            is4Pressed = e.getButton() == 4 || is4Pressed;
            is5Pressed = e.getButton() == 5 || is5Pressed;
            final boolean isScrolling = lastActive != -1;
            // set before the loop starts, which ends as soon as it finds no active button
            lastActive = e.getButton();
            if (!isScrolling) {
              ThreadRunner.runInNewThread(
                  () -> {
                    // Mouse Events are different from key events
                    // That's why we're "simulating" multiple clicks while the mouse button is
                    // held down so the map keeps scrolling
                    while (lastActive != -1 && !uiContext.isShutDown()) {
                      final int diffPixel = computeScrollSpeed.get();
                      if (lastActive == 5) {
                        setTopLeft(getXOffset() + diffPixel, getYOffset());
                      } else if (lastActive == 4) {
                        setTopLeft(getXOffset() - diffPixel, getYOffset());
                      }
                      // 50ms seems to be a good interval between "clicks"
                      // changing this number changes the scroll speed
                      Interruptibles.sleep(50);
                    }
                  });
            }
          }
        });
    addMouseMotionListener(
        new MouseMotionAdapter() {
          @Override
          public void mouseMoved(final MouseEvent e) {
            final Optional<BattleCardDrawer.Hint> hint = getWaitingBattleHint();
            battleCardControls.mouseMoved(e.getPoint());
            if (hint.isPresent() || getWaitingBattleHint().isPresent()) {
              repaint();
            }
            updateMouseHoverState(convert(e), e.getX(), e.getY());
          }

          @Override
          public void mouseDragged(final MouseEvent e) {
            if (battleCardControls.mouseDragged(e)) {
              stopScrollingAtEdge();
            }
            if (waitingBattleMouse.mouseDragged(e)) {
              stopScrollingAtEdge();
            } else {
              battleOddsCardMouse.mouseDragged(e);
            }
          }
        });
    // When map is scrolled, update information about what we're hovering over.
    model.addListener(
        () ->
            SwingUtilities.invokeLater(
                () -> {
                  if (highlightedTerritory != null) {
                    currentTerritory = highlightedTerritory;
                    highlightedTerritory = null;
                    notifyMouseEntered(currentTerritory);
                  } else {
                    final PointerInfo pointer = MouseInfo.getPointerInfo();
                    if (pointer != null) {
                      final Point loc = pointer.getLocation();
                      SwingUtilities.convertPointFromScreen(loc, MapPanel.this);
                      updateMouseHoverState(null, loc.x, loc.y);
                    }
                  }
                }));
    addScrollListener((x2, y2) -> SwingUtilities.invokeLater(this::repaint));
    addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(final ComponentEvent e) {
            // Adjust scale factor to new window bounds
            setScale(getScale());
          }
        });
    executor.execute(() -> recreateTiles(data, uiContext));
    uiContext.addShutdownHook(
        () -> {
          deactivate();
          clearPendingDrawOperations();
          executor.shutdown();
          // Desperate attempt to fix a memory leak
          KeyboardFocusManager.getCurrentKeyboardFocusManager().focusNextComponent();
        });
  }

  private void updateMouseHoverState(final MouseDetails md, final int mouseX, final int mouseY) {
    final double scaledMouseX = mouseX / scale;
    final double scaledMouseY = mouseY / scale;
    final double x = normalizeX(scaledMouseX + getXOffset());
    final double y = normalizeY(scaledMouseY + getYOffset());
    final Territory terr = getTerritory(x, y);
    if (!Objects.equals(terr, currentTerritory)) {
      currentTerritory = terr;
      notifyMouseEntered(terr);
    }
    if (md != null) {
      notifyMouseMoved(terr, md);
    }
    final Tuple<Territory, List<Unit>> tuple =
        battleCardControls.isOnCard(new Point(mouseX, mouseY))
            ? null
            : tileManager.getUnitsAtPoint(x, y, gameData);
    if (unitsChanged(tuple)) {
      currentUnits = tuple;
      if (tuple == null) {
        notifyMouseEnterUnit(List.of(), getTerritory(x, y));
      } else {
        notifyMouseEnterUnit(tuple.getSecond(), tuple.getFirst());
      }
    }
  }

  private void recreateTiles(final GameData data, final UiContext uiContext) {
    this.tileManager.createTiles(new Rectangle(this.uiContext.getMapData().getMapDimensions()));
    this.tileManager.resetTiles(data, uiContext.getMapData());
  }

  public List<Unit> getMouseHoverUnits() {
    return Optional.ofNullable(currentUnits).map(Tuple::getSecond).orElse(List.of());
  }

  public GameData getData() {
    return gameData;
  }

  public boolean getEditMode() {
    final boolean isEditMode;
    // use GameData from mapPanel since it will follow current history node
    try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
      isEditMode = EditDelegate.getEditMode(gameData.getProperties());
    }
    return isEditMode;
  }

  /**
   * Switches to the context of a new map skin. Callers follow this with {@link #changeImage} and
   * {@link #resetMap} so tiles are redrawn from it.
   */
  public void setUiContext(final UiContext uiContext) {
    this.uiContext = uiContext;
    tileManager.setUiContext(uiContext);
    routeDrawer = new MapRouteDrawer(this, uiContext.getMapData());
  }

  // Beagle Code used to change map skin
  public void changeImage(final Dimension newDimensions) {
    model.setMaxBounds((int) newDimensions.getWidth(), (int) newDimensions.getHeight());
    tileManager.createTiles(new Rectangle(newDimensions));
    tileManager.resetTiles(gameData, uiContext.getMapData());
  }

  @Override
  public Dimension getPreferredSize() {
    return getImageDimensions();
  }

  @Override
  public Dimension getMinimumSize() {
    return new Dimension(200, 200);
  }

  public boolean isShowing(final Territory territory) {
    final Point territoryCenter = uiContext.getMapData().getCenter(territory);
    final Rectangle2D screenBounds =
        new Rectangle2D.Double(
            super.getXOffset(),
            super.getYOffset(),
            super.getScaledWidth(),
            super.getScaledHeight());
    return screenBounds.contains(territoryCenter);
  }

  /** Spares the player a jump of the map when there is room for a battle card already. */
  public void centerUnlessWellInView(final Territory territory) {
    final Point center = uiContext.getMapData().getCenter(territory);
    final double marginX = getScaledWidth() / VIEW_PARTS_AT_EDGE;
    final double marginY = getScaledHeight() / VIEW_PARTS_AT_EDGE;
    final Rectangle2D wellInView =
        new Rectangle2D.Double(
            getXOffset() + marginX,
            getYOffset() + marginY,
            getScaledWidth() - 2 * marginX,
            getScaledHeight() - 2 * marginY);
    if (!wellInView.contains(center)) {
      centerOn(territory);
    }
  }

  /** the units must all be in the same stack on the map, and exist in the given territory. */
  public void setUnitHighlight(@Nonnull final Collection<Collection<Unit>> units) {
    highlightedUnits = checkNotNull(units);
    SwingUtilities.invokeLater(this::repaint);
  }

  public void setBattleOddsCards(final Collection<BattleOddsCard> cards) {
    battleOddsCards = List.copyOf(cards);
    battleOddsCardMouse.forgetOffsetsExcept(
        battleOddsCards.stream().map(BattleOddsCard::territory).toList());
    SwingUtilities.invokeLater(this::closeMenuWithoutCard);
    SwingUtilities.invokeLater(this::repaint);
  }

  public void setBattleOddsCardsVisible(final boolean visible) {
    battleOddsCardsVisible = visible;
    SwingUtilities.invokeLater(
        () -> {
          if (!visible) {
            battleCards.forEach(BattleCard::close);
            closeMenuWithoutCard();
          }
          updateBattleStory();
          repaintBattleCards();
        });
    SwingUtilities.invokeLater(this::repaint);
  }

  public void setBattleOddsCardClickListener(final @Nullable Consumer<Territory> listener) {
    battleOddsCardMouse.setClickListener(listener);
  }

  public void setBattleOddsOptionsListener(
      final @Nullable BiConsumer<Territory, BattleOddsOptions> listener) {
    battleOddsOptionsListener = listener;
  }

  private void battleOddsOptionClicked(
      final BattleOddsCardDrawer.PlacedCard placed, final BattleOddsOptions.Option option) {
    final BiConsumer<Territory, BattleOddsOptions> listener = battleOddsOptionsListener;
    final Optional<BattleOddsCard> card =
        battleOddsCards.stream().filter(c -> c.territory().equals(placed.territory())).findFirst();
    if (listener == null || card.isEmpty()) {
      return;
    }
    final BattleOddsOptions current = card.get().options();
    if (option.isCheckBox()) {
      listener.accept(placed.territory(), current.toggled(option));
      return;
    }
    // drop the menu below the row, where a combo box would
    placed.optionRows().stream()
        .filter(row -> row.option() == option)
        .map(BattleOddsCardDrawer.OptionRow::bounds)
        .findFirst()
        .ifPresent(
            row -> {
              oddsOptionsMenu =
                  BattleOddsOptionsMenu.forOption(
                      option, current, chosen -> listener.accept(placed.territory(), chosen));
              oddsOptionsMenuOf = placed.territory();
              oddsOptionsMenu.show(this, row.x, row.y + row.height);
            });
  }

  private void closeMenuWithoutCard() {
    if (oddsOptionsMenu != null
        && (!battleOddsCardsVisible
            || battleOddsCards.stream()
                .noneMatch(card -> card.territory().equals(oddsOptionsMenuOf)))) {
      oddsOptionsMenu.setVisible(false);
      oddsOptionsMenu = null;
    }
  }

  public void closeFightOptions() {
    if (fightOptionsMenu != null) {
      fightOptionsMenu.setVisible(false);
      fightOptionsMenu = null;
    }
  }

  /** Shows a card for each of the battles, for the player to start one of them. */
  public void chooseBattle(final List<WaitingBattle> battles, final Consumer<WaitingBattle> fight) {
    waitingBattles.choose(battles, isBattleCardOpen(), fight);
    waitingBattleMouse.forgetOffsetsExcept(waitingBattles.getTerritories());
    if (battles.isEmpty()) {
      return;
    }
    popUpTimer.start();
    takeFocusUnlessTyping();
    repaint();
  }

  /** Shows a card for each of the battles, which somebody else starts. */
  public void showBattlesOfOthers(final List<WaitingBattle> battles) {
    waitingBattles.showOfOthers(battles);
    waitingBattleMouse.forgetOffsetsExcept(waitingBattles.getTerritories());
    popUpTimer.start();
    repaint();
  }

  /** Enter is for {@code done} once all battles have been fought. */
  public void waitForBattlesDone(final Runnable done) {
    waitingBattles.waitForDone(done);
    takeFocusUnlessTyping();
  }

  private void showNextPopUpFrame() {
    final boolean poppingUp = waitingBattles.isPoppingUp();
    if (!poppingUp && !waitingBattles.isGoingOnByItself()) {
      popUpTimer.stop();
    }
    // whoever studies a finished battle is not done yet
    if (battleOddsCardsVisible
        && waitingBattlesUsable
        && battleCards.stream().noneMatch(BattleCard::isOpenedAgain)) {
      waitingBattles.goOnWhenDue();
    }
    if (poppingUp || !popUpTimer.isRunning()) {
      repaint();
    }
  }

  private static boolean isPlayingBattlesInARow() {
    return ClientSetting.showBattlesOnMap.getValueOrThrow()
        && ClientSetting.playBattlesInARow.getValueOrThrow();
  }

  private void moveToNextBattle(final Territory territory) {
    if (!isPlayingBattlesInARow()) {
      centerOn(territory);
    } else if (battleOddsCardsVisible) {
      zoomInOnBattle(territory);
    }
  }

  private void zoomInOnBattle(final Territory territory) {
    centerOn(territory);
    zoomInOn(territory);
  }

  private void zoomInOn(final Territory territory) {
    if (ClientSetting.lockMap.getSetting()) {
      return;
    }
    finishZoom();
    final double from = scale;
    final double to =
        battleZoom.zoomIn(scale, getSize(), uiContext.getMapData().getBoundingRect(territory));
    final long start = currentTimeMillis();
    zoomTimer =
        new Timer(
            POP_UP_FRAME_MS,
            e -> {
              final double part = (currentTimeMillis() - start) / (double) ZOOM_MS;
              if (part >= 1) {
                finishZoom();
              } else {
                super.setScale(from + (to - from) * part * (2 - part));
                centerOn(territory);
                repaint();
              }
            });
    lastZoomFrame =
        () -> {
          setScale(to);
          centerOn(territory);
        };
    zoomTimer.start();
  }

  private void finishZoom() {
    if (zoomTimer != null) {
      zoomTimer.stop();
      zoomTimer = null;
      lastZoomFrame.run();
    }
  }

  private void zoomBack() {
    finishZoom();
    battleZoom
        .zoomBack(scale)
        .ifPresent(
            before -> {
              final double x = getXOffset() + getScaledWidth() / 2;
              final double y = getYOffset() + getScaledHeight() / 2;
              setScale(before);
              super.setTopLeft((int) (x - getScaledWidth() / 2), (int) (y - getScaledHeight() / 2));
            });
  }

  /** Shows the units that are there now, such as after edit mode. */
  public void updateWaitingBattles(final List<WaitingBattle> battles) {
    waitingBattles.update(battles);
    repaint();
  }

  /** The cards are out of the way in edit mode, where clicks are for the units. */
  public void setWaitingBattlesUsable(final boolean usable) {
    waitingBattlesUsable = usable;
    SwingUtilities.invokeLater(this::repaint);
  }

  private static boolean isFinishedForLong(final BattleCard card) {
    return card.isBadge() || card.isOpenedAgain();
  }

  /** The badges of earlier battles would lie below; the arrows of the card still lead to them. */
  @VisibleForTesting
  static boolean isNewestInItsTerritory(final BattleCard card, final List<BattleCard> cards) {
    return cards.stream()
        .filter(other -> other.getTerritory().equals(card.getTerritory()))
        .reduce((before, after) -> after.isBadge() && !before.isBadge() ? before : after)
        .filter(newest -> newest == card)
        .isPresent();
  }

  public boolean hasWaitingOrFinishedBattles() {
    return !waitingBattles.getTerritories().isEmpty()
        || battleCards.stream().anyMatch(MapPanel::isFinishedForLong);
  }

  public void waitingBattleStarted(final Territory territory, final BattleType type) {
    waitingBattles.started(territory, type);
    if (isPlayingBattlesInARow()) {
      zoomInOnBattle(territory);
    }
    repaint();
  }

  /** While battles go on, the map moves from one to the next, away from those before. */
  public void setFarBattlesListed(final boolean listed) {
    farBattlesListed = listed;
    repaint();
  }

  public void clearWaitingBattles() {
    waitingBattles.clear();
    zoomBack();
    waitingBattlePlaces.clear();
    waitingBattleMouse.forgetOffsetsExcept(List.of());
    repaint();
  }

  private boolean isBattleCardOpen() {
    return battleCards.stream().anyMatch(card -> !card.isBadge() && !card.isOpenedAgain());
  }

  @VisibleForTesting
  static int shortestWay(final int difference, final int mapSize, final boolean wraps) {
    final int direct = Math.abs(difference);
    return wraps ? Math.min(direct, mapSize - direct) : direct;
  }

  private double distanceBetween(final Territory from, final Territory to) {
    final MapData mapData = uiContext.getMapData();
    final Point one = mapData.getCenter(from);
    final Point other = mapData.getCenter(to);
    final Dimension size = mapData.getMapDimensions();
    return Math.hypot(
        shortestWay(one.x - other.x, size.width, mapData.scrollWrapX()),
        shortestWay(one.y - other.y, size.height, mapData.scrollWrapY()));
  }

  private void setPlacedBattleCards(final List<BattleCardDrawer.PlacedCard> placed) {
    final Point mouse = battleCardControls.getMouse();
    final boolean wasOnCard = battleCardControls.isOnCard(mouse);
    battleCardControls.setPlaced(placed);
    takeFocusForNewQuestion(placed);
    if (battleCardControls.isOnCard(mouse) != wasOnCard) {
      // a card came or went under a mouse at rest, which hides the units there or shows them again
      SwingUtilities.invokeLater(() -> updateMouseHoverState(null, mouse.x, mouse.y));
    }
  }

  private void takeFocusForNewQuestion(final List<BattleCardDrawer.PlacedCard> placed) {
    final BattleQuestion question =
        placed.stream()
            .flatMap(card -> card.card().getOpenQuestion().stream())
            .findFirst()
            .orElse(null);
    if (question != null && question != lastBattleQuestion) {
      takeFocusUnlessTyping();
    }
    lastBattleQuestion = question;
  }

  /** So that the keys work without a click, unless the player is typing, such as in the chat. */
  private void takeFocusUnlessTyping() {
    SwingUtilities.invokeLater(
        () -> {
          final Window window = SwingUtilities.getWindowAncestor(this);
          if (window != null
              && window.isFocused()
              && !(window.getFocusOwner() instanceof final JTextComponent text
                  && text.isEditable())) {
            requestFocusInWindow();
          }
        });
  }

  private void repaintBattleCardHighlight() {
    if (battleCardControls.getHighlighted().isPresent()
        || !waitingBattles.getTerritories().isEmpty()) {
      repaint();
    }
  }

  @Override
  protected void processMouseWheelEvent(final MouseWheelEvent e) {
    if (!battleCardControls.mouseWheelMoved(e)) {
      super.processMouseWheelEvent(e);
    }
  }

  /** Returns whether the key was for a battle card, so that it must not scroll the map. */
  public boolean battleCardKeyPressed(final KeyEvent e) {
    final boolean forCard = battleCardControls.keyPressed(e);
    if (forCard
        || (battleOddsCardsVisible && waitingBattlesUsable && waitingBattles.keyPressed(e))) {
      repaintBattleCardHighlight();
      e.consume();
      return true;
    }
    if (e.getKeyCode() == KeyEvent.VK_TAB && !e.isAltDown()) {
      if (e.isShiftDown()) {
        transferFocusBackward();
      } else {
        transferFocus();
      }
    }
    return false;
  }

  public void battleCardKeyReleased(final KeyEvent e) {
    battleCardControls.keyReleased(e);
    waitingBattles.keyReleased(e);
  }

  public void battleCardKeysLost() {
    battleCardControls.focusLost();
    waitingBattles.focusLost();
  }

  public void setBattleCards(final List<BattleCard> cards) {
    final Optional<BattleCard> playing = battleStory.getPlaying();
    battleCards = List.copyOf(cards);
    updateBattleStory();
    if (battleStory.getPlaying().filter(card -> !playing.equals(Optional.of(card))).isPresent()) {
      takeFocusUnlessTyping();
    }
    battleCardControls.forgetSpotsOfOthers(battleCards);
    if (isBattleCardOpen()) {
      waitingBattles.battleShown();
    } else {
      waitingBattles.lastBattleGone();
      if (waitingBattles.isGoingOnByItself()) {
        popUpTimer.start();
      }
    }
    SwingUtilities.invokeLater(this::repaintBattleCards);
  }

  private void updateBattleStory() {
    battleStory.setCards(
        battleCards.stream()
            .filter(card -> battleOddsCardsVisible || !isFinishedForLong(card))
            .toList());
  }

  /** Also draws the units again that a card shows as lost, or as they were earlier. */
  public void repaintBattleCards() {
    final Set<Territory> changed = new HashSet<>(tileManager.setEarlierUnits(getEarlierUnits()));
    changed.addAll(tileManager.setLostUnits(getLostUnits()));
    if (!changed.isEmpty()) {
      updateCountries(changed);
    }
    repaint();
  }

  /** The units at the moment of the battles that a card looks back at. */
  private Map<Territory, Map<Unit, Integer>> getEarlierUnits() {
    final Map<Territory, Map<Unit, Integer>> units = new HashMap<>();
    for (final BattleCard card : battleCards) {
      // while the map shows the history it has its own copy of the territories and units
      if (gameData.equals(card.getTerritory().getData())) {
        card.getEarlierUnitsOnMap().ifPresent(earlier -> units.put(card.getTerritory(), earlier));
      }
    }
    return units;
  }

  private Map<Territory, Set<Unit>> getLostUnits() {
    final Map<Territory, Set<Unit>> units = new HashMap<>();
    for (final BattleCard card : battleCards) {
      final Set<Unit> lost = card.getLostUnitsOnMap();
      if (!lost.isEmpty() && gameData.equals(card.getTerritory().getData())) {
        units.put(card.getTerritory(), lost);
      }
    }
    return units;
  }

  private void chooseRetreatDestination(final BattleQuestion question, final Rectangle button) {
    final JPopupMenu menu = new JPopupMenu();
    question
        .getDestinations()
        .forEach(
            territory ->
                menu.add(
                    SwingAction.of(
                        territory.getName(),
                        e -> {
                          question.setDestination(territory);
                          repaint();
                        })));
    menu.show(this, button.x, button.y + button.height);
  }

  private void chooseFightOptions(final BattleCard card, final Rectangle button) {
    final FightOptions options = card.getFightOptions();
    if (options == null) {
      showBeside(button, BattleOddsOptionsMenu.forWatching());
      return;
    }
    final JPopupMenu menu =
        BattleOddsOptionsMenu.forFight(
            options.offeredTo(card.getSideWithFightOptions()),
            options.getChosen(),
            chosen -> {
              options.choose(chosen);
              repaintBattleCards();
            },
            () -> {
              options.reset();
              repaintBattleCards();
            },
            card.getSideWithFightOptions() == Side.OFFENSE);
    showBeside(button, menu);
  }

  private void showBeside(final Rectangle button, final JPopupMenu menu) {
    fightOptionsMenu = menu;
    final int below = button.y + button.height;
    final int height = menu.getPreferredSize().height;
    menu.show(
        this, button.x, below + height > getHeight() ? Math.max(0, button.y - height) : below);
  }

  @Override
  public void addNotify() {
    super.addNotify();
    ClientSetting.showBattleBoosts.addListener(battleCardLookChanged);
    ClientSetting.showExpectedHits.addListener(battleCardLookChanged);
    ClientSetting.battleUnitsInRows.addListener(battleCardLookChanged);
    ClientSetting.battleCardUnitSize.addListener(battleCardUnitSizeChanged);
  }

  @Override
  public void removeNotify() {
    ClientSetting.showBattleBoosts.removeListener(battleCardLookChanged);
    ClientSetting.showExpectedHits.removeListener(battleCardLookChanged);
    ClientSetting.battleUnitsInRows.removeListener(battleCardLookChanged);
    ClientSetting.battleCardUnitSize.removeListener(battleCardUnitSizeChanged);
    super.removeNotify();
  }

  /** The time that the battle cards run on, in milliseconds. */
  public static long currentTimeMillis() {
    return System.nanoTime() / 1_000_000;
  }

  public void centerOnTerritoryIgnoringMapLock(final @Nonnull Territory territory) {
    final Point p = uiContext.getMapData().getCenter(territory);
    // when centering don't want the map to wrap around, e.g. if centering on hawaii
    super.setTopLeft((int) (p.x - (getScaledWidth() / 2)), (int) (p.y - (getScaledHeight() / 2)));
  }

  public void centerOn(final @Nullable Territory territory) {
    if (territory == null || ClientSetting.lockMap.getSetting()) {
      return;
    }
    centerOnTerritoryIgnoringMapLock(territory);
  }

  /**
   * Centers on a territory and highlights it, the territory highlight animation does not turn off
   * until #clearHighlight is called.
   */
  public void highlightTerritory(final Territory territory) {
    highlightTerritory(territory, AnimationDuration.INFINITE, HighlightDelay.STANDARD_DELAY);
  }

  /**
   * Centers on and highlights a territory. The highlight is a white outline that will flash.
   *
   * @param territory The territory to highlight
   * @param animationDuration Duration for how long the flashing territory animation would be
   *     active.
   * @param highlightDelay Time duration for how long before starting the flashing territory
   *     animation.
   */
  public void highlightTerritory(
      final Territory territory,
      final AnimationDuration animationDuration,
      final HighlightDelay highlightDelay) {
    centerOnTerritoryIgnoringMapLock(territory);
    highlightedTerritory = territory;
    territoryHighlighter.highlight(territory, animationDuration.frameCount, highlightDelay.delayMs);
  }

  @AllArgsConstructor(access = AccessLevel.PRIVATE)
  public enum AnimationDuration {
    STANDARD(4),
    INFINITE(Integer.MAX_VALUE);

    private final int frameCount;
  }

  @AllArgsConstructor(access = AccessLevel.PRIVATE)
  public enum HighlightDelay {
    SHORT_DELAY(200),
    STANDARD_DELAY(500);

    private final int delayMs;
  }

  public void clearHighlightedTerritory() {
    highlightedTerritory = null;
    territoryHighlighter.clear();
  }

  public void setRoute(final Route route) {
    setRoute(route, null, null, null);
  }

  /** Set the route, could be null. */
  public void setRoute(
      final @Nullable Route route,
      final @Nullable Point start,
      final @Nullable Point end,
      final @Nullable Image cursorImage) {
    if (route == null) {
      routeDescription = null;
      SwingUtilities.invokeLater(this::repaint);
      return;
    }
    final RouteDescription newRouteDescription =
        new RouteDescription(route, start, end, cursorImage);
    if (routeDescription != null && routeDescription.equals(newRouteDescription)) {
      return;
    }
    routeDescription = newRouteDescription;
    SwingUtilities.invokeLater(this::repaint);
  }

  public void addZoomMapListener(final ZoomMapListener listener) {
    zoomMapListeners.add(listener);
  }

  public void removeZoomMapListener(final ZoomMapListener listener) {
    zoomMapListeners.remove(listener);
  }

  public void addMapSelectionListener(final MapSelectionListener listener) {
    mapSelectionListeners.add(listener);
  }

  public void removeMapSelectionListener(final MapSelectionListener listener) {
    mapSelectionListeners.remove(listener);
  }

  public void addMouseOverUnitListener(final MouseOverUnitListener listener) {
    mouseOverUnitsListeners.add(listener);
  }

  public void removeMouseOverUnitListener(final MouseOverUnitListener listener) {
    mouseOverUnitsListeners.remove(listener);
  }

  private void notifyTerritorySelected(final Territory t, final MouseDetails me) {
    for (final MapSelectionListener msl : new ArrayList<>(mapSelectionListeners)) {
      msl.territorySelected(t, me);
    }
  }

  private void notifyMouseMoved(final Territory t, final MouseDetails me) {
    for (final MapSelectionListener msl : new ArrayList<>(mapSelectionListeners)) {
      msl.mouseMoved(t, me);
    }
  }

  private void notifyMouseEntered(final Territory t) {
    for (final MapSelectionListener msl : new ArrayList<>(mapSelectionListeners)) {
      msl.mouseEntered(t);
    }
  }

  public void addUnitSelectionListener(final UnitSelectionListener listener) {
    unitSelectionListeners.add(listener);
  }

  public void removeUnitSelectionListener(final UnitSelectionListener listener) {
    unitSelectionListeners.remove(listener);
  }

  private void notifyUnitSelected(
      final List<Unit> units, @Nullable final Territory territory, final MouseDetails me) {
    for (final UnitSelectionListener listener : new ArrayList<>(unitSelectionListeners)) {
      listener.unitsSelected(units, territory, me);
    }
  }

  private void notifyMouseEnterUnit(final List<Unit> units, final Territory t) {
    for (final MouseOverUnitListener listener : new ArrayList<>(mouseOverUnitsListeners)) {
      listener.mouseEnter(units, t);
    }
  }

  @Nullable
  private Territory getTerritory(final double x, final double y) {
    final String name = uiContext.getMapData().getTerritoryAt(normalizeX(x), normalizeY(y));
    if (name == null) {
      return null;
    }
    return gameData.getMap().getTerritoryOrNull(name);
  }

  private double normalizeX(final double x) {
    if (!uiContext.getMapData().scrollWrapX()) {
      return x;
    }
    final int imageWidth = (int) getImageDimensions().getWidth();
    if (x < 0) {
      return x + imageWidth;
    } else if (x > imageWidth) {
      return x - imageWidth;
    }
    return x;
  }

  private double normalizeY(final double y) {
    if (!uiContext.getMapData().scrollWrapY()) {
      return y;
    }
    final int imageHeight = (int) getImageDimensions().getHeight();
    if (y < 0) {
      return y + imageHeight;
    } else if (y > imageHeight) {
      return y - imageHeight;
    }
    return y;
  }

  public void resetMap() {
    tileManager.resetTiles(gameData, uiContext.getMapData());
    SwingUtilities.invokeLater(this::repaint);
    initSmallMap();
  }

  private MouseDetails convert(final MouseEvent me) {
    final double scaledMouseX = me.getX() / scale;
    final double scaledMouseY = me.getY() / scale;
    final double x = normalizeX(scaledMouseX + getXOffset());
    final double y = normalizeY(scaledMouseY + getYOffset());
    return new MouseDetails(me, x, y);
  }

  private boolean unitsChanged(final @Nullable Tuple<Territory, List<Unit>> newUnits) {
    return !ObjectUtils.referenceEquals(newUnits, currentUnits)
        && (newUnits == null
            || currentUnits == null
            || !newUnits.getFirst().equals(currentUnits.getFirst())
            || !CollectionUtils.haveEqualSizeAndEquivalentElements(
                newUnits.getSecond(), currentUnits.getSecond()));
  }

  public void updateCountries(Collection<Territory> countries) {
    // When there are multiple updateCountries() notifications in a row, for example from going far
    // back in history, no need to do this repeatedly. Instead, a single update is possible if the
    // async code runs after all the notifications have been received.
    final boolean scheduleUpdate;
    synchronized (countriesToUpdateLock) {
      scheduleUpdate = countriesToUpdate.isEmpty();
      countriesToUpdate.addAll(countries);
    }
    if (!scheduleUpdate) {
      return; // An update is already scheduled.
    }
    AsyncRunner.runAsync(
            () -> {
              Collection<Territory> toUpdate;
              synchronized (countriesToUpdateLock) {
                // Note: Don't run updateTerritories() inside countriesToUpdate lock, as this causes
                // a deadlock due to locking game data inside updateTerritories().
                toUpdate = countriesToUpdate;
                countriesToUpdate = new HashSet<>();
              }
              tileManager.updateTerritories(toUpdate, gameData, uiContext.getMapData());
              smallMapImageManager.update(uiContext.getMapData());
              SwingUtilities.invokeLater(
                  () -> {
                    smallView.repaint();
                    repaint();
                  });
            })
        .exceptionally(e -> log.warn("Failed to update countries", e));
  }

  public void setGameData(final GameData data) {
    // clean up any old listeners
    if (gameData != null) {
      gameData.removeTerritoryListener(territoryListener);
      gameData.removeDataChangeListener(dataChangeListener);
    }
    gameData = data;
    gameData.addTerritoryListener(territoryListener);
    gameData.addDataChangeListener(dataChangeListener);
    if (currentTerritory != null) {
      currentTerritory = GameDataUtils.translateIntoOtherGameData(currentTerritory, data);
    }
    tileManager.setEarlierUnits(getEarlierUnits());
    tileManager.setLostUnits(getLostUnits());
    clearPendingDrawOperations();
    // Try to mitigate race condition where game data is set after shutting down the executor
    // technically there's no guarantee because the executor can be shut down after the if check
    // and before the call to execute, but it should be good enough!
    if (!executor.isTerminated()) {
      executor.execute(() -> tileManager.resetTiles(gameData, uiContext.getMapData()));
    }
  }

  @Override
  public void setTopLeft(final int x, final int y) {
    super.setTopLeft(x, y);
  }

  /**
   * Draws an image of the complete map to the specified graphics context.
   *
   * <p>This method is useful for capturing screenshots. This method can be called from a thread
   * other than the EDT.
   *
   * @param g The graphics context on which to draw the map; must not be {@code null}.
   */
  public void drawMapImage(final Graphics g) {
    final Graphics2D g2d = (Graphics2D) checkNotNull(g);
    // make sure we use the same data for the entire print
    final GameData gameData = this.gameData;
    try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
      final Rectangle2D.Double bounds =
          new Rectangle2D.Double(0, 0, getImageWidth(), getImageHeight());
      final Collection<Tile> tileList = tileManager.getTiles(bounds);
      for (final Tile tile : tileList) {
        tile.drawImage(gameData, uiContext.getMapData());
        final Image tileImage = tile.getImage();
        if (tileImage != null) {
          g2d.drawImage(tileImage, tile.getBounds().x, tile.getBounds().y, this);
        }
      }
    }
  }

  @Override
  public void paint(final Graphics g) {
    // make sure we use the same data for the entire paint
    final GameData gameData = this.gameData;
    final MapData mapData = uiContext.getMapData();

    final Graphics2D g2d = (Graphics2D) g;
    final AffineTransform screenTransform = g2d.getTransform();
    g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_SPEED);
    g2d.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    super.paint(g2d);
    g2d.scale(scale, scale);
    g2d.clip(new Rectangle2D.Double(0, 0, getImageWidth(), getImageHeight()));
    final boolean fittingWidth = mapWidthFitsOnScreen();
    final boolean fittingHeight = mapHeightFitsOnScreen();
    int x = getXOffset();
    int y = getYOffset();
    final List<Tile> images = new ArrayList<>();
    final List<Tile> undrawnTiles = new ArrayList<>();
    final boolean drawHorizontalOverlap = !fittingWidth && mapData.scrollWrapX();
    final boolean drawVerticalOverlap = !fittingHeight && mapData.scrollWrapY();
    if (drawHorizontalOverlap || drawVerticalOverlap) {
      if (drawHorizontalOverlap && x + (int) getScaledWidth() > model.getMaxWidth()) {
        x -= model.getMaxWidth();
      }
      if (drawVerticalOverlap && y + (int) getScaledHeight() > model.getMaxHeight()) {
        y -= model.getMaxHeight();
      }
      // handle wrapping off the screen
      if (drawHorizontalOverlap && x < 0) {
        if (drawVerticalOverlap && y < 0) {
          final Rectangle2D.Double leftUpperBounds =
              new Rectangle2D.Double(
                  model.getMaxWidth() + (double) x, model.getMaxHeight() + (double) y, -x, -y);
          drawTiles(g2d, images, leftUpperBounds, undrawnTiles);
        }
        final Rectangle2D.Double leftBounds =
            new Rectangle2D.Double(model.getMaxWidth() + (double) x, y, -x, getScaledHeight());
        drawTiles(g2d, images, leftBounds, undrawnTiles);
      }
      if (drawVerticalOverlap && y < 0) {
        final Rectangle2D.Double upperBounds =
            new Rectangle2D.Double(x, model.getMaxHeight() + (double) y, getScaledWidth(), -y);
        drawTiles(g2d, images, upperBounds, undrawnTiles);
      }
    }
    // handle non overlap
    final Rectangle2D.Double mainBounds =
        new Rectangle2D.Double(x, y, getScaledWidth(), getScaledHeight());
    drawTiles(g2d, images, mainBounds, undrawnTiles);
    if (routeDescription != null) {
      if (mouseShadowImage != null && routeDescription.getEnd() != null) {
        final AffineTransform t = new AffineTransform();
        t.translate(
            normalizeX(routeDescription.getEnd().getX() - getXOffset()),
            normalizeY(routeDescription.getEnd().getY() - getYOffset()));
        t.translate(mouseShadowImage.getWidth() / -2.0, mouseShadowImage.getHeight() / -2.0);
        g2d.drawImage(mouseShadowImage, t, this);
      }
      routeDrawer.drawRoute(
          g2d,
          routeDescription,
          movementLeftForCurrentUnits,
          movementFuelCost,
          uiContext.getResourceImageFactory());
    }
    final var unitImageFactory = uiContext.getUnitImageFactory();
    for (final Collection<Unit> value : highlightedUnits) {
      List<UnitCategory> unitCategories =
          UnitSeparator.getSortedUnitCategories(value, gameData, mapData);
      for (final UnitCategory category : unitCategories) {
        final @Nullable Rectangle r = tileManager.getUnitRect(category.getUnits(), gameData);
        if (r == null) {
          continue;
        }

        final Image image =
            unitImageFactory.getHighlightImage(UnitImageFactory.ImageKey.of(category));
        final AffineTransform transform =
            AffineTransform.getTranslateInstance(
                normalizeX(r.getX() - getXOffset()), normalizeY(r.getY() - getYOffset()));
        g2d.drawImage(image, transform, this);
      }
    }
    // draw the tiles nearest us first
    // then draw farther away
    updateUndrawnTiles(undrawnTiles, 30);
    updateUndrawnTiles(undrawnTiles, 257);
    updateUndrawnTiles(undrawnTiles, 513);
    updateUndrawnTiles(undrawnTiles, 767);
    drawBattleOddsCards(g2d, screenTransform, mapData);
    drawWaitingBattles(g2d, screenTransform, mapData);
    drawBattleCards(g2d, screenTransform, mapData);
    clearPendingDrawOperations();
    for (final Tile tile : undrawnTiles) {
      executor.execute(
          () -> {
            tile.drawImage(gameData, mapData);
            SwingUtilities.invokeLater(MapPanel.this::repaint);
          });
    }
  }

  private void drawBattleOddsCards(
      final Graphics2D mapGraphics, final AffineTransform screenTransform, final MapData mapData) {
    final List<BattleOddsCard> cards = battleOddsCardsVisible ? battleOddsCards : List.of();
    if (cards.isEmpty()) {
      battleOddsCardMouse.setPlaced(List.of());
      return;
    }
    final Graphics2D g = (Graphics2D) mapGraphics.create();
    try {
      g.setTransform(screenTransform);
      battleOddsCardMouse.setPlaced(
          BattleOddsCardDrawer.draw(
              g,
              cards,
              territory -> getCenterOnScreen(territory, mapData),
              battleOddsCardMouse::offsetOf,
              battleOddsCardMouse::isExpanded,
              getMapSizeOnScreen()));
    } finally {
      g.dispose();
    }
  }

  private void drawWaitingBattles(
      final Graphics2D mapGraphics, final AffineTransform screenTransform, final MapData mapData) {
    final List<WaitingBattle> battles =
        battleOddsCardsVisible && waitingBattlesUsable ? waitingBattles.getBattles() : List.of();
    if (battles.isEmpty()) {
      waitingBattleMouse.setPlaced(List.of());
      waitingBattleHints = List.of();
      return;
    }
    final Graphics2D g = (Graphics2D) mapGraphics.create();
    try {
      g.setTransform(screenTransform);
      final WaitingBattleDrawer drawer = new WaitingBattleDrawer(g, newBattleCardDrawer(g));
      final List<WaitingBattlePlaces.Fight> fights =
          battles.stream()
              .map(battle -> getFight(battle.territory(), drawer.sizeOf(battle), mapData))
              .toList();
      final Map<Territory, Rectangle> places =
          waitingBattlePlaces.of(fights, scale, scaled(mapData.getMapDimensions()));
      final List<BattleOddsCardDrawer.PlacedCard> placed = new ArrayList<>();
      for (int i = 0; i < battles.size(); i++) {
        final WaitingBattle battle = battles.get(i);
        final Territory territory = battle.territory();
        final Point center = mapData.getCenter(territory);
        final Point2D onScreen = getCenterNearestToView(territory, mapData);
        final Point offset = waitingBattleMouse.offsetOf(territory);
        final Rectangle bounds = new Rectangle(places.get(territory));
        bounds.translate(offset.x, offset.y);
        final Point2D pointsAt =
            MapCardStyle.arrowTarget(tileManager.getUnitRects(territory), center);
        final int dx = (int) (onScreen.getX() - center.x * scale);
        final int dy = (int) (onScreen.getY() - center.y * scale);
        bounds.translate(dx, dy);
        drawer.draw(
            battle,
            waitingBattles.getLook(battle),
            bounds,
            new Point2D.Double(pointsAt.getX() * scale + dx, pointsAt.getY() * scale + dy));
        placed.add(
            new BattleOddsCardDrawer.PlacedCard(
                territory, bounds, new Point(), new Rectangle(), List.of()));
      }
      waitingBattleMouse.setPlaced(placed);
      waitingBattleHints = drawer.getHints();
      getWaitingBattleHint()
          .ifPresent(
              hint ->
                  BattleCardDrawer.drawHint(
                      g, hint, battleCardControls.getMouse(), getMapSizeOnScreen()));
    } finally {
      g.dispose();
    }
  }

  private Optional<BattleCardDrawer.Hint> getWaitingBattleHint() {
    final Point mouse = battleCardControls.getMouse();
    if (battleCardControls.isOnCard(mouse)) {
      return Optional.empty();
    }
    // last drawn is on top
    return waitingBattleHints.reversed().stream()
        .filter(hint -> hint.bounds().contains(mouse))
        .findFirst();
  }

  private Dimension scaled(final Dimension size) {
    return new Dimension((int) (size.width * scale), (int) (size.height * scale));
  }

  private WaitingBattlePlaces.Fight getFight(
      final Territory territory, final Dimension card, final MapData mapData) {
    final List<Rectangle> units = tileManager.getUnitRects(territory);
    final List<Rectangle> places =
        units.isEmpty() ? List.of(new Rectangle(mapData.getCenter(territory))) : units;
    return new WaitingBattlePlaces.Fight(
        territory,
        card,
        places.stream()
            .<Rectangle2D>map(
                unit ->
                    new Rectangle2D.Double(
                        unit.x * scale, unit.y * scale, unit.width * scale, unit.height * scale))
            .toList());
  }

  private BattleCardDrawer newBattleCardDrawer(final Graphics2D g) {
    return new BattleCardDrawer(
        g,
        BattleCardDrawer.Pictures.of(uiContext, gameData),
        gameData.getDiceSides(),
        getMapSizeOnScreen(),
        currentTimeMillis(),
        this::chooseRetreatDestination,
        this::chooseFightOptions);
  }

  private void drawBattleCards(
      final Graphics2D mapGraphics, final AffineTransform screenTransform, final MapData mapData) {
    final List<BattleCard> cards = battleCards;
    if (cards.isEmpty()) {
      setPlacedBattleCards(List.of());
      return;
    }
    final Graphics2D g = (Graphics2D) mapGraphics.create();
    try {
      g.setTransform(screenTransform);
      final Dimension viewport = getMapSizeOnScreen();
      final BattleCardDrawer drawer = newBattleCardDrawer(g);
      final List<Territory> toFight = waitingBattles.getTerritories();
      final List<BattleCard> shown =
          cards.stream()
              .filter(card -> !isFinishedForLong(card) || battleOddsCardsVisible)
              .filter(card -> !card.isBadge() || isNewestInItsTerritory(card, cards))
              .filter(card -> !card.isBadge() || !toFight.contains(card.getTerritory()))
              .toList();
      final List<BattleCard> far =
          farBattlesListed
              ? shown.stream()
                  .filter(BattleCard::isBadge)
                  .filter(
                      card ->
                          !getFightOnScreen(card, battleCardControls.spotOf(card), mapData)
                              .bounds()
                              .intersects(new Rectangle(viewport)))
                  .toList()
              : List.of();
      final List<BattleCardDrawer.PlacedCard> placed = new ArrayList<>(drawer.drawList(far));
      shown.stream()
          .filter(card -> !far.contains(card))
          .sorted(Comparator.comparing(BattleCard::isBadge).reversed())
          .map(
              card -> {
                final BattleCardSpot spot = battleCardControls.spotOf(card);
                if (card.isBadge()) {
                  return drawer.drawBadge(card, getFightOnScreen(card, spot, mapData), spot);
                }
                return drawer.draw(
                    card,
                    getFightOnScreen(card, spot, mapData),
                    spot,
                    territory -> getNearestOnScreen(territory, card.getTerritory(), mapData));
              })
          .forEach(placed::add);
      setPlacedBattleCards(placed);
      if (isFocusOwner()) {
        battleCardControls
            .getHighlighted()
            .ifPresent(button -> BattleCardDrawer.drawHighlight(g, button.bounds()));
      }
      battleCardControls
          .getHint()
          .ifPresent(
              hint -> BattleCardDrawer.drawHint(g, hint, battleCardControls.getMouse(), viewport));
    } finally {
      g.dispose();
    }
  }

  private BattleCardSpot.Fight getFightOnScreen(
      final BattleCard card, final BattleCardSpot spot, final MapData mapData) {
    final Point center = mapData.getCenter(card.getTerritory());
    final int unitWidth = uiContext.getUnitImageFactory().getUnitImageWidth();
    final int unitHeight = uiContext.getUnitImageFactory().getUnitImageHeight();
    final Rectangle fight =
        mapData.getPlacementPoints(card.getTerritory()).stream()
            .limit(card.unitPlaces())
            .map(place -> new Rectangle(place.x, place.y, unitWidth, unitHeight))
            .reduce(Rectangle::union)
            .orElseGet(() -> new Rectangle(center));
    final Point2D centerOnScreen = getCenterNearestToView(card.getTerritory(), mapData);
    final Function<Rectangle, Rectangle2D> toScreen =
        onMap ->
            new Rectangle2D.Double(
                centerOnScreen.getX() + (onMap.x - center.x) * scale,
                centerOnScreen.getY() + (onMap.y - center.y) * scale,
                onMap.width * scale,
                onMap.height * scale);
    final List<Rectangle> units = tileManager.getUnitRects(card.getTerritory());
    final Point2D arrowTarget = MapCardStyle.arrowTarget(units, center);
    return new BattleCardSpot.Fight(
        toScreen.apply(fight),
        spot.rememberUnits(units).stream().map(toScreen).toList(),
        new Point2D.Double(
            centerOnScreen.getX() + (arrowTarget.getX() - center.x) * scale,
            centerOnScreen.getY() + (arrowTarget.getY() - center.y) * scale));
  }

  private Point2D getCenterOnScreen(final Territory territory, final MapData mapData) {
    final Point center = mapData.getCenter(territory);
    return new Point2D.Double(
        normalizeX(center.x - getXOffset()) * scale, normalizeY(center.y - getYOffset()) * scale);
  }

  /** Where the territory is seen from another one, which can be across the edge of the map. */
  private Point2D getNearestOnScreen(
      final Territory territory, final Territory from, final MapData mapData) {
    final Point center = mapData.getCenter(territory);
    final Point fromCenter = mapData.getCenter(from);
    final Point2D fromOnScreen = getCenterNearestToView(from, mapData);
    final int mapWidth = mapData.getMapDimensions().width;
    final int mapHeight = mapData.getMapDimensions().height;
    int dx = center.x - fromCenter.x;
    int dy = center.y - fromCenter.y;
    if (mapData.scrollWrapX() && Math.abs(dx) > mapWidth / 2) {
      dx -= Integer.signum(dx) * mapWidth;
    }
    if (mapData.scrollWrapY() && Math.abs(dy) > mapHeight / 2) {
      dy -= Integer.signum(dy) * mapHeight;
    }
    return new Point2D.Double(fromOnScreen.getX() + dx * scale, fromOnScreen.getY() + dy * scale);
  }

  /** On a map that wraps, a territory just beyond the left edge is also far to the right. */
  private Point2D getCenterNearestToView(final Territory territory, final MapData mapData) {
    final Point2D center = getCenterOnScreen(territory, mapData);
    final Dimension view = getMapSizeOnScreen();
    final double mapWidth = mapData.getMapDimensions().width * scale;
    final double mapHeight = mapData.getMapDimensions().height * scale;
    return new Point2D.Double(
        mapData.scrollWrapX() && center.getX() > (view.width + mapWidth) / 2
            ? center.getX() - mapWidth
            : center.getX(),
        mapData.scrollWrapY() && center.getY() > (view.height + mapHeight) / 2
            ? center.getY() - mapHeight
            : center.getY());
  }

  /** A map smaller than the panel is drawn from the top left corner. */
  private Dimension getMapSizeOnScreen() {
    return new Dimension(
        (int) Math.min(getWidth(), model.getMaxWidth() * scale),
        (int) Math.min(getHeight(), model.getMaxHeight() * scale));
  }

  @Override
  public int getXOffset() {
    return mapWidthFitsOnScreen() ? 0 : model.getX();
  }

  @Override
  public int getYOffset() {
    return mapHeightFitsOnScreen() ? 0 : model.getY();
  }

  private void clearPendingDrawOperations() {
    ((ThreadPoolExecutor) executor).getQueue().clear();
  }

  private boolean mapWidthFitsOnScreen() {
    return model.getMaxWidth() < getScaledWidth();
  }

  private boolean mapHeightFitsOnScreen() {
    return model.getMaxHeight() < getScaledHeight();
  }

  /** If we have nothing left undrawn, draw the tiles within preDrawMargin of us. */
  private void updateUndrawnTiles(final List<Tile> undrawnTiles, final int preDrawMargin) {
    // draw tiles near us if we have nothing left to draw
    // that way when we scroll slowly we won't notice a glitch
    if (undrawnTiles.isEmpty()) {
      final Rectangle2D extendedBounds =
          new Rectangle2D.Double(
              Math.max(model.getX() - preDrawMargin, 0),
              Math.max(model.getY() - preDrawMargin, 0),
              getScaledWidth() + (2.0 * preDrawMargin),
              getScaledHeight() + (2.0 * preDrawMargin));
      final List<Tile> tileList = tileManager.getTiles(extendedBounds);
      for (final Tile tile : tileList) {
        if (tile.needsRedraw()) {
          undrawnTiles.add(tile);
        }
      }
    }
  }

  private void drawTiles(
      final Graphics2D g,
      final List<Tile> images,
      final Rectangle2D.Double bounds,
      final List<Tile> undrawn) {
    g.translate(-bounds.getX(), -bounds.getY());
    for (final Tile tile : tileManager.getTiles(bounds)) {
      if (tile.needsRedraw()) {
        // take what we can get to avoid screen flicker
        undrawn.add(tile);
      } else {
        images.add(tile);
      }
      final Image tileImage = tile.getImage();
      if (tileImage != null) {
        g.drawImage(tileImage, tile.getBounds().x, tile.getBounds().y, this);
      }
    }
    g.translate(bounds.getX(), bounds.getY());
  }

  public Image getTerritoryImage(final Territory territory) {
    return tileManager.newTerritoryImage(territory, gameData, uiContext.getMapData());
  }

  public Image getTerritoryImage(final Territory territory, final Territory focusOn) {
    return tileManager.newTerritoryImage(territory, focusOn, gameData, uiContext.getMapData());
  }

  public double getScale() {
    return scale;
  }

  @Override
  public void setScale(final double newScale) {
    super.setScale(newScale);
    zoomMapListeners.forEach(
        (zoomMapListener -> zoomMapListener.zoomMapChanged((int) (scale * 100))));
    // setScale will check bounds, and normalize the scale correctly
    uiContext.setScale(scale);
    repaint();
  }

  public void initSmallMap() {
    for (final Territory territory : gameData.getMap().getTerritories()) {
      smallMapImageManager.updateTerritoryOwner(territory, gameData, uiContext.getMapData());
    }
    smallMapImageManager.update(uiContext.getMapData());
  }

  public void changeSmallMapOffscreenMap() {
    smallMapImageManager.updateOffscreenImage(uiContext.getMapImage().getSmallMapImage());
  }

  public void setMouseShadowUnits(final @Nullable Collection<Unit> units) {
    if (units == null || units.isEmpty()) {
      movementLeftForCurrentUnits = "";
      mouseShadowImage = null;
      SwingUtilities.invokeLater(this::repaint);
      return;
    }

    final Range<BigDecimal> movementLeft =
        getMinAndMaxMovementLeft(
            CollectionUtils.getMatches(units, Matches.unitIsBeingTransported().negate()));
    movementLeftForCurrentUnits =
        movementLeft.getMinimum()
            + (movementLeft.getMaximum().compareTo(movementLeft.getMinimum()) > 0 ? "+" : "");
    if (routeDescription != null) {
      try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
        movementFuelCost =
            Route.getMovementFuelCostCharge(
                units,
                routeDescription.getRoute(),
                CollectionUtils.getAny(units).getOwner(),
                gameData);
      }
    }

    final List<UnitCategory> categories =
        UnitSeparator.getSortedUnitCategories(units, gameData, uiContext.getMapData());
    final int iconWidth = uiContext.getUnitImageFactory().getUnitImageWidth();
    final int iconHeight = uiContext.getUnitImageFactory().getUnitImageHeight();
    final int horizontalSpace = 5;
    final BufferedImage img =
        Util.newImage(categories.size() * (horizontalSpace + iconWidth), iconHeight, true);
    final Graphics2D g = img.createGraphics();
    g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.6f));
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    g.setRenderingHint(
        RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY);
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    final Rectangle bounds = new Rectangle(0, 0, 0, 0);
    try (GameData.Unlocker ignored = gameData.acquireReadLock()) {
      int i = 0;
      for (final UnitCategory category : categories) {
        final Point place = new Point(i * (iconWidth + horizontalSpace), 0);
        final UnitsDrawer drawer = new UnitsDrawer(category, null, place, false, uiContext);
        drawer.draw(bounds, gameData, g, uiContext.getMapData());
        i++;
      }
    }
    mouseShadowImage = img;
    SwingUtilities.invokeLater(this::repaint);
    g.dispose();
  }

  /**
   * Returns a range indicating the minimum movement and maximum movement remaining for the
   * specified collection of units.
   */
  @VisibleForTesting
  static Range<BigDecimal> getMinAndMaxMovementLeft(final Collection<Unit> units) {
    final List<BigDecimal> left = units.stream().map(Unit::getMovementLeft).sorted().toList();
    return left.isEmpty()
        ? Range.is(BigDecimal.ZERO)
        : Range.between(left.getFirst(), left.getLast());
  }

  public void setTerritoryOverlay(final Territory territory, final Color color, final int alpha) {
    tileManager.setTerritoryOverlay(territory, color, alpha, gameData, uiContext.getMapData());
  }

  public void setTerritoryOverlayForTile(
      final Territory territory, final Color color, final int alpha) {
    tileManager.setTerritoryOverlayForTile(
        territory, color, alpha, gameData, uiContext.getMapData());
  }

  void setTerritoryOverlayForBorder(final Territory territory, final Color color) {
    tileManager.setTerritoryOverlayForBorder(territory, color, gameData, uiContext.getMapData());
  }

  public void clearTerritoryOverlay(final Territory territory) {
    tileManager.clearTerritoryOverlay(territory, gameData, uiContext.getMapData());
  }

  public void hideMouseCursor() {
    if (hiddenCursor == null) {
      final var image = new BufferedImage(1, 1, BufferedImage.TYPE_4BYTE_ABGR);
      hiddenCursor = getToolkit().createCustomCursor(image, new Point(), "Hidden");
    }
    setCursor(hiddenCursor);
  }

  public void showMouseCursor() {
    setCursor(uiContext.getCursor());
  }

  public Optional<Image> getErrorImage() {
    return uiContext.getMapData().getErrorImage();
  }

  public Optional<Image> getWarningImage() {
    return uiContext.getMapData().getWarningImage();
  }

  private final class TerritoryHighlighter {
    private int frame;
    private int totalFrames;
    private @Nullable Territory territory;
    private final Timer timer = new Timer(500, e -> animateNextFrame());

    void highlight(final Territory territory, final int totalFrames, final int delay) {
      stopAnimation();
      startAnimation(territory, totalFrames, delay);
    }

    private void stopAnimation() {
      timer.stop();

      if (territory != null) {
        clearTerritoryOverlay(territory);
        paintImmediately(getBounds());
      }
      territory = null;
    }

    private void startAnimation(final Territory territory, final int totalFrames, final int delay) {
      this.territory = territory;
      this.totalFrames = totalFrames;
      frame = 0;

      timer.setDelay(delay);
      timer.start();
    }

    void clear() {
      stopAnimation();
    }

    private void animateNextFrame() {
      if ((frame % 2) == 0) {
        setTerritoryOverlayForBorder(territory, Color.WHITE);
      } else {
        clearTerritoryOverlay(territory);
      }
      paintImmediately(getBounds());

      if (++frame >= totalFrames) {
        stopAnimation();
      }
    }
  }
}
