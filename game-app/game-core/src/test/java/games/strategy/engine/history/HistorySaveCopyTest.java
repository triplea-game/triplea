package games.strategy.engine.history;

import static games.strategy.triplea.delegate.GameDataTestUtil.armour;
import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.Change;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.xml.TestMapGameData;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

final class HistorySaveCopyTest {
  private final GameData viewed = TestMapGameData.REVISED.getGameData();
  private final Unit unit = territory("Germany", viewed).getUnits().iterator().next();

  @Test
  void cuttingTheHistoryOfASaveCopyRewindsTheCopyOnly() {
    final HistoryWriter writer = viewed.getHistory().getHistoryWriter();
    writer.startNextStep("germansCombatMove", "move", germans(viewed), "Combat Move");
    writer.startEvent("before the move");
    recordChange(Unit.PropertyName.BONUS_MOVEMENT, 1);
    writer.startEvent("the move");
    recordChange(Unit.PropertyName.ALREADY_MOVED, BigDecimal.ONE);
    viewed.getHistory().enableSeeking(null);
    final HistoryNode step = (HistoryNode) viewed.getHistory().getLastNode().getParent();
    final HistoryNode beforeTheMove = (HistoryNode) step.getChildAt(0);

    final GameData saveCopy =
        GameDataUtils.cloneGameData(
                viewed,
                GameDataManager.Options.builder()
                    .withHistoryCopyMode(GameDataManager.Options.HistoryCopyMode.DEEP)
                    .withDelegates(true)
                    .build())
            .orElseThrow();
    saveCopy.getHistory().removeAllHistoryAfterNode(beforeTheMove);

    assertThat(saveCopy.getUnits().get(unit.getId()).getAlreadyMoved())
        .as("the saved game is back at the point before the move")
        .isEqualByComparingTo(BigDecimal.ZERO);
    assertThat(unit.getAlreadyMoved())
        .as("the open history view still shows the move")
        .isEqualByComparingTo(BigDecimal.ONE);
    assertThat(saveCopy.getHistory().getLastNode().getTitle()).isEqualTo("before the move");
  }

  @Test
  void pickedEventWithoutChangesStaysAndLaterOnesGo() {
    startRound(1);
    startStep("Combat Move");
    startEvent("the move");
    recordChange(Unit.PropertyName.ALREADY_MOVED, BigDecimal.ONE);
    final HistoryNode picked = startEvent("no change");
    startEvent("no change either");
    startEvent("the next move");
    recordChange(Unit.PropertyName.BONUS_MOVEMENT, 1);

    final GameData saveCopy = saveCopyCutAt(picked);

    assertThat(titles(saveCopy))
        .containsExactly("Game History", "Round: 1", "Combat Move", "the move", "no change");
    assertThat(saveCopy.getUnits().get(unit.getId()).getAlreadyMoved())
        .isEqualByComparingTo(BigDecimal.ONE);
    assertThat(saveCopy.getUnits().get(unit.getId()).getBonusMovement()).isZero();
  }

  @Test
  void pickedStepStaysAsTheStepThatIsAboutToBePlayed() {
    startRound(1);
    startStep("Combat Move");
    startEvent("the move");
    recordChange(Unit.PropertyName.ALREADY_MOVED, BigDecimal.ONE);
    final HistoryNode picked = startStep("Combat");
    startEvent("battle");
    recordChange(Unit.PropertyName.BONUS_MOVEMENT, 1);

    final GameData saveCopy = saveCopyCutAt(picked);

    assertThat(titles(saveCopy))
        .containsExactly("Game History", "Round: 1", "Combat Move", "the move", "Combat");
    assertThat(saveCopy.getUnits().get(unit.getId()).getAlreadyMoved())
        .isEqualByComparingTo(BigDecimal.ONE);
    assertThat(saveCopy.getUnits().get(unit.getId()).getBonusMovement()).isZero();
  }

  @Test
  void pickedStepIncludesChangesOfASkippedStepBeforeIt() {
    startRound(1);
    startStep("Combat Move");
    startEvent("the move");
    recordChange(Unit.PropertyName.ALREADY_MOVED, BigDecimal.ONE);
    startStep("step without events");
    recordChange(Unit.PropertyName.BONUS_MOVEMENT, 1);
    final HistoryNode picked = startStep("Combat");
    startEvent("battle");

    final GameData reloaded = saveAndReload(saveCopyCutAt(picked));

    assertThat(titles(reloaded))
        .containsExactly("Game History", "Round: 1", "Combat Move", "the move", "Combat");
    assertThat(reloaded.getUnits().get(unit.getId()).getBonusMovement()).isEqualTo(1);
  }

  /**
   * The step without events is dropped from the history, but its change stays. Reading the copy
   * adds an event for that change, so the copy has one node more than the viewed history.
   */
  @Test
  void pickedEventIsFoundInACopyWithAnExtraNode() {
    startRound(1);
    startStep("step without events");
    recordChange(Unit.PropertyName.BONUS_MOVEMENT, 1);
    startStep("Combat");
    final HistoryNode picked = startEvent("picked");
    startEvent("later");
    startEvent("the move");
    recordChange(Unit.PropertyName.ALREADY_MOVED, BigDecimal.ONE);

    final List<String> titles = titles(saveCopyCutAt(picked));

    assertThat(titles).hasSize(5).startsWith("Game History", "Round: 1");
    assertThat(titles.get(2)).startsWith("Filler event for change");
    assertThat(titles).endsWith("Combat", "picked");
  }

  @Test
  void pickedRoundStaysWithoutItsSteps() {
    startRound(1);
    startStep("Combat Move");
    startEvent("the move");
    recordChange(Unit.PropertyName.ALREADY_MOVED, BigDecimal.ONE);
    final HistoryNode picked = startRound(2);
    startStep("Purchase");
    startEvent("no change");

    assertThat(titles(saveCopyCutAt(picked)))
        .containsExactly("Game History", "Round: 1", "Combat Move", "the move", "Round: 2");
  }

  @Test
  void historySavedBeforeTheFirstChangeCanBeAddedTo() {
    final HistoryNode round = startRound(1);
    startStep("Combat Move");
    startEvent("the move");
    recordChange(Unit.PropertyName.ALREADY_MOVED, BigDecimal.ONE);

    for (final HistoryNode picked : List.of(round, (HistoryNode) round.getRoot())) {
      final GameData reloaded = saveAndReload(saveCopyCutAt(picked));
      reloaded.getHistory().getHistoryWriter().startEvent("next event");

      assertThat(titles(reloaded)).containsExactly("Game History", "Round: 1", "next event");
    }
  }

  @Test
  void pickedEventWithDetailsIsNotYetPlayedUnlessItChangedNothing() {
    startRound(1);
    startStep("Combat");
    final HistoryNode missed = startEvent("missed");
    writer().addChildToEvent(new EventChild("dice of the miss", null));
    final HistoryNode hit = startEvent("hit");
    writer().addChildToEvent(new EventChild("dice of the hit", null));
    recordChange(Unit.PropertyName.BONUS_MOVEMENT, 1);
    startEvent("later");

    assertThat(titles(saveCopyCutAt(missed)))
        .containsExactly("Game History", "Round: 1", "Combat", "missed", "dice of the miss");
    assertThat(titles(saveCopyCutAt(hit)))
        .containsExactly("Game History", "Round: 1", "Combat", "missed", "dice of the miss");
    assertThat(titles(saveCopyCutAt((HistoryNode) hit.getFirstChild())))
        .containsExactly(
            "Game History",
            "Round: 1",
            "Combat",
            "missed",
            "dice of the miss",
            "hit",
            "dice of the hit");
  }

  @Test
  void saveCopyHasTheAttachmentValuesOfThePickedNodeAfterGoingBackAndForth() throws Exception {
    final UnitAttachment armour = armour(viewed).getUnitAttachment();
    armour.getPropertyOrThrow("receivesAbilityWhenWith").setValue("canBlitz:infantry");
    startRound(1);
    startStep("Combat Move");
    final HistoryNode picked = startEvent("no change yet");
    final HistoryNode changed = startEvent("trigger");
    final Change change =
        ChangeFactory.attachmentPropertyChange(
            armour, "canBlitz:artillery", "receivesAbilityWhenWith");
    viewed.performChange(change);
    writer().addChange(change);
    viewed.getHistory().enableSeeking(null);
    viewed.getHistory().gotoNode(picked);
    viewed.getHistory().gotoNode(changed);
    viewed.getHistory().gotoNode(picked);

    final GameData saveCopy = saveCopyCutAt(picked);

    assertThat(armour.getReceivesAbilityWhenWith()).containsExactly("canBlitz:infantry");
    assertThat(armour(saveCopy).getUnitAttachment().getReceivesAbilityWhenWith())
        .containsExactly("canBlitz:infantry");
  }

  private HistoryWriter writer() {
    return viewed.getHistory().getHistoryWriter();
  }

  private HistoryNode startRound(final int round) {
    writer().startNextRound(round);
    return viewed.getHistory().getLastNode();
  }

  private HistoryNode startStep(final String displayName) {
    writer().startNextStep("step", "delegate", germans(viewed), displayName);
    return viewed.getHistory().getLastNode();
  }

  private HistoryNode startEvent(final String title) {
    writer().startEvent(title);
    return viewed.getHistory().getLastNode();
  }

  private GameData saveCopyCutAt(final HistoryNode picked) {
    final GameData saveCopy =
        GameDataUtils.cloneGameData(
                viewed,
                GameDataManager.Options.builder()
                    .withHistoryCopyMode(GameDataManager.Options.HistoryCopyMode.DEEP)
                    .withDelegates(true)
                    .build())
            .orElseThrow();
    saveCopy.getHistory().enableSeeking(null);
    saveCopy.getHistory().removeAllHistoryAfterNode(picked);
    return saveCopy;
  }

  private static GameData saveAndReload(final GameData gameData) {
    return GameDataUtils.cloneGameData(gameData, GameDataManager.Options.forSaveGame())
        .orElseThrow();
  }

  private static List<String> titles(final GameData gameData) {
    return Collections.list(((HistoryNode) gameData.getHistory().getRoot()).preorderEnumeration())
        .stream()
        .map(node -> ((HistoryNode) node).getTitle())
        .toList();
  }

  private void recordChange(final Unit.PropertyName property, final Object value) {
    final Change change = ChangeFactory.unitPropertyChange(unit, value, property);
    viewed.performChange(change);
    viewed.getHistory().getHistoryWriter().addChange(change);
  }
}
