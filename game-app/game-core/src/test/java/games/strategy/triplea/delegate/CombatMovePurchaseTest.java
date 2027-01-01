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
import games.strategy.engine.data.properties.BooleanProperty;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.engine.data.properties.IEditableProperty;
import games.strategy.engine.delegate.IDelegateBridge;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.I18n;
import games.strategy.engine.framework.message.PlayerListing;
import games.strategy.engine.framework.startup.ui.FileBackedGamePropertiesCache;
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
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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

    setGameOption(false);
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
    setGameOption(false);
    final byte[] fromBot =
        GameProperties.writeEditableProperties(data.getProperties().getEditableProperties());
    final List<IEditableProperty<?>> edited = GameProperties.readEditableProperties(fromBot);
    edited.stream()
        .filter(p -> p.getName().equals(Constants.MERGE_PURCHASE_AND_MOVE))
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
                .get(Constants.MERGE_PURCHASE_AND_MOVE);
    option.setValue(on);
  }

  private static IEditableProperty<?> gameOption(final GameData data) {
    return data.getProperties()
        .getEditablePropertiesByName()
        .get(Constants.MERGE_PURCHASE_AND_MOVE);
  }

  @Test
  void gameOptionStartsOnWhenTheScanFindsNothing() {
    assertThat(gameOption(data).getValue()).isEqualTo(true);
    assertThat(gameOption(data).getNote()).isEqualTo("Recommended for this map");
  }

  @Test
  void gameOptionStartsOffAndSaysWhyWhenTheScanFindsReasons() {
    final GameData pactOfSteel = TestMapGameData.PACT_OF_STEEL_2.getGameData();

    assertThat(gameOption(pactOfSteel).getValue()).isEqualTo(false);
    assertThat(gameOption(pactOfSteel).getNote()).isEqualTo("Not recommended for this map");
    assertThat(gameOption(pactOfSteel).getDescription())
        .contains("dice can be rolled")
        .contains(" and ");
  }

  @ParameterizedTest
  @EnumSource(
      value = TestMapGameData.class,
      names = {"WW2V3_1941", "PACT_OF_STEEL_2"})
  void theHostsSavedDefaultWinsOverTheScan(
      final TestMapGameData map, @TempDir final Path userFolder) throws Exception {
    final GameData hosted = map.getGameData();
    final boolean hostsChoice = !(Boolean) gameOption(hosted).getValue();
    gameOption(hosted).validateAndSet(hostsChoice);

    final GameData openedAgain = map.getGameData();
    final String userHome = System.setProperty("user.home", userFolder.toString());
    try {
      final var savedDefaults = new FileBackedGamePropertiesCache();
      savedDefaults.cacheGameProperties(hosted);
      savedDefaults.loadCachedGamePropertiesInto(openedAgain);
    } finally {
      System.setProperty("user.home", userHome);
    }

    assertThat(gameOption(openedAgain).getValue()).isEqualTo(hostsChoice);
  }

  private static final String RISKY = "trigger: dice can be rolled";
  private static final String UNCLEAR = "step: " + CombatMovePurchaseCheck.UNKNOWN_STEP;

  private static void assertTexts(
      final BooleanProperty option, final String note, final String explanation) {
    assertThat(option.getNote()).isEqualTo(note);
    assertThat(option.getDescription())
        .endsWith(
            "Buy units during your move instead of in a separate purchase phase.<br>"
                + explanation);
  }

  private static CombatMovePurchase.ReasonsAgainst buyingFirst(final Set<String> reasons) {
    return new CombatMovePurchase.ReasonsAgainst(reasons, null);
  }

  @Test
  void textsWhenThePurchaseComesAfterTheMove() {
    assertTexts(
        CombatMovePurchase.newGameOption(
            false, null, new CombatMovePurchase.ReasonsAgainst(null, Set.of(RISKY)), true),
        "Not recommended for this map",
        "Between the two phases, dice can be rolled. If your money, your units or what you can buy"
            + " changed, the purchase window opens again before you pay. You can still turn it on.");
    assertTexts(
        CombatMovePurchase.newGameOption(
            true, null, new CombatMovePurchase.ReasonsAgainst(null, Set.of()), false),
        "Recommended for this map",
        "Nothing in this map's rules happens between the two phases.");
  }

  @Test
  void textsOnAMapWithBothOrders() {
    final String both =
        "Buy units during your move instead of in a separate purchase phase. This map has purchases"
            + " both before and after a move, and all of them are merged.<br>";
    assertThat(
            CombatMovePurchase.newGameOption(
                    true, null, new CombatMovePurchase.ReasonsAgainst(Set.of(), Set.of()), false)
                .getDescription())
        .endsWith(both + "Nothing in this map's rules happens between the two phases.");
    assertThat(
            CombatMovePurchase.newGameOption(
                    false,
                    null,
                    new CombatMovePurchase.ReasonsAgainst(
                        Set.of("a: money can change"), Set.of(RISKY)),
                    false)
                .getDescription())
        .endsWith(
            both
                + "Between a purchase and the move after it, money can change. Between a move and"
                + " the purchase after it, dice can be rolled. If your money, your units or what you can"
                + " buy changed, the purchase window opens again before you pay. You can still turn it"
                + " on.");
  }

  @Test
  void textsWhenTheMapDoesNotSetTheOption() {
    assertTexts(
        CombatMovePurchase.newGameOption(true, null, buyingFirst(Set.of()), false),
        "Recommended for this map",
        "Nothing in this map's rules happens between the two phases.");
    assertTexts(
        CombatMovePurchase.newGameOption(true, null, buyingFirst(Set.of()), true),
        "Recommended for this map",
        "Some extra information may be visible while buying (AA losses, etc.), but this is deemed minor.");
    assertTexts(
        CombatMovePurchase.newGameOption(false, null, buyingFirst(Set.of(RISKY, UNCLEAR)), true),
        "Not recommended for this map",
        "Between the two phases, dice can be rolled. You can still turn it on.");
    assertTexts(
        CombatMovePurchase.newGameOption(false, null, buyingFirst(Set.of(UNCLEAR)), true),
        "Unclear for this map",
        "This map's XML has complex features. You can still turn it on.");
  }

  @Test
  void textsWhenTheMapSetsTheOption() {
    assertTexts(
        CombatMovePurchase.newGameOption(true, true, buyingFirst(Set.of(RISKY)), false),
        "Not recommended for this map",
        "Between the two phases, dice can be rolled.<br>This map turns it on by default.");
    assertTexts(
        CombatMovePurchase.newGameOption(false, false, buyingFirst(Set.of()), false),
        "Recommended for this map",
        "Nothing in this map's rules happens between the two phases."
            + "<br>This map turns it off by default.");
  }

  @Test
  void onlyTheThreeMostImportantReasonsAreShown() {
    final Set<String> reasons =
        Set.of(
            "a: another player can be asked to agree",
            "b: money can change",
            "c: territories can change owner",
            "d: units can be added or removed");

    assertThat(
            CombatMovePurchase.newGameOption(false, null, buyingFirst(reasons), false)
                .getDescription())
        .contains(
            "Between the two phases, units can be added or removed, territories can change owner,"
                + " money can change and more.");
  }

  @Test
  void theNoteIsSentWithTheOptions() throws Exception {
    final byte[] bytes =
        GameProperties.writeEditableProperties(data.getProperties().getEditableProperties());

    assertThat(GameProperties.readEditableProperties(bytes))
        .filteredOn(option -> option.getName().equals(Constants.MERGE_PURCHASE_AND_MOVE))
        .singleElement()
        .satisfies(option -> assertThat(option.getNote()).isEqualTo("Recommended for this map"));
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

    assertThat(Properties.getMergePurchaseAndMove(loaded.getProperties())).isTrue();
  }

  @Test
  void gameOptionIsKeptInSaves() throws Exception {
    setGameOption(true);

    final byte[] bytes = IoUtils.writeToMemory(os -> GameDataManager.saveGame(os, data));
    final GameData loaded = GameDataManager.loadGame(new ByteArrayInputStream(bytes)).orElseThrow();

    assertThat(Properties.getMergePurchaseAndMove(loaded.getProperties())).isTrue();
    assertThat(loaded.getProperties().getEditableProperties())
        .filteredOn(p -> p.getName().equals(Constants.MERGE_PURCHASE_AND_MOVE))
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
    assertThat(CombatMovePurchase.isInPlannedPurchaseStep(data)).isFalse();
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

    assertThat(CombatMovePurchase.isInPlannedPurchaseStep(data)).isTrue();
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
  void aPurchaseRightAfterCombatMoveGetsNoSecondStep() {
    moveGermanPurchaseAfterCombatMove();
    final List<String> before = stepNames();

    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    final List<String> names = stepNames();
    assertThat(names).doesNotContain("germanCombatPurchase");
    assertThat(names.subList(0, names.indexOf("germanPurchase")))
        .isEqualTo(before.subList(0, before.indexOf("germanPurchase")));
  }

  @Test
  void aPurchaseRightAfterCombatMoveCanBePlannedDuringItWhenTheOptionIsOn() {
    moveGermanPurchaseAfterCombatMove();
    final IDelegateBridge bridge = newDelegateBridge(germans);
    advanceToStep(bridge, "germanCombatMove");
    assertThat(CombatMovePurchase.isPurchaseLeftForCombatMove(data, germans)).isFalse();

    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    assertThat(CombatMovePurchase.isPurchaseLeftForCombatMove(data, germans)).isTrue();
    assertThat(CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(data, germans))
        .isPresent();
    advanceToStep(bridge, "germanPurchase");
    assertThat(CombatMovePurchase.isInPlannedPurchaseStep(data)).isTrue();
    assertThat(CombatMovePurchase.isPurchaseLeftForCombatMove(data, germans)).isTrue();
    assertThat(CombatMovePurchase.canDeferCurrentPurchase(data, germans)).isFalse();
  }

  @Test
  void eachNationFollowsItsOwnOrderOnAMapWithBoth() {
    moveGermanPurchaseAfterCombatMove();

    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    assertThat(stepNames())
        .containsSubsequence("russianPurchase", "russianCombatMove", "russianCombatPurchase")
        .containsSubsequence("germanCombatMove", "germanPurchase")
        .doesNotContain("germanCombatPurchase");
  }

  @Test
  void anAirborneMoveMayComeBetweenCombatMoveAndThePurchaseAfterIt() {
    moveGermanPurchaseAfterCombatMove();
    final GameStep move = data.getSequence().getStep(stepNames().indexOf("germanCombatMove"));
    data.getSequence()
        .insertStepAfter(
            stepNames().indexOf("germanCombatMove"),
            new GameStep(
                "germanAirborneCombatMove",
                "Airborne",
                germans,
                move.getDelegate(),
                data,
                new java.util.Properties()));
    CombatMovePurchase.addCombatMovePurchaseSteps(data);
    final IDelegateBridge bridge = newDelegateBridge(germans);

    advanceToStep(bridge, "germanCombatMove");
    assertThat(CombatMovePurchase.isPurchaseLeftForCombatMove(data, germans)).isTrue();
    advanceToStep(bridge, "germanAirborneCombatMove");
    assertThat(CombatMovePurchase.findPurchaseDelegateForCurrentCombatMove(data, germans))
        .isEmpty();
    advanceToStep(bridge, "germanPurchase");
    assertThat(CombatMovePurchase.isInPlannedPurchaseStep(data)).isTrue();
  }

  @Test
  void aPlannedUnitThatIsNoLongerForSaleIsLeftOut() {
    final List<ProductionRule> rules = germans.getProductionFrontier().getRules();
    final IntegerMap<ProductionRule> plan = new IntegerMap<>();
    plan.put(rules.get(0), 1);
    plan.put(rules.get(1), 2);
    germans.getProductionFrontier().removeRule(rules.get(1));

    final IntegerMap<ProductionRule> offered = new IntegerMap<>();
    offered.put(germans.getProductionFrontier().getRules().get(0), 1);
    assertThat(CombatMovePurchase.stillOffered(plan, germans)).isEqualTo(offered);
  }

  @Test
  void aPurchaseRightAfterCombatMoveIsNormalAgainWhenTheOptionIsTurnedOff() {
    moveGermanPurchaseAfterCombatMove();
    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    CombatMovePurchase.removeUnusedCombatMovePurchaseSteps(data);

    final IDelegateBridge bridge = newDelegateBridge(germans);
    advanceToStep(bridge, "germanCombatMove");
    assertThat(CombatMovePurchase.isPurchaseLeftForCombatMove(data, germans)).isFalse();
    advanceToStep(bridge, "germanPurchase");
    assertThat(CombatMovePurchase.isInPlannedPurchaseStep(data)).isFalse();
  }

  @Test
  void theOptionIsOfferedWhenTheOnlyPurchaseIsRightAfterCombatMove() {
    moveGermanPurchaseAfterCombatMove();
    for (int index = data.getSequence().size() - 1; index >= 0; index--) {
      final GameStep step = data.getSequence().getStep(index);
      if (GameStep.isPurchaseStepName(step.getName()) && !germans.equals(step.getPlayerId())) {
        data.getSequence().removeStep(index);
      }
    }

    CombatMovePurchase.addGameOption(data);

    assertThat(
            data.getProperties()
                .getEditablePropertiesByName()
                .get(Constants.MERGE_PURCHASE_AND_MOVE)
                .getDescription())
        .contains("Nothing in this map's rules happens between the two phases.");
  }

  private void moveGermanPurchaseAfterCombatMove() {
    moveGermanPurchaseAfter("germanCombatMove");
  }

  private void moveGermanPurchaseAfter(final String stepName) {
    final List<String> names = stepNames();
    final GameStep purchase = data.getSequence().getStep(names.indexOf("germanPurchase"));
    data.getSequence().removeStep(names.indexOf("germanPurchase"));
    data.getSequence().insertStepAfter(stepNames().indexOf(stepName), purchase);
  }

  @Test
  void aPurchaseRightBeforeNonCombatMoveGetsAStepAfterIt() {
    moveGermanPurchaseAfter("germanBattle");
    final IDelegateBridge bridge = newDelegateBridge(germans);

    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    assertThat(stepNames())
        .containsSubsequence(
            "germanCombatMove",
            "germanBattle",
            "germanPurchase",
            "germanNonCombatMove",
            "germanNonCombatPurchase",
            "germanPlace")
        .doesNotContain("germanCombatPurchase");
    advanceToStep(bridge, "germanPurchase");
    assertThat(CombatMovePurchase.canDeferCurrentPurchase(data, germans)).isTrue();
    ((PurchaseDelegate) data.getDelegate("purchase")).leavePurchaseForCombatMove(germans);
    advanceToStep(bridge, "germanNonCombatMove");
    assertThat(CombatMovePurchase.isPurchaseLeftForCombatMove(data, germans)).isTrue();
    assertThat(CombatMovePurchase.isBuyingAfterCombatMoveAnyway(data, germans)).isFalse();
    advanceToStep(bridge, "germanNonCombatPurchase");
    assertThat(CombatMovePurchase.isInPlannedPurchaseStep(data)).isTrue();
  }

  @Test
  void aPurchaseRightAfterNonCombatMoveIsPlannedOnlyDuringThatMove() {
    moveGermanPurchaseAfter("germanNonCombatMove");
    final IDelegateBridge bridge = newDelegateBridge(germans);

    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    assertThat(stepNames()).doesNotContain("germanCombatPurchase", "germanNonCombatPurchase");
    advanceToStep(bridge, "germanCombatMove");
    assertThat(CombatMovePurchase.isPurchaseLeftForCombatMove(data, germans)).isFalse();
    advanceToStep(bridge, "germanNonCombatMove");
    assertThat(CombatMovePurchase.isPurchaseLeftForCombatMove(data, germans)).isTrue();
    advanceToStep(bridge, "germanPurchase");
    assertThat(CombatMovePurchase.isInPlannedPurchaseStep(data)).isTrue();
  }

  @Test
  void aTurnWithAPurchaseBeforeCombatMoveAndOneAfterNonCombatMoveMergesBoth() {
    final var sequence = data.getSequence();
    final GameStep purchase = sequence.getStep(stepNames().indexOf("germanPurchase"));
    sequence.insertStepAfter(
        stepNames().indexOf("germanNonCombatMove"),
        new GameStep(
            "germanSecondPurchase",
            "Second Purchase",
            germans,
            purchase.getDelegate(),
            data,
            new java.util.Properties()));
    final IDelegateBridge bridge = newDelegateBridge(germans);

    CombatMovePurchase.addGameOption(data);
    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    assertThat(gameOption(data).getDescription())
        .contains("This map has purchases both before and after a move");
    final PurchaseDelegate delegate = startPurchaseDelegate("germanPurchase");
    delegate.leavePurchaseForCombatMove(germans);
    delegate.end();
    advanceToStep(bridge, "germanCombatMove");
    assertThat(CombatMovePurchase.isPurchaseLeftForCombatMove(data, germans)).isTrue();
    startPurchaseDelegate("germanCombatPurchase");
    assertThat(delegate.delegateCurrentlyRequiresUserInput()).isTrue();
    delegate.end();
    advanceToStep(bridge, "germanNonCombatMove");
    assertThat(CombatMovePurchase.isPurchaseLeftForCombatMove(data, germans)).isTrue();
    startPurchaseDelegate("germanSecondPurchase");
    assertThat(delegate.delegateCurrentlyRequiresUserInput()).isTrue();
  }

  @Test
  void aPurchaseBetweenTwoMovesGoesWithTheOneAfterIt() {
    final var sequence = data.getSequence();
    final GameStep move = sequence.getStep(stepNames().indexOf("germanNonCombatMove"));
    sequence.insertStepAfter(
        stepNames().indexOf("germanPurchase") - 1,
        new GameStep(
            "germanFirstNonCombatMove",
            "Forced March",
            germans,
            move.getDelegate(),
            data,
            new java.util.Properties()));
    final IDelegateBridge bridge = newDelegateBridge(germans);

    CombatMovePurchase.addCombatMovePurchaseSteps(data);

    advanceToStep(bridge, "germanFirstNonCombatMove");
    assertThat(CombatMovePurchase.isPurchaseLeftForCombatMove(data, germans)).isFalse();
    advanceToStep(bridge, "germanPurchase");
    assertThat(CombatMovePurchase.isInPlannedPurchaseStep(data)).isFalse();
    assertThat(CombatMovePurchase.canDeferCurrentPurchase(data, germans)).isTrue();
  }

  @Test
  void savingFromHistoryAtARemovedStepResumesAtThatNonCombatMove() {
    assertThat(
            CombatMovePurchase.findStepToResumeInstead(
                data.getSequence(), "germanNonCombatPurchase", germans))
        .map(GameStep::getName)
        .contains("germanNonCombatMove");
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
