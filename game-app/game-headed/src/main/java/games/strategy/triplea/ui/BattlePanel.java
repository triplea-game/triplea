package games.strategy.triplea.ui;

import com.google.common.annotations.VisibleForTesting;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.ServerGame;
import games.strategy.triplea.Properties;
import games.strategy.triplea.ai.AiPause;
import games.strategy.triplea.delegate.AbstractMoveDelegate;
import games.strategy.triplea.delegate.DiceRoll;
import games.strategy.triplea.delegate.Die;
import games.strategy.triplea.delegate.EditDelegate;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.TerritoryEffectHelper;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.delegate.battle.IBattle;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.data.BattleListing;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.delegate.data.CasualtyList;
import games.strategy.triplea.delegate.data.FightBattleDetails;
import games.strategy.triplea.image.UnitImageFactory;
import games.strategy.triplea.odds.calculator.PendingBattleSetup;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.settings.GameSetting;
import games.strategy.triplea.ui.panels.map.BattleCard;
import games.strategy.triplea.ui.panels.map.LossSelection;
import games.strategy.triplea.ui.panels.map.MapPanel;
import games.strategy.triplea.ui.panels.map.OpeningOdds;
import games.strategy.triplea.ui.panels.map.WaitingBattle;
import games.strategy.ui.Util;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import lombok.extern.slf4j.Slf4j;
import org.triplea.java.Interruptibles;
import org.triplea.java.collections.CollectionUtils;
import org.triplea.swing.EventThreadJOptionPane;
import org.triplea.swing.EventThreadJOptionPane.ConfirmDialogType;
import org.triplea.swing.JButtonBuilder;
import org.triplea.swing.SwingAction;
import org.triplea.swing.SwingComponents;
import org.triplea.swing.WindowAdapterFactory;
import org.triplea.swing.jpanel.JPanelBuilder;
import org.triplea.thread.EventThreadChecks;

/** UI for fighting battles. */
@Slf4j
public final class BattlePanel extends ActionPanel {
  private static final long serialVersionUID = 5304208569738042592L;

  private static final long ENSURE_BATTLE_DISPLAYED_TIMEOUT_MS = 45_000;
  static final int MINIMUM_BATTLE_WINDOW_DEFAULT_WIDTH = 800;
  static final int MINIMUM_BATTLE_WINDOW_DEFAULT_HEIGHT = 600;

  private FightBattleDetails fightBattleMessage;
  private volatile List<WaitingBattle> waitingBattles = List.of();
  private GamePlayer attacker;
  // null unless somebody else attacks in this step
  private volatile @Nullable GamePlayer attackerElsewhere;
  private volatile @Nullable GamePlayer attackerOnCard;
  private final Set<Territory> foughtElsewhere = ConcurrentHashMap.newKeySet();
  // where the player clicked on the map to fight, which must not move away from the mouse then
  private volatile @Nullable Territory centeredByPlayer;
  private volatile BattleDisplay battleDisplay;
  // Guarded by battleDisplayedLock. Set at the end of showBattle()'s EDT task, after the battle
  // window content is in place; threads in ensureBattleIsDisplayed() wait until it matches.
  private UUID currentBattleDisplayed;
  // Guarded by battleDisplayedLock. Whether the battle plays on its card instead of in the window.
  private boolean battleOnCard;
  private boolean battleListed;
  private final Object battleDisplayedLock = new Object();
  private final JDialog battleWindow;

  /** The size the last shown battle needed; null before the first one. */
  private @Nullable Dimension contentFitSize;

  private BattleListing battleListing;
  private final BattleCards battleCards;
  private final BattlePhaseWatcher battlePhases = new BattlePhaseWatcher();
  private final OpeningOddsCalculator openingOdds;
  private final boolean isHost;

  static BattleCards.Display displayOn(
      final Supplier<MapPanel> map, final Consumer<Boolean> lookingBackListener) {
    return new BattleCards.Display() {
      @Override
      public void setBattleCards(final List<BattleCard> cards) {
        map.get().setBattleCards(cards);
      }

      @Override
      public void repaintBattleCards() {
        map.get().repaintBattleCards();
      }

      @Override
      public void setLookingBack(final boolean lookingBack) {
        lookingBackListener.accept(lookingBack);
      }
    };
  }

  BattlePanel(final TripleAFrame frame) {
    super(frame);
    isHost = frame.getGame() instanceof ServerGame;
    battleCards =
        new BattleCards(
            getData(),
            displayOn(this::getMap, lookingBack -> holdAis(frame, lookingBack)),
            MapPanel::currentTimeMillis);
    openingOdds = new OpeningOddsCalculator(getData(), () -> getMap().repaintBattleCards());
    getMap().getUiContext().addShutdownHook(() -> SwingUtilities.invokeLater(battleCards::clear));
    getMap().getUiContext().addShutdownHook(openingOdds::shutDown);
    battleWindow = new JDialog(frame);
    battleWindow.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
    battleWindow.addWindowListener(
        WindowAdapterFactory.activatedAndClosed(
            () -> Optional.ofNullable(battleDisplay).ifPresent(BattleDisplay::takeFocus), null));
    battleWindow.addWindowListener(
        WindowAdapterFactory.closing(
            () -> {
              if (isBattleOnCard()) {
                ClientSetting.showBattleWindowBesideCard.setValueAndFlush(false);
                getMap().closeFightOptions();
              }
            }));
    final Consumer<GameSetting<Boolean>> windowBesideCardChanged =
        setting ->
            SwingUtilities.invokeLater(
                () -> {
                  if (battleDisplay != null && isBattleOnCard()) {
                    updateWindowBesideCard();
                  }
                });
    ClientSetting.showBattleWindowBesideCard.addListener(windowBesideCardChanged);
    getMap()
        .getUiContext()
        .addShutdownHook(
            () -> ClientSetting.showBattleWindowBesideCard.removeListener(windowBesideCardChanged));
  }

  private static void holdAis(final TripleAFrame frame, final boolean lookingBack) {
    AiPause.setLookingBack(lookingBack && frame.canPauseAi());
    frame.getBottomBar().setAiPaused(AiPause.isPaused());
  }

  /**
   * Sizes the battle window based on the map's dice sides and unit icon size, capped to fit on
   * screen.
   */
  private void resizeBattleWindowToFitContent() {
    final UnitImageFactory unitImageFactory = getMap().getUiContext().getUnitImageFactory();
    final int unitIconWidth = unitImageFactory.getUnitImageWidth();
    final int unitIconHeight = unitImageFactory.getUnitImageHeight();
    final int diceSides = getData().getDiceSides();

    // Each cell in the BattleTable shows a unit icon plus an "xN" count label.
    final int columnWidth = unitIconWidth + 35;
    // Per side: 1 unit-icon column + (diceSides + 1) dice-strength columns.
    final int tableWidth = (diceSides + 2) * columnWidth;
    // Two tables side-by-side, plus the territory image (~100px) and frame insets.
    final int desiredWidth = 2 * tableWidth + 180;

    // Height needs room for the steps panel (which grows with AA / first-strike / sneak attack
    // steps), the dice panel, the action button, and several rows of unit icons.
    final int desiredHeight = Math.max(900, 6 * (unitIconHeight + 5) + 500);

    final Dimension screenSize = Util.getScreenSize(battleWindow);
    final int targetWidth = Math.min(desiredWidth, (int) (screenSize.width * 0.95));
    final int targetHeight = Math.min(desiredHeight, (int) (screenSize.height * 0.95));

    final Dimension newContentFitSize = new Dimension(targetWidth, targetHeight);
    battleWindow.setMinimumSize(getMinimumBattleWindowSize(newContentFitSize));
    battleWindow.setSize(
        getBattleWindowSize(battleWindow.getSize(), newContentFitSize, contentFitSize));
    contentFitSize = newContentFitSize;
  }

  /**
   * Grows a window that is smaller than its content needs, but only when that need is new (first
   * battle, other icon size or screen). Otherwise the current size is the user's choice.
   */
  static Dimension getBattleWindowSize(
      final Dimension currentSize,
      final Dimension contentFitSize,
      final @Nullable Dimension previousContentFitSize) {
    return contentFitSize.equals(previousContentFitSize)
        ? currentSize
        : new Dimension(
            Math.max(currentSize.width, contentFitSize.width),
            Math.max(currentSize.height, contentFitSize.height));
  }

  static Dimension getMinimumBattleWindowSize(final Dimension contentFitSize) {
    return new Dimension(
        Math.min(MINIMUM_BATTLE_WINDOW_DEFAULT_WIDTH, contentFitSize.width),
        Math.min(MINIMUM_BATTLE_WINDOW_DEFAULT_HEIGHT, contentFitSize.height));
  }

  void setBattlesAndBombing(final GamePlayer attacker, final BattleListing battleListing) {
    this.battleListing = battleListing;
    this.attacker = attacker;
    waitingBattles = areWaitingBattlesOnMap() ? findWaitingBattles() : List.of();
  }

  /** Units can have come or gone in edit mode. */
  void updateWaitingBattles() {
    if (waitingBattles.isEmpty()) {
      return;
    }
    waitingBattles = findWaitingBattles();
    SwingUtilities.invokeLater(() -> getMap().updateWaitingBattles(waitingBattles));
  }

  private List<WaitingBattle> findWaitingBattles() {
    final BattleListing battles = battleListing;
    final Map<Territory, Collection<Unit>> bombardingUnits = new HashMap<>();
    battles.forEachBattle(
        (type, territory) -> bombardingUnits.put(territory, battles.getBombardingUnits(territory)));
    final Predicate<Unit> raids =
        Matches.unitIsOwnedBy(attacker).and(PendingBattleSetup.isRaider());
    try (GameData.Unlocker ignored = getData().acquireReadLock()) {
      final List<PendingBattleSetup> setups =
          PendingBattleSetup.findWaiting(getData(), attacker, bombardingUnits);
      return getWaitingBattles(
              battles, setups, territory -> territory.getUnitCollection().getMatches(raids))
          .stream()
          .map(battle -> withOdds(battle, setups))
          .toList();
    }
  }

  private WaitingBattle withOdds(
      final WaitingBattle battle, final Collection<PendingBattleSetup> setups) {
    return setups.stream()
        .filter(setup -> setup.territory().equals(battle.territory()))
        .filter(setup -> battle.type() == BattleType.NORMAL)
        .findFirst()
        .flatMap(openingOdds::oddsOf)
        .map(odds -> battle.withOdds(odds, Side.OFFENSE))
        .orElse(battle);
  }

  @Override
  public void display(final GamePlayer gamePlayer) {
    super.display(gamePlayer);
    SwingUtilities.invokeLater(
        () -> {
          removeAll();
          actionLabel.setText(I18n.text("actions.BattlePanel.title", gamePlayer.getName()));
          setLayout(new BorderLayout());
          final JPanel panel = new JPanelBuilder().gridLayout(0, 1).add(actionLabel).build();
          battleListing.forEachBattle(
              (battleType, territory) -> addBattleActions(panel, territory, battleType));
          if (battleListing.isEmpty()) {
            panel.add(createButtonsPanel(createDoneButtonWithoutSpace()));
            add(panel, BorderLayout.NORTH);
            refresh.run();
            getMap().waitForBattlesDone(this::performDone);
            return;
          }
          add(panel, BorderLayout.NORTH);
          refresh.run();
          getMap()
              .chooseBattle(
                  waitingBattles,
                  battle -> {
                    centeredByPlayer = battle.territory();
                    fightBattleAction(battle.territory(), battle.type());
                  });
        });
  }

  /** Space goes on with a battle, so one press too many must not end the phase. */
  private JButton createDoneButtonWithoutSpace() {
    final JButton button = createDoneButton();
    button.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "none");
    return button;
  }

  private static boolean areWaitingBattlesOnMap() {
    return ClientSetting.showBattlesOnMap.getValueOrThrow();
  }

  /** One for each territory, as an air battle there comes before the battle on the ground. */
  @VisibleForTesting
  static List<WaitingBattle> getWaitingBattles(
      final BattleListing listing,
      final Collection<PendingBattleSetup> setups,
      final Function<Territory, List<Unit>> raidersIn) {
    final Map<Territory, PendingBattleSetup> setupIn =
        setups.stream().collect(Collectors.toMap(PendingBattleSetup::territory, setup -> setup));
    final Map<Territory, WaitingBattle> waiting =
        new TreeMap<>(Comparator.comparing(Territory::getName));
    listing.forEachBattle(
        (type, territory) -> {
          final Optional<PendingBattleSetup> setup =
              Optional.ofNullable(setupIn.get(territory)).filter(any -> !type.isBombingRun());
          final Predicate<Unit> fights =
              type.isAirBattle() ? Matches.unitCanAirBattle() : unit -> true;
          waiting.merge(
              territory,
              new WaitingBattle(
                  territory,
                  type,
                  listing.getFoughtFirst(type, territory).orElse(null),
                  type.isBombingRun()
                      ? raidersIn.apply(territory)
                      : setup.stream().flatMap(BattlePanel::attackers).filter(fights).toList(),
                  setup.stream()
                      .flatMap(battle -> battle.defendingUnits().stream())
                      .filter(fights)
                      .toList()),
              (one, other) -> one.foughtFirst() == null ? one : other);
        });
    return List.copyOf(waiting.values());
  }

  private static Stream<Unit> attackers(final PendingBattleSetup battle) {
    return Stream.concat(battle.attackingUnits().stream(), battle.bombardingUnits().stream());
  }

  /**
   * Shows the battles to come when an AI or a player elsewhere attacks, as only the attacker is
   * asked which one to fight. Not for the event thread, as it waits for the game data.
   */
  void showBattlesOfOthers(final @Nullable GamePlayer player, final String stepName) {
    attackerOnCard = null;
    AiPause.setWatchedBattle(null);
    foughtElsewhere.clear();
    attackerElsewhere =
        GameStep.isBattleStepName(stepName)
                && player != null
                && !getMap().getUiContext().getLocalPlayers().playing(player)
                && areWaitingBattlesOnMap()
            ? player
            : null;
    updateBattlesOfOthers(null);
  }

  boolean isBattleOnCardOf(final GamePlayer player) {
    return player.equals(attackerOnCard);
  }

  private void updateBattlesOfOthers(final @Nullable Territory beingFought) {
    final GamePlayer attackingNow = attackerElsewhere;
    if (attackingNow == null || isEditMode()) {
      return;
    }
    final List<WaitingBattle> battles;
    try (GameData.Unlocker ignored = getData().acquireReadLock()) {
      battles =
          PendingBattleSetup.findAllForJoinedPlayer(getData(), attackingNow).stream()
              .filter(setup -> !setup.territory().equals(beingFought))
              .filter(setup -> !foughtElsewhere.contains(setup.territory()))
              .flatMap(
                  setup ->
                      battleOfOthers(
                          setup,
                          getMap().getUiContext().getLocalPlayers()::playing,
                          openingOdds::oddsOf)
                          .stream())
              .toList();
    }
    SwingUtilities.invokeLater(() -> getMap().showBattlesOfOthers(battles));
  }

  /** The odds are only for those who fight in it, as they take the game data for a moment. */
  @VisibleForTesting
  static Optional<WaitingBattle> battleOfOthers(
      final PendingBattleSetup setup,
      final Predicate<GamePlayer> playsHere,
      final Function<PendingBattleSetup, Optional<OpeningOdds>> oddsOf) {
    final WaitingBattle battle =
        WaitingBattle.startedElsewhere(
            setup.territory(), attackers(setup).toList(), setup.defendingUnits());
    if (setup.defendingUnits().stream().map(Unit::getOwner).anyMatch(playsHere)) {
      return Optional.of(
          oddsOf.apply(setup).map(odds -> battle.withOdds(odds, Side.DEFENSE)).orElse(battle));
    }
    return ClientSetting.showBattlesWhenObserving.getValueOrThrow()
        ? Optional.of(battle)
        : Optional.empty();
  }

  /** Clears the cards of the battles that were never fought, and of those that were seen. */
  void stepStarted(final @Nullable GamePlayer player, final String stepName) {
    final boolean battlePhase = GameStep.isBattleStepName(stepName);
    if (!battlePhase) {
      if (isBattleOnCard()) {
        battleWindow.setVisible(false);
      }
      getMap().clearWaitingBattles();
    }
    if (battlePhase) {
      getMap().setFarBattlesListed(true);
    } else if (getMap().getUiContext().getLocalPlayers().playing(player)) {
      getMap().setFarBattlesListed(false);
    }
    try (GameData.Unlocker ignored = getData().acquireReadLock()) {
      if (battlePhases.isAnyOver(
          getData().getSequence(), getMap().getUiContext().getLocalPlayers()::playing)) {
        battleCards.releaseFinished();
      }
    }
    battleCards.stepStarted(battlePhase ? player : null);
  }

  @Override
  public void performDone() {
    // there is no done button until all battles have been fought
    if (battleListing != null && battleListing.isEmpty()) {
      battleCards.clearFinished();
      release();
    }
  }

  private void addBattleActions(
      final JPanel panel, final Territory territory, final BattleType battleType) {

    panel.add(
        new JPanelBuilder()
            .borderLayout()
            .addCenter(
                new JButton(
                    SwingAction.of(
                        I18n.text(
                            "actions.BattlePanel.fight",
                            battleType.toDisplayText(),
                            territory.getName()),
                        () -> fightBattleAction(territory, battleType))))
            .addEast(
                new JButtonBuilder()
                    .title(I18n.text("actions.BattlePanel.center"))
                    .actionListener(
                        () ->
                            getMap()
                                .highlightTerritory(
                                    territory,
                                    MapPanel.AnimationDuration.STANDARD,
                                    MapPanel.HighlightDelay.STANDARD_DELAY))
                    .build())
            .build());
  }

  private void fightBattleAction(final Territory territory, final BattleType battleType) {
    getMap().clearHighlightedTerritory();
    fightBattleMessage =
        FightBattleDetails.builder()
            .where(territory)
            .bombingRaid(battleType.isBombingRun())
            .battleType(battleType)
            .build();
    // a click before anyone waits for it is lost, and has to leave the cards to click on again
    if (release()) {
      getMap().waitingBattleStarted(territory, battleType);
    }
  }

  /** Runs {@code update} on the EDT, unless no battle is displayed by then. */
  private void updateBattleDisplay(final Runnable update) {
    SwingUtilities.invokeLater(
        () -> {
          if (battleDisplay != null) {
            battleCards.onceFighting(update);
          }
        });
  }

  public void notifyRetreat(final String messageLong, final String step) {
    updateBattleDisplay(
        () -> {
          battleDisplay.battleInfo(messageLong, step);
          battleCards.say(messageLong);
        });
  }

  public void notifyRetreat(final Collection<Unit> retreating) {
    final Collection<Unit> retreatingCopy = List.copyOf(retreating);
    updateBattleDisplay(
        () -> {
          battleDisplay.notifyRetreat(retreatingCopy);
          battleCards.retreat(retreatingCopy);
        });
  }

  public void showDice(final DiceRoll dice, final String step) {
    updateBattleDisplay(
        () -> {
          battleDisplay.battleInfo(dice, step);
          battleCards.roll(dice, step);
        });
  }

  public void battleEndMessage(final String message) {
    updateBattleDisplay(
        () -> {
          battleDisplay.endBattle(message, battleWindow);
          battleCards.end(message);
        });
  }

  private void cleanUpBattleWindow() {
    if (battleDisplay != null) {
      synchronized (battleDisplayedLock) {
        currentBattleDisplayed = null;
      }
      battleDisplay.cleanUp();
      battleWindow.getContentPane().removeAll();
      battleDisplay = null;
    }
  }

  private boolean ensureBattleIsDisplayed(final UUID battleId) {
    EventThreadChecks.ensureNotOnEventDispatchThread();
    final long deadline = System.currentTimeMillis() + ENSURE_BATTLE_DISPLAYED_TIMEOUT_MS;
    synchronized (battleDisplayedLock) {
      while (!battleId.equals(currentBattleDisplayed)) {
        final long remaining = deadline - System.currentTimeMillis();
        if (remaining <= 0) {
          log.error(
              "battle not displayed after {}ms, looking for: {} showing: {}",
              ENSURE_BATTLE_DISPLAYED_TIMEOUT_MS,
              battleId,
              currentBattleDisplayed);
          return false;
        }
        try {
          battleDisplayedLock.wait(remaining);
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
          return false;
        }
      }
    }
    return true;
  }

  boolean isBattleShowing() {
    return battleWindow.isVisible() && !isBattleOnCard();
  }

  public void listBattle(final List<String> steps) {
    SwingAction.invokeNowOrLater(
        () -> {
          removeAll();
          if (battleDisplay != null) {
            // the card stays under the mouse in later rounds, also when the player moved the map
            final Territory location = battleDisplay.getBattleLocation();
            if (!isBattleOnCard()) {
              getMap().centerOn(location);
            } else if (!battleListed && !location.equals(centeredByPlayer)) {
              getMap().centerUnlessWellInView(location);
            }
            centeredByPlayer = null;
            battleListed = true;
            battleDisplay.listBattle(steps);
            battleCards.setSteps(steps);
          }
        });
  }

  /** Shows the Battle Window for the specified battle. */
  public void showBattle(
      final UUID battleId,
      final Territory location,
      final Collection<Unit> attackingUnits,
      final Collection<Unit> defendingUnits,
      final Collection<Unit> killedUnits,
      final Collection<Unit> attackingWaitingToDie,
      final Collection<Unit> defendingWaitingToDie,
      final GamePlayer attacker,
      final GamePlayer defender,
      final BattleType battleType) {
    // Copy all collection params so that they don't change underneath us while we execute async
    // code.
    final List<Unit> attackingUnitsCopy = List.copyOf(attackingUnits);
    final List<Unit> defendingUnitsCopy = List.copyOf(defendingUnits);
    final Collection<Unit> killedUnitsCopy = List.copyOf(killedUnits);
    final Collection<Unit> attackingWaitingToDieCopy = List.copyOf(attackingWaitingToDie);
    final Collection<Unit> defendingWaitingToDieCopy = List.copyOf(defendingWaitingToDie);
    final Map<Unit, Integer> hitsOfUnitsOnMap = getHitsOfUnits(location);
    final var localPlayers = getMap().getUiContext().getLocalPlayers();
    final Set<Side> askedSides = EnumSet.noneOf(Side.class);
    if (localPlayers.playing(attacker)) {
      askedSides.add(Side.OFFENSE);
    }
    if (localPlayers.playing(defender)) {
      askedSides.add(Side.DEFENSE);
    }
    final boolean showBattle =
        ClientSetting.showBattlesWhenObserving.getValueOrThrow() || !askedSides.isEmpty();
    final boolean onCard =
        showBattle && ClientSetting.showBattlesOnMap.getValueOrThrow() && !isEditMode();
    final Optional<OpeningOdds> odds =
        onCard && battleType == BattleType.NORMAL
            ? getOpeningOdds(
                battleId, location, attacker, defender, attackingUnitsCopy, defendingUnitsCopy)
            : Optional.empty();
    if (attacker.equals(attackerElsewhere)) {
      if (battleType == BattleType.NORMAL) {
        foughtElsewhere.add(location);
      }
      updateBattlesOfOthers(location);
    }
    // the AI can be done with its losses before the card is there
    AiPause.setBattleOfPlayer(onCard && !askedSides.isEmpty() ? battleId : null);
    attackerOnCard = onCard ? attacker : null;
    AiPause.setWatchedBattle(onCard && askedSides.isEmpty() ? battleId : null);
    SwingUtilities.invokeLater(
        () -> {
          battleCards.startFight();
          cleanUpBattleWindow();
          battleListed = false;
          battleDisplay =
              new BattleDisplay(
                  getData(),
                  location,
                  attacker,
                  defender,
                  attackingUnitsCopy,
                  defendingUnitsCopy,
                  killedUnitsCopy,
                  attackingWaitingToDieCopy,
                  defendingWaitingToDieCopy,
                  BattlePanel.this.getMap(),
                  battleType);
          battleWindow.setTitle(battleDisplay.getDescription());
          battleWindow.getContentPane().add(battleDisplay);
          resizeBattleWindowToFitContent();

          if (onCard) {
            updateWindowBesideCard();
            battleCards.start(
                location,
                attacker,
                defender,
                attackingUnitsCopy,
                defendingUnitsCopy,
                concat(
                    CollectionUtils.getMatches(killedUnitsCopy, Matches.unitIsOwnedBy(attacker)),
                    attackingWaitingToDieCopy),
                concat(
                    CollectionUtils.getMatches(killedUnitsCopy, Matches.unitIsOwnedBy(defender)),
                    defendingWaitingToDieCopy),
                hitsOfUnitsOnMap,
                battleType,
                askedSides,
                odds.orElse(null),
                () -> AiPause.skipBattle(battleId));
          } else if (showBattle) {
            showBattleWindow();
          } else {
            battleCards.leaveBattle();
            battleWindow.setVisible(false);
          }
          synchronized (battleDisplayedLock) {
            currentBattleDisplayed = battleId;
            battleOnCard = onCard;
            battleDisplayedLock.notifyAll();
          }
        });
    if (onCard && !askedSides.isEmpty() && getPendingBattle(battleId).isPresent()) {
      // the host's game waits here for the player to start the fight
      this.<Boolean>askOnCard(answer -> answer.complete(Boolean.TRUE));
    }
  }

  /**
   * Only the host's battle tracker is kept up to date. That of a joined player can still have the
   * battles of a save the game was loaded from.
   */
  private Optional<IBattle> getPendingBattle(final UUID battleId) {
    if (!isHost) {
      return Optional.empty();
    }
    return Optional.ofNullable(
        AbstractMoveDelegate.getBattleTracker(getData()).getPendingBattle(battleId));
  }

  private Optional<OpeningOdds> getOpeningOdds(
      final UUID battleId,
      final Territory location,
      final GamePlayer attacker,
      final GamePlayer defender,
      final List<Unit> attackingUnits,
      final List<Unit> defendingUnits) {
    try (GameData.Unlocker ignored = getData().acquireReadLock()) {
      final List<Unit> bombardingUnits =
          getPendingBattle(battleId)
              .map(battle -> List.copyOf(battle.getBombardingUnits()))
              .orElseGet(
                  () ->
                      PendingBattleSetup.findAllForJoinedPlayer(getData(), attacker).stream()
                          .filter(battle -> battle.territory().equals(location))
                          .flatMap(battle -> battle.bombardingUnits().stream())
                          .toList());
      return openingOdds.oddsOf(
          new PendingBattleSetup(
              location,
              attacker,
              defender,
              attackingUnits,
              defendingUnits,
              bombardingUnits,
              TerritoryEffectHelper.getEffects(location),
              !location.isWater() && attackingUnits.stream().anyMatch(Unit::getWasAmphibious)));
    }
  }

  /** The window only shows the battle there, as the card asks the questions and has the keys. */
  private void updateWindowBesideCard() {
    if (!ClientSetting.showBattleWindowBesideCard.getValueOrThrow()) {
      battleWindow.setVisible(false);
    } else if (!battleWindow.isVisible() || battleWindow.getFocusableWindowState()) {
      battleWindow.setVisible(false);
      battleWindow.setFocusableWindowState(false);
      if (battleWindow.getLocation().equals(new Point())) {
        final Rectangle frame = battleWindow.getOwner().getBounds();
        battleWindow.setLocation(frame.x + frame.width - battleWindow.getWidth(), frame.y);
      }
      battleWindow.setVisible(true);
    }
    SwingComponents.redraw(battleWindow);
  }

  private void showBattleWindow() {
    battleCards.leaveBattle();
    if (!battleWindow.getFocusableWindowState()) {
      battleWindow.setVisible(false);
      battleWindow.setFocusableWindowState(true);
    }
    battleWindow.setLocationRelativeTo(battleWindow);
    battleWindow.setVisible(true);
    SwingComponents.redraw(battleWindow);
    battleWindow.toFront();
  }

  private Map<Unit, Integer> getHitsOfUnits(final Territory territory) {
    try (GameData.Unlocker ignored = getData().acquireReadLock()) {
      return territory.getUnits().stream().collect(Collectors.toMap(unit -> unit, Unit::getHits));
    }
  }

  private boolean isEditMode() {
    return EditDelegate.getEditMode(getData().getProperties());
  }

  private static List<Unit> concat(final Collection<Unit> first, final Collection<Unit> second) {
    return Stream.concat(first.stream(), second.stream()).distinct().toList();
  }

  FightBattleDetails waitForBattleSelection() {
    fightBattleMessage = null;
    waitForRelease();
    if (fightBattleMessage != null && !fightBattleMessage.getWhere().equals(centeredByPlayer)) {
      getMap().centerOn(fightBattleMessage.getWhere());
    }
    return fightBattleMessage;
  }

  /**
   * Asks which territories the ships of a sea zone bombard.
   *
   * @param chosenTargets see {@link BombardmentPlan.Chooser}
   * @return the target of each bombarding ship; ships that do not bombard are absent
   */
  public Map<Unit, Territory> getBombardment(
      final Territory seaZone,
      final Collection<Unit> ships,
      final Collection<Territory> targets,
      final Map<Unit, Territory> chosenTargets) {
    final Map<Territory, Integer> shipLimits = getBombardmentLimits(ships, targets, chosenTargets);
    final Supplier<BombardmentComponent> action =
        () -> new BombardmentComponent(seaZone, ships, targets, shipLimits, chosenTargets, map);
    return Interruptibles.awaitResult(() -> SwingAction.invokeAndWaitResult(action))
        .result
        .filter(
            panel ->
                EventThreadJOptionPane.showOptionDialog(
                        this,
                        panel,
                        I18n.text("actions.BattlePanel.bombardTerritoryTitle"),
                        JOptionPane.OK_CANCEL_OPTION,
                        JOptionPane.PLAIN_MESSAGE,
                        null,
                        new String[] {"OK", I18n.text("actions.BattlePanel.bombardNone")},
                        null,
                        getMap().getUiContext().getCountDownLatchHandler())
                    == JOptionPane.OK_OPTION)
        .map(BombardmentComponent::getShipTargets)
        .orElse(Map.of());
  }

  private Map<Territory, Integer> getBombardmentLimits(
      final Collection<Unit> ships,
      final Collection<Territory> targets,
      final Map<Unit, Territory> chosenTargets) {
    try (GameData.Unlocker ignored = getData().acquireReadLock()) {
      if (!Properties.getShoreBombardPerGroundUnitRestricted(getData().getProperties())) {
        return Map.of();
      }
      return BombardmentAllocation.getOneShipPerLandedUnitLimits(
          CollectionUtils.getAny(ships).getOwner(), ships, targets, chosenTargets);
    }
  }

  public boolean getAttackSubs(final Territory terr) {
    getMap().centerOn(terr);
    return EventThreadJOptionPane.showConfirmDialog(
        null,
        I18n.text("actions.BattlePanel.attackSubs", terr),
        I18n.text("actions.BattlePanel.attack"),
        ConfirmDialogType.YES_NO,
        getMap().getUiContext().getCountDownLatchHandler());
  }

  public boolean getAttackTransports(final Territory terr) {
    getMap().centerOn(terr);
    return EventThreadJOptionPane.showConfirmDialog(
        null,
        I18n.text("actions.BattlePanel.attackTransports", terr),
        I18n.text("actions.BattlePanel.attack"),
        ConfirmDialogType.YES_NO,
        getMap().getUiContext().getCountDownLatchHandler());
  }

  public boolean getAttackUnits(final Territory terr) {
    getMap().centerOn(terr);
    return EventThreadJOptionPane.showConfirmDialog(
        null,
        I18n.text("actions.BattlePanel.attackUnits", terr),
        I18n.text("actions.BattlePanel.attack"),
        ConfirmDialogType.YES_NO,
        getMap().getUiContext().getCountDownLatchHandler());
  }

  public boolean getShoreBombard(final Territory terr) {
    getMap().centerOn(terr);
    return EventThreadJOptionPane.showConfirmDialog(
        null,
        I18n.text("actions.BattlePanel.bombardQuestion", terr),
        I18n.text("actions.BattlePanel.bombard"),
        ConfirmDialogType.YES_NO,
        getMap().getUiContext().getCountDownLatchHandler());
  }

  public void casualtyNotification(
      final String step,
      final DiceRoll dice,
      final GamePlayer player,
      final Collection<Unit> killed,
      final Collection<Unit> damaged,
      final Map<Unit, Collection<Unit>> dependents) {
    updateBattleDisplay(
        () -> {
          // adds what the killed units carried to them
          battleDisplay.casualtyNotification(step, dice, player, killed, damaged, dependents);
          battleCards.hit(player, dice, step, killed, damaged);
        });
  }

  public void deadUnitNotification(
      final GamePlayer player,
      final Collection<Unit> killed,
      final Map<Unit, Collection<Unit>> dependents) {
    updateBattleDisplay(
        () -> {
          battleDisplay.deadUnitNotification(player, killed, dependents);
          battleCards.lose(player, killed);
        });
  }

  public void changedUnitsNotification(
      final GamePlayer player,
      final Collection<Unit> removedUnits,
      final Collection<Unit> addedUnits) {
    updateBattleDisplay(
        () -> {
          battleDisplay.changedUnitsNotification(player, removedUnits, addedUnits);
          battleCards.change(player, removedUnits, addedUnits);
        });
  }

  public void confirmCasualties(final UUID battleId, final String message) {
    // something is wrong
    if (!ensureBattleIsDisplayed(battleId)) {
      return;
    }
    if (!isBattleOnCard()) {
      battleDisplay.waitForConfirmation(message);
    } else if (ClientSetting.confirmDefensiveRolls.getValueOrThrow()) {
      this.<Boolean>askOnCard(
          answer -> battleCards.askToContinue(() -> answer.complete(Boolean.TRUE)));
    } else {
      waitUntilSeenOnCard();
    }
  }

  /** So that the losses are not replaced by the next roll before the player saw them. */
  public void showEnemyCasualties(final UUID battleId) {
    if (ensureBattleIsDisplayed(battleId) && isBattleOnCard()) {
      waitUntilSeenOnCard();
    }
  }

  private void waitUntilSeenOnCard() {
    this.<Boolean>askOnCard(
        answer -> battleCards.continueWhenSeen(() -> answer.complete(Boolean.TRUE)));
  }

  /**
   * Prompts the user to select casualties from the specified collection of units.
   *
   * @return The selected casualties.
   */
  public CasualtyDetails getCasualties(
      final Collection<Unit> selectFrom,
      final Map<Unit, Collection<Unit>> dependents,
      final int count,
      final String message,
      final DiceRoll dice,
      final GamePlayer hit,
      final CasualtyList defaultCasualties,
      final UUID battleId,
      final boolean allowMultipleHitsPerUnit) {
    // if the battle display is null, then this is an aa fire during move
    if (battleId == null) {
      return getCasualtiesAa(
          selectFrom,
          dependents,
          count,
          message,
          dice,
          hit,
          defaultCasualties,
          allowMultipleHitsPerUnit);
    }

    // something is wong
    if (!ensureBattleIsDisplayed(battleId)) {
      return new CasualtyDetails(
          defaultCasualties.getKilled(), defaultCasualties.getDamaged(), true);
    }
    if (isBattleOnCard()) {
      // only the window lets a player pick any number of losses
      if (isEditMode()) {
        SwingUtilities.invokeLater(this::moveBattleToWindow);
      } else {
        return this.<CasualtyDetails>askOnCard(
                answer ->
                    battleCards.askForLosses(
                        hit,
                        dice,
                        message,
                        new LossSelection(
                            selectFrom,
                            dependents,
                            count,
                            hit,
                            defaultCasualties,
                            allowMultipleHitsPerUnit),
                        answer::complete))
            .orElseGet(CasualtyDetails::new);
      }
    }
    return battleDisplay.getCasualties(
        selectFrom,
        dependents,
        count,
        message,
        dice,
        hit,
        defaultCasualties,
        allowMultipleHitsPerUnit);
  }

  private boolean isBattleOnCard() {
    synchronized (battleDisplayedLock) {
      return battleOnCard;
    }
  }

  private void moveBattleToWindow() {
    synchronized (battleDisplayedLock) {
      battleOnCard = false;
    }
    AiPause.setBattleOfPlayer(null);
    showBattleWindow();
  }

  /** Waits for the answer to a question on the battle card; empty if the game shuts down first. */
  private <T> Optional<T> askOnCard(final Consumer<CompletableFuture<T>> question) {
    EventThreadChecks.ensureNotOnEventDispatchThread();
    final CompletableFuture<T> answer = new CompletableFuture<>();
    SwingUtilities.invokeLater(() -> battleCards.onceFighting(() -> question.accept(answer)));
    return getMap().getUiContext().awaitUserInput(answer);
  }

  private @Nullable CasualtyDetails getCasualtiesAa(
      final Collection<Unit> selectFrom,
      final Map<Unit, Collection<Unit>> dependents,
      final int count,
      final String message,
      final DiceRoll dice,
      final GamePlayer hit,
      final CasualtyList defaultCasualties,
      final boolean allowMultipleHitsPerUnit) {
    final Supplier<CasualtyDetails> action =
        () -> {
          final boolean isEditMode = (dice == null);
          final UnitChooser chooser =
              new UnitChooser(
                  selectFrom,
                  defaultCasualties,
                  dependents,
                  Properties.getPartialAmphibiousRetreat(hit.getData().getProperties()),
                  false,
                  allowMultipleHitsPerUnit,
                  getMap().getUiContext());
          chooser.setTitle(message);
          if (isEditMode) {
            chooser.setMax(selectFrom.size());
          } else {
            chooser.setMax(count);
          }
          final DicePanel dicePanel = new DicePanel(getMap().getUiContext(), getData());
          if (!isEditMode) {
            dicePanel.setDiceRoll(dice);
          }
          final JPanel panel = new JPanel();
          panel.setLayout(new BorderLayout());
          panel.add(chooser, BorderLayout.CENTER);
          dicePanel.setMaximumSize(new Dimension(450, 600));
          dicePanel.setPreferredSize(
              new Dimension(300, (int) dicePanel.getPreferredSize().getHeight()));
          panel.add(dicePanel, BorderLayout.SOUTH);
          final String[] options = {"OK"};
          EventThreadJOptionPane.showOptionDialog(
              getRootPane(),
              panel,
              I18n.text("actions.CasualtySelection.title", hit.getName()),
              JOptionPane.OK_OPTION,
              JOptionPane.PLAIN_MESSAGE,
              null,
              options,
              null,
              getMap().getUiContext().getCountDownLatchHandler());
          final List<Unit> killed = chooser.getSelected(false);
          return new CasualtyDetails(
              killed, chooser.getSelectedDamagedMultipleHitPointUnits(), false);
        };
    return Interruptibles.awaitResult(() -> SwingAction.invokeAndWaitResult(action))
        .result
        .orElse(null);
  }

  public Optional<Territory> getRetreat(
      final UUID battleId,
      final String message,
      final Collection<Territory> possible,
      final boolean submerge) {
    // something is really wrong
    if (!ensureBattleIsDisplayed(battleId)) {
      return Optional.empty();
    }
    if (isBattleOnCard()) {
      return askOnCard(
          answer -> {
            if (submerge && possible.size() == 1) {
              battleCards.askToSubmerge(message, answer::complete);
            } else {
              battleCards.askToRetreat(message, possible, answer::complete);
            }
          });
    }
    return battleDisplay.getRetreat(message, possible, submerge);
  }

  public void gotoStep(final String step) {
    updateBattleDisplay(() -> battleDisplay.setStep(step));
  }

  public void bombingResults(final List<Die> dice, final int cost) {
    updateBattleDisplay(
        () -> {
          battleDisplay.bombingResults(dice, cost);
          battleCards.bomb(dice, cost);
        });
  }

  @Override
  public String toString() {
    return "BattlePanel";
  }
}
