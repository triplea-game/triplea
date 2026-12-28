package games.strategy.triplea.delegate;

import static games.strategy.triplea.delegate.MockDelegateBridge.advanceToStep;
import static games.strategy.triplea.delegate.MockDelegateBridge.newDelegateBridge;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameStep;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.export.GameDataExporter;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.engine.data.properties.IEditableProperty;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.message.PlayerListing;
import games.strategy.triplea.Constants;
import games.strategy.triplea.Properties;
import games.strategy.triplea.xml.TestMapGameData;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.io.IoUtils;
import org.triplea.java.collections.IntegerMap;
import org.triplea.map.data.elements.GamePlay;

final class CombatMovePurchaseTest {
  private final GameData data = TestMapGameData.WW2V3_1941.getGameData();
  private final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");

  private List<String> stepNames() {
    return data.getSequence().getSteps().stream().map(GameStep::getName).toList();
  }

  @Test
  void purchaseStepIsAddedRightAfterCombatMoveForEveryPlayer() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    final List<String> names = stepNames();
    assertThat(names)
        .containsSubsequence(
            "germanTechActivation",
            "germanPurchase",
            "germanCombatMove",
            "germanCombatPurchase",
            "germanBattle",
            "germanNonCombatMove",
            "germanPlace");
    for (final String player : List.of("russian", "german", "british", "japanese", "american")) {
      assertThat(names.indexOf(player + "CombatPurchase"))
          .as(player)
          .isEqualTo(names.indexOf(player + "CombatMove") + 1);
      assertThat(names.indexOf(player + "Purchase"))
          .as(player)
          .isLessThan(names.indexOf(player + "CombatMove"));
    }
  }

  @Test
  void addedStepBuysWithThePurchaseDelegate() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    final GameStep step =
        data.getSequence().getSteps().stream()
            .filter(s -> s.getName().equals("germanCombatPurchase"))
            .findFirst()
            .orElseThrow();
    assertThat(step.getPlayerId()).isEqualTo(germans);
    assertThat(step.getDelegate()).isSameAs(data.getDelegate("purchase"));
    assertThat(CombatMovePurchase.isCombatMovePurchaseStep(step)).isTrue();
  }

  @Test
  void bidStepsAreLeftAlone() {
    final List<String> before = stepNames();

    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    assertThat(stepNames().subList(0, 12)).isEqualTo(before.subList(0, 12));
  }

  @Test
  void noPuPurchaseIsLeftAloneSoItsUnitsAreNotHandedOutTwice() {
    final GameData pacific = TestMapGameData.PACIFIC_INCOMPLETE.getGameData();

    CombatMovePurchase.addCombatMovePurchaseSteps(pacific);

    final List<String> names =
        pacific.getSequence().getSteps().stream().map(GameStep::getName).toList();
    assertThat(names).doesNotContain("chineseCombatPurchase");
    assertThat(names).containsSubsequence("britishCombatMove", "britishCombatPurchase");
  }

  @Test
  void stepsAreAddedOnlyWhenTheHostTurnsTheGameOptionOn() {
    final List<String> before = stepNames();
    final PlayerListing listing =
        new PlayerListing(
            data.getPlayerList().getPlayers().stream()
                .collect(Collectors.toMap(GamePlayer::getName, p -> true)),
            Map.of(),
            "game",
            "1");

    listing.doPreGameStartDataModifications(data);
    assertThat(stepNames()).isEqualTo(before);

    setGameOption(true);
    listing.doPreGameStartDataModifications(data);
    assertThat(stepNames()).contains("germanCombatPurchase");

    setGameOption(false);
    listing.doPreGameStartDataModifications(data);
    assertThat(stepNames()).isEqualTo(before);
  }

  /** As a player in a game hosted by a bot changes the game options before it starts. */
  @Test
  @SuppressWarnings("unchecked")
  void optionTurnedOnThroughABotReachesEveryPlayer() throws IOException {
    final byte[] fromBot =
        GameProperties.writeEditableProperties(data.getProperties().getEditableProperties());
    final List<IEditableProperty<?>> edited = GameProperties.readEditableProperties(fromBot);
    edited.stream()
        .filter(p -> p.getName().equals(Constants.ALLOW_MERGED_PURCHASE_AND_COMBAT_MOVE))
        .map(p -> (IEditableProperty<Object>) p)
        .findFirst()
        .orElseThrow()
        .setValue(true);

    GameProperties.applyByteMapToChangeProperties(
        GameProperties.writeEditableProperties(edited), data.getProperties());
    new PlayerListing(
            data.getPlayerList().getPlayers().stream()
                .collect(Collectors.toMap(GamePlayer::getName, p -> true)),
            Map.of(),
            "game",
            "1")
        .doPreGameStartDataModifications(data);
    final GameData sentToPlayers =
        GameDataManager.loadGame(new ByteArrayInputStream(data.toBytes())).orElseThrow();

    assertThat(sentToPlayers.getSequence().getSteps().stream().map(GameStep::getName))
        .containsSubsequence("germanCombatMove", "germanCombatPurchase");
  }

  @Test
  void addedStepsAreLeftOutOfAnExportedMap(@TempDir final Path folder) throws IOException {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    final Path map = folder.resolve("ww2v3_1941_test.xml");
    try (InputStream xml = getClass().getClassLoader().getResourceAsStream("ww2v3_1941_test.xml")) {
      Files.copy(xml, map);
    }

    assertThat(GameDataExporter.convertToXmlModel(data, map).getGamePlay().getSequence().getSteps())
        .extracting(GamePlay.Sequence.Step::getName)
        .contains("germanPurchase")
        .doesNotContain("germanCombatPurchase");
  }

  private void setGameOption(final boolean on) {
    @SuppressWarnings("unchecked")
    final var option =
        (IEditableProperty<Boolean>)
            data.getProperties()
                .getEditablePropertiesByName()
                .get(Constants.ALLOW_MERGED_PURCHASE_AND_COMBAT_MOVE);
    option.setValue(on);
  }

  @Test
  void gameOptionIsOfferedOffOnAGameThatBuysBeforeCombatMove() {
    assertThat(
            data.getProperties()
                .getEditablePropertiesByName()
                .get(Constants.ALLOW_MERGED_PURCHASE_AND_COMBAT_MOVE)
                .getValue())
        .isEqualTo(false);
    assertThat(Properties.getAllowMergedPurchaseAndCombatMove(data.getProperties())).isFalse();
  }

  @Test
  void gameOptionIsNotOfferedWithoutAPurchaseRightBeforeCombatMove() {
    final GameData game = new GameData();

    CombatMovePurchase.addGameOption(game);

    assertThat(game.getProperties().getEditableProperties()).isEmpty();
  }

  @Test
  void gameOptionIsKeptInTextSaves() throws Exception {
    setGameOption(true);

    final byte[] bytes = IoUtils.writeToMemory(os -> GameDataManager.saveGameText(os, data));
    final GameData loaded = GameDataManager.loadGame(new ByteArrayInputStream(bytes)).orElseThrow();

    assertThat(Properties.getAllowMergedPurchaseAndCombatMove(loaded.getProperties())).isTrue();
  }

  @Test
  void gameOptionIsKeptInSaves() throws Exception {
    setGameOption(true);

    final byte[] bytes = IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, data));
    final GameData loaded = GameDataManager.loadGame(new ByteArrayInputStream(bytes)).orElseThrow();

    assertThat(Properties.getAllowMergedPurchaseAndCombatMove(loaded.getProperties())).isTrue();
    assertThat(loaded.getProperties().getEditableProperties())
        .filteredOn(p -> p.getName().equals(Constants.ALLOW_MERGED_PURCHASE_AND_COMBAT_MOVE))
        .hasSize(1);
  }

  @Test
  void stepOfATurnThatSkippedThePurchaseIsKeptWhenTheSettingIsOff() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    advanceToStep(newDelegateBridge(germans), "germanCombatMove");
    ((PurchaseDelegate) data.getDelegate("purchase")).leavePurchaseForCombatMove(germans);

    CombatMovePurchase.removeUnusedCombatMovePurchaseSteps(data);

    assertThat(stepNames()).containsSubsequence("germanCombatMove", "germanCombatPurchase");
    assertThat(stepNames()).doesNotContain("russianCombatPurchase", "britishCombatPurchase");
    assertThat(data.getSequence().getStep().getName()).isEqualTo("germanCombatMove");
  }

  @Test
  void currentAddedStepIsKeptWhenTheSettingIsOff() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    advanceToStep(newDelegateBridge(germans), "germanCombatPurchase");

    CombatMovePurchase.removeUnusedCombatMovePurchaseSteps(data);

    assertThat(data.getSequence().getStep().getName()).isEqualTo("germanCombatPurchase");
    assertThat(stepNames()).doesNotContain("japaneseCombatPurchase");
  }

  @Test
  void applyingTwiceChangesNothing() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    final List<String> once = stepNames();

    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    assertThat(stepNames()).isEqualTo(once);
  }

  @Test
  void turnInProgressKeepsItsCurrentStepWhenLoaded() {
    advanceToStep(newDelegateBridge(germans), "germanCombatMove");

    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    assertThat(data.getSequence().getStep().getName()).isEqualTo("germanCombatMove");
    data.getSequence().next();
    assertThat(data.getSequence().getStep().getName()).isEqualTo("germanCombatPurchase");
  }

  @Test
  void playerMayDeferTheNormalPurchase() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    advanceToStep(newDelegateBridge(germans), "germanPurchase");

    assertThat(CombatMovePurchase.canDeferCurrentPurchase(data, germans)).isTrue();
    assertThat(CombatMovePurchase.isInCombatMovePurchaseStep(data)).isFalse();
  }

  @Test
  void playerMayNotDeferWithoutTheAddedSteps() {
    advanceToStep(newDelegateBridge(germans), "germanPurchase");

    assertThat(CombatMovePurchase.canDeferCurrentPurchase(data, germans)).isFalse();
  }

  @Test
  void knowsWhenTheGameIsInTheAddedStep() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    advanceToStep(newDelegateBridge(germans), "germanCombatPurchase");

    assertThat(CombatMovePurchase.isInCombatMovePurchaseStep(data)).isTrue();
    assertThat(CombatMovePurchase.canDeferCurrentPurchase(data, germans)).isFalse();
  }

  @Test
  void findsTheFollowingPurchaseDelegateDuringCombatMove() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    advanceToStep(newDelegateBridge(germans), "germanCombatMove");

    assertThat(CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(data, germans))
        .containsSame((PurchaseDelegate) data.getDelegate("purchase"));
  }

  @Test
  void findsNoPurchaseDelegateOutsideCombatMove() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    advanceToStep(newDelegateBridge(germans), "germanNonCombatMove");

    assertThat(CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(data, germans))
        .isEmpty();
  }

  @Test
  void playerWithoutDamagedUnitsHasNothingToRepair() {
    assertThat(CombatMovePurchase.hasUnitsToRepair(data, germans)).isFalse();
  }

  @Test
  void playerWithADamagedFactoryHasSomethingToRepair() {
    final Unit factory =
        data.getMap().getTerritoryOrThrow("Germany").getUnitCollection().stream()
            .filter(Matches.unitCanProduceUnits())
            .findFirst()
            .orElseThrow();
    factory.setUnitDamage(2);

    assertThat(CombatMovePurchase.hasUnitsToRepair(data, germans)).isTrue();
  }

  @Test
  void playerRepairsItsOwnUnitsDuringCombatMove() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    advanceToStep(newDelegateBridge(germans), "germanCombatMove");

    assertThat(CombatMovePurchase.getRepairPlayersForCurrentCombatMove(data, germans))
        .containsExactly(germans);
  }

  @Test
  void planThatFitsIsLeftAlone() {
    final IntegerMap<ProductionRule> plan = purchaseOf("buyInfantry", 2, "buyArmour", 1);

    assertThat(CombatMovePurchase.fitToResources(plan, pus(20))).isEqualTo(plan);
  }

  @Test
  void planThatCostsTooMuchLosesTheMostExpensiveUnitsFirst() {
    final IntegerMap<ProductionRule> plan = purchaseOf("buyInfantry", 2, "buyArmour", 2);

    final IntegerMap<ProductionRule> fitted = CombatMovePurchase.fitToResources(plan, pus(13));

    assertThat(fitted).isEqualTo(purchaseOf("buyInfantry", 2, "buyArmour", 1));
    assertThat(pus(13).greaterThanOrEqualTo(CombatMovePurchase.costOf(fitted))).isTrue();
  }

  @Test
  void nothingIsLeftOfAPlanWhenNothingIsAffordable() {
    final IntegerMap<ProductionRule> plan = purchaseOf("buyInfantry", 3, "buyArmour", 1);

    assertThat(CombatMovePurchase.fitToResources(plan, pus(0)).totalValues()).isZero();
  }

  @Test
  void repairAndPurchaseTogetherCanNotCostMoreThanThePlayerHas() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    final IDelegateBridge bridge = newDelegateBridge(germans);
    advanceToStep(bridge, "germanCombatPurchase");
    final PurchaseDelegate delegate = (PurchaseDelegate) data.getDelegate("purchase");
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.start();
    delegate.leavePurchaseForCombatMove(germans);
    final Unit factory = germanFactory();
    factory.setUnitDamage(6);
    final IntegerMap<RepairRule> repair = new IntegerMap<>();
    repair.put(germans.getRepairFrontier().getRules().get(0), 6);
    final int startingPus = germans.getResources().getQuantity(Constants.PUS);

    assertThat(delegate.purchaseRepair(Map.of(factory, repair))).isNull();
    final int pusAfterRepair = germans.getResources().getQuantity(Constants.PUS);
    assertThat(pusAfterRepair).isEqualTo(startingPus - 6);

    final int affordableInfantry = pusAfterRepair / 3;
    assertThat(delegate.purchase(purchaseOf("buyInfantry", affordableInfantry + 1, "buyArmour", 0)))
        .isNotNull();
    assertThat(germans.getResources().getQuantity(Constants.PUS)).isEqualTo(pusAfterRepair);

    assertThat(delegate.purchase(purchaseOf("buyInfantry", affordableInfantry, "buyArmour", 0)))
        .isNull();
    assertThat(germans.getResources().getQuantity(Constants.PUS))
        .isEqualTo(pusAfterRepair - affordableInfantry * 3)
        .isNotNegative();
  }

  @Test
  void unitsBoughtFirstAreNotAvailableForRepairs() {
    final IntegerMap<ProductionRule> units = purchaseOf("buyInfantry", 2, "buyArmour", 1);

    assertThat(CombatMovePurchase.leftAfter(pus(20), CombatMovePurchase.costOf(units)))
        .isEqualTo(pus(20 - 6 - 5));
  }

  @Test
  void everythingIsAvailableForRepairsWhenNoUnitsAreBought() {
    assertThat(CombatMovePurchase.leftAfter(pus(20), CombatMovePurchase.costOf(new IntegerMap<>())))
        .isEqualTo(pus(20));
  }

  @Test
  void nothingIsAvailableForRepairsWhenUnitsCostEverything() {
    final IntegerMap<ProductionRule> units = purchaseOf("buyInfantry", 3, "buyArmour", 2);

    assertThat(CombatMovePurchase.leftAfter(pus(15), CombatMovePurchase.costOf(units)))
        .isEqualTo(pus(0));
  }

  @Test
  void repairAfterBuyingUnitsCanOnlyUseWhatIsLeft() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    final IDelegateBridge bridge = newDelegateBridge(germans);
    advanceToStep(bridge, "germanCombatPurchase");
    final PurchaseDelegate delegate = (PurchaseDelegate) data.getDelegate("purchase");
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.start();
    delegate.leavePurchaseForCombatMove(germans);
    final Unit factory = germanFactory();
    factory.setUnitDamage(6);
    final Resource pus = data.getResourceList().getResourceOrThrow(Constants.PUS);
    germans.getResources().removeResourceUpTo(pus, germans.getResources().getQuantity(pus) - 10);

    // units first: 2 infantry leave 4 PUs, not enough for the 6 PU repair
    final IntegerMap<ProductionRule> units = purchaseOf("buyInfantry", 2, "buyArmour", 0);
    assertThat(CombatMovePurchase.leftAfter(pus(10), CombatMovePurchase.costOf(units)))
        .isEqualTo(pus(4));
    assertThat(delegate.purchase(units)).isNull();
    final IntegerMap<RepairRule> fullRepair = new IntegerMap<>();
    fullRepair.put(germans.getRepairFrontier().getRules().get(0), 6);
    assertThat(delegate.purchaseRepair(Map.of(factory, fullRepair))).isNotNull();
    assertThat(germans.getResources().getQuantity(pus)).isEqualTo(4);

    final IntegerMap<RepairRule> partRepair = new IntegerMap<>();
    partRepair.put(germans.getRepairFrontier().getRules().get(0), 4);
    assertThat(delegate.purchaseRepair(Map.of(factory, partRepair))).isNull();
    assertThat(germans.getResources().getQuantity(pus)).isZero();
  }

  @Test
  void repairThatCostsMoreThanThePlayerHasIsRefused() {
    final IDelegateBridge bridge = newDelegateBridge(germans);
    advanceToStep(bridge, "germanPurchase");
    final PurchaseDelegate delegate = (PurchaseDelegate) data.getDelegate("purchase");
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.start();
    final Unit factory = germanFactory();
    factory.setUnitDamage(6);
    final Resource pus = data.getResourceList().getResourceOrThrow(Constants.PUS);
    germans.getResources().removeResourceUpTo(pus, germans.getResources().getQuantity(pus) - 5);
    final IntegerMap<RepairRule> repair = new IntegerMap<>();
    repair.put(germans.getRepairFrontier().getRules().get(0), 6);

    assertThat(delegate.purchaseRepair(Map.of(factory, repair))).isNotNull();
    assertThat(germans.getResources().getQuantity(pus)).isEqualTo(5);
    assertThat(factory.getUnitDamage()).isEqualTo(6);
  }

  @Test
  void gameSavedInTheNormalPurchaseStepCanSkipToTheMergedPhaseWhenLoaded() {
    // a save made before the purchase steps after combat move were added
    advanceToStep(newDelegateBridge(germans), "germanPurchase");

    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    assertThat(data.getSequence().getStep().getName()).isEqualTo("germanPurchase");
    assertThat(CombatMovePurchase.canDeferCurrentPurchase(data, germans)).isTrue();
  }

  @Test
  void aPlayerWhoSkippedTheNormalPurchaseIsAskedAfterCombatMove() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    final PurchaseDelegate normal = startPurchaseDelegate("germanPurchase");
    assertThat(normal.leavePurchaseForCombatMove()).isNull();
    normal.end();

    final PurchaseDelegate afterCombatMove = startPurchaseDelegate("germanCombatPurchase");

    assertThat(afterCombatMove.delegateCurrentlyRequiresUserInput()).isTrue();
    assertThat(afterCombatMove.purchase(purchaseOf("buyInfantry", 1, "buyArmour", 0))).isNull();
  }

  @Test
  void aPlayerWhoBoughtBeforeCombatMoveCanNotBuyOrRepairAgainAfterIt() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    final IDelegateBridge bridge = newDelegateBridge(germans);
    final PurchaseDelegate delegate = (PurchaseDelegate) data.getDelegate("purchase");
    final Unit factory = germanFactory();
    factory.setUnitDamage(6);
    final IntegerMap<RepairRule> repair = new IntegerMap<>();
    repair.put(germans.getRepairFrontier().getRules().get(0), 6);
    final int startingPus = germans.getResources().getQuantity(Constants.PUS);

    // normal purchase step: buy units for all but 3 to 5 PUs
    advanceToStep(bridge, "germanPurchase");
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.start();
    final int infantry = (startingPus - 3) / 3;
    assertThat(delegate.purchase(purchaseOf("buyInfantry", infantry, "buyArmour", 0))).isNull();
    delegate.end();
    final int left = germans.getResources().getQuantity(Constants.PUS);
    assertThat(left).isEqualTo(startingPus - infantry * 3).isLessThan(6);

    // as an older client would offer it: the step after combat move is a second purchase
    advanceToStep(bridge, "germanCombatPurchase");
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.start();
    assertThat(delegate.delegateCurrentlyRequiresUserInput()).isFalse();
    assertThat(delegate.purchaseRepair(Map.of(factory, repair)))
        .isEqualTo(I18n.text("rules.PurchaseDelegate.alreadyPurchased"));
    assertThat(delegate.purchase(purchaseOf("buyInfantry", 1, "buyArmour", 0)))
        .isEqualTo(I18n.text("rules.PurchaseDelegate.alreadyPurchased"));
    assertThat(germans.getResources().getQuantity(Constants.PUS)).isEqualTo(left);
    assertThat(factory.getUnitDamage()).isEqualTo(6);
    // the units bought in the normal step are kept
    assertThat(germans.getUnitCollection().size()).isGreaterThanOrEqualTo(infantry);
  }

  private PurchaseDelegate startPurchaseDelegate(final String stepName) {
    final IDelegateBridge bridge = newDelegateBridge(germans);
    advanceToStep(bridge, stepName);
    final PurchaseDelegate delegate = (PurchaseDelegate) data.getDelegate("purchase");
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.start();
    return delegate;
  }

  @Test
  void mapsThatBuyAfterCombatMoveAreLeftAlone() {
    moveGermanPurchaseAfterCombatMove();
    final List<String> before = stepNames();

    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    final List<String> names = stepNames();
    assertThat(names.indexOf("germanPurchase")).isEqualTo(names.indexOf("germanCombatMove") + 1);
    assertThat(names).doesNotContain("germanCombatPurchase");
    assertThat(names.subList(0, names.indexOf("germanPurchase")))
        .isEqualTo(before.subList(0, before.indexOf("germanPurchase")));
  }

  private void moveGermanPurchaseAfterCombatMove() {
    final List<String> names = stepNames();
    final GameStep purchase = data.getSequence().getStep(names.indexOf("germanPurchase"));
    data.getSequence().removeStep(names.indexOf("germanPurchase"));
    data.getSequence().insertStepAfter(stepNames().indexOf("germanCombatMove"), purchase);
  }

  @Test
  void skippedPurchaseIsRememberedThroughCombatMoveAndSaves() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    final IDelegateBridge bridge = newDelegateBridge(germans);
    final PurchaseDelegate delegate = (PurchaseDelegate) data.getDelegate("purchase");
    delegate.setDelegateBridgeAndPlayer(bridge);
    advanceToStep(bridge, "germanPurchase");
    delegate.start();

    CombatMovePurchase.leaveCurrentPurchaseForCombatMove(data, germans);
    delegate.end();
    advanceToStep(bridge, "germanCombatMove");

    assertThat(CombatMovePurchase.isPurchaseLeftForCombatMove(data, germans)).isTrue();
    final PurchaseDelegate loaded = new PurchaseDelegate();
    loaded.loadState(delegate.saveState());
    assertThat(loaded.isPurchaseLeftForCombatMove(germans)).isTrue();

    advanceToStep(bridge, "germanCombatPurchase");
    delegate.start();
    assertThat(CombatMovePurchase.isPurchaseLeftForCombatMove(data, germans)).isTrue();
    delegate.end();
    assertThat(delegate.isPurchaseLeftForCombatMove(germans)).isFalse();
  }

  @Test
  void hostRecordsTheSkipWhenAPlayerAsksIt() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    final IDelegateBridge bridge = newDelegateBridge(germans);
    final PurchaseDelegate delegate = (PurchaseDelegate) data.getDelegate("purchase");
    delegate.setDelegateBridgeAndPlayer(bridge);
    advanceToStep(bridge, "germanPurchase");

    assertThat(delegate.leavePurchaseForCombatMove()).isNull();

    assertThat(delegate.isPurchaseLeftForCombatMove(germans)).isTrue();
  }

  @Test
  void hostRefusesTheSkipWithoutAStepAfterCombatMove() {
    final IDelegateBridge bridge = newDelegateBridge(germans);
    final PurchaseDelegate delegate = (PurchaseDelegate) data.getDelegate("purchase");
    delegate.setDelegateBridgeAndPlayer(bridge);
    advanceToStep(bridge, "germanPurchase");

    assertThat(delegate.leavePurchaseForCombatMove()).isNotNull();

    assertThat(delegate.isPurchaseLeftForCombatMove(germans)).isFalse();
  }

  @Test
  void savingFromHistoryAtARemovedStepResumesAtThatCombatMove() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    final var sequence = data.getSequence();

    assertThat(
            CombatMovePurchase.findStepToResumeInstead(sequence, "germanCombatPurchase", germans))
        .isEmpty();
    CombatMovePurchase.removeUnusedCombatMovePurchaseSteps(data);

    assertThat(
            CombatMovePurchase.findStepToResumeInstead(sequence, "germanCombatPurchase", germans))
        .map(GameStep::getName)
        .contains("germanCombatMove");
    assertThat(CombatMovePurchase.findStepToResumeInstead(sequence, "germanBattle", germans))
        .isEmpty();
  }

  @Test
  void purchaseMadeInTheNormalStepIsNotOfferedAgainAfterCombatMove() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    advanceToStep(newDelegateBridge(germans), "germanCombatMove");

    assertThat(CombatMovePurchase.isPurchaseLeftForCombatMove(data, germans)).isFalse();
  }

  @Test
  void aSkipLeftOverFromAnEarlierTurnIsForgottenWhenTheNormalPurchaseStarts() {
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    final IDelegateBridge bridge = newDelegateBridge(germans);
    final PurchaseDelegate delegate = (PurchaseDelegate) data.getDelegate("purchase");
    delegate.setDelegateBridgeAndPlayer(bridge);
    delegate.leavePurchaseForCombatMove(germans);

    advanceToStep(bridge, "germanPurchase");
    delegate.start();

    assertThat(delegate.isPurchaseLeftForCombatMove(germans)).isFalse();
  }

  private Unit germanFactory() {
    return data.getMap().getTerritoryOrThrow("Germany").getUnitCollection().stream()
        .filter(Matches.unitCanProduceUnits())
        .findFirst()
        .orElseThrow();
  }

  private IntegerMap<ProductionRule> purchaseOf(
      final String firstRule, final int first, final String secondRule, final int second) {
    final IntegerMap<ProductionRule> purchase = new IntegerMap<>();
    purchase.put(data.getProductionRuleList().getProductionRule(firstRule), first);
    purchase.put(data.getProductionRuleList().getProductionRule(secondRule), second);
    return purchase;
  }

  private IntegerMap<Resource> pus(final int amount) {
    final IntegerMap<Resource> resources = new IntegerMap<>();
    resources.put(data.getResourceList().getResourceOrThrow(Constants.PUS), amount);
    return resources;
  }
}
