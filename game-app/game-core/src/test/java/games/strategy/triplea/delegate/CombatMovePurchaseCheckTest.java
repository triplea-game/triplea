package games.strategy.triplea.delegate;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameSequence;
import games.strategy.engine.data.GameStep;
import games.strategy.triplea.Constants;
import games.strategy.triplea.attachments.TriggerAttachment;
import games.strategy.triplea.attachments.UnitSupportAttachment;
import games.strategy.triplea.attachments.UserActionAttachment;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.Properties;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

final class CombatMovePurchaseCheckTest {
  private final GameData data = TestMapGameData.WW2V3_1941.getGameData();
  private final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");

  @BeforeEach
  void useTriggers() {
    data.getProperties().set(Constants.USE_TRIGGERS, true);
  }

  private TriggerAttachment addTrigger(final String name, final String... options)
      throws Exception {
    final TriggerAttachment trigger = new TriggerAttachment(name, germans, data);
    for (int i = 0; i < options.length; i += 2) {
      trigger.getPropertyOrThrow(options[i]).setValue(options[i + 1]);
    }
    germans.addAttachment(name, trigger);
    return trigger;
  }

  private void insertStepBeforeGermanCombatMove(
      final String name, final String player, final String delegate) {
    final List<GameStep> steps = data.getSequence().getSteps();
    final int combatMove =
        steps.stream().map(GameStep::getName).toList().indexOf("germanCombatMove");
    data.getSequence()
        .insertStepAfter(
            combatMove - 1,
            new GameStep(
                name,
                null,
                data.getPlayerList().getPlayerId(player),
                data.getDelegate(delegate),
                data,
                new Properties()));
  }

  @Test
  void noReasonsWhenNothingHappensBetweenPurchaseAndCombatMove() {
    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data)).isEmpty();
  }

  @Test
  void findsReasonsWhenTriggersOrActionsInBetweenAffectBuying() {
    final GameData pactOfSteel = TestMapGameData.PACT_OF_STEEL_2.getGameData();

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(pactOfSteel))
        .contains(
            "triggerAttachmentRussians5_FarEastReserves: units can be added or removed",
            "politicalActionAttachmentItaliansDeclareWarOnChineseAndAmericans: dice can be rolled",
            "politicalActionAttachmentItaliansProposeCeasefireRussians: another player can be"
                + " asked to agree");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"after:germanPurchase", "before:germanCombatMove", "after:germanCombatMove"})
  void findsTriggersFromPurchaseToTheEndOfCombatMove(final String when) throws Exception {
    addTrigger("triggerTest", "when", when, "resource", "PUs", "resourceCount", "5");

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data))
        .containsExactly("triggerTest: money can change");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"before:germanPurchase", "after:germanBattle", "before:germanNonCombatMove"})
  void ignoresTriggersAtOtherTimes(final String when) throws Exception {
    addTrigger("triggerTest", "when", when, "resource", "PUs", "resourceCount", "5");

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data)).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({
    "removeUnits, Germany:infantry, units can be added or removed",
    "placement, Germany:infantry, units can be added or removed",
    "changeOwnership, Poland:Germans:Russians:false, territories can change owner"
  })
  void findsTriggersWithoutAWhenThatFireAtTheStartOfCombatMove(
      final String option, final String value, final String reason) throws Exception {
    addTrigger("triggerTest", option, value);

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data))
        .containsExactly("triggerTest: " + reason);
  }

  @ParameterizedTest
  @CsvSource({
    "purchase, 1:infantry, units can be added or removed",
    "tech, jetPower, technology can be gained"
  })
  void findsTriggersThatGiveUnitsToPlaceOrTechnology(
      final String option, final String value, final String reason) throws Exception {
    addTrigger("triggerTest", "when", "before:germanCombatMove", option, value);

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data))
        .containsExactly("triggerTest: " + reason);
  }

  @Test
  void ignoresTriggersWithoutAWhenThatFireInOtherSteps() throws Exception {
    addTrigger("triggerTest", "resource", "PUs", "resourceCount", "5");

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data)).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({
    "territories, Germany, territoryProperty, 20:production, production can change",
    "unitType, factory, unitProperty, 1:maxBuiltPerPlayer, unit stats can change",
    "players, Germans, playerProperty, 1:maxPlacePerTerritory, various rules can change"
  })
  void findsTriggersThatChangeWhatPlayersCanBuildOrEarn(
      final String targetOption,
      final String target,
      final String propertyOption,
      final String property,
      final String reason)
      throws Exception {
    addTrigger(
        "triggerTest",
        "when",
        "before:germanCombatMove",
        targetOption,
        target,
        propertyOption,
        property);

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data))
        .containsExactly("triggerTest: " + reason);
  }

  @Test
  void findsTriggersThatChangeUnitSupportOfTheBuyer() throws Exception {
    final String support =
        UnitSupportAttachment.get(data.getUnitTypeList()).iterator().next().getName();
    addTrigger("triggerTest", "when", "before:germanCombatMove", "support", support);

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data))
        .containsExactly("triggerTest: unit stats can change");

    germans.getAttachment("triggerTest").getPropertyOrThrow("players").setValue("Japanese");
    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data)).isEmpty();
  }

  @Test
  void ignoresTriggersThatOnlyChangeWhereUnitsCanMove() throws Exception {
    addTrigger(
        "triggerTest",
        "when",
        "before:germanCombatMove",
        "playerProperty",
        "disallowed:movementRestrictionType");

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data)).isEmpty();
  }

  @Test
  void ignoresTriggersThatOnlyShowAMessage() throws Exception {
    addTrigger("triggerTest", "when", "before:germanCombatMove", "notification", "hello");

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data)).isEmpty();
  }

  @Test
  void ignoresTriggersWhenTheGameDoesNotUseThem() throws Exception {
    addTrigger(
        "triggerTest", "when", "before:germanCombatMove", "resource", "PUs", "resourceCount", "5");
    data.getProperties().set(Constants.USE_TRIGGERS, false);

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data)).isEmpty();
  }

  @Test
  void findsTriggersThatRollDice() throws Exception {
    addTrigger("triggerTest", "when", "before:germanCombatMove", "chance", "1:6");

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data))
        .containsExactly("triggerTest: dice can be rolled");
  }

  @Test
  void followsTriggersThatActivateEachOther() throws Exception {
    addTrigger("triggerMoney", "when", "after:germanEndTurn", "resource", "PUs");
    germans.getAttachment("triggerMoney").getPropertyOrThrow("resourceCount").setValue("5");
    addTrigger("triggerFirst", "when", "before:germanCombatMove");
    addTrigger("triggerSecond", "activateTrigger", "triggerMoney:1:false:false:false:false");
    ((TriggerAttachment) germans.getAttachment("triggerSecond"))
        .getPropertyOrThrow("activateTrigger")
        .setValue("triggerFirst:1:false:false:false:false");
    ((TriggerAttachment) germans.getAttachment("triggerFirst"))
        .getPropertyOrThrow("activateTrigger")
        .setValue("triggerSecond:1:false:false:false:false");

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data))
        .containsExactly("triggerMoney: money can change");
  }

  private void setTechDevelopment(final boolean value) {
    data.getProperties()
        .getEditablePropertiesByName()
        .get(Constants.TECH_DEVELOPMENT)
        .validateAndSet(value);
  }

  @Test
  void techRollInBetweenMattersOnlyWithTechOn() {
    insertStepBeforeGermanCombatMove("germanLateTech", "Germans", "tech");

    setTechDevelopment(false);
    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data)).isEmpty();

    setTechDevelopment(true);
    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data))
        .containsExactly("germanLateTech: technology can be rolled");
  }

  @Test
  void anOpponentsStepInBetweenIsAReason() {
    insertStepBeforeGermanCombatMove("russianLatePurchase", "Russians", "purchase");

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data))
        .containsExactly("russianLatePurchase: an opponent can act");
  }

  @Test
  void anAllysPurchaseInBetweenIsNoReason() {
    insertStepBeforeGermanCombatMove("japaneseLatePurchase", "Japanese", "purchase");

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data)).isEmpty();
  }

  @Test
  void aStepOfAnUnknownKindInBetweenIsAReason() {
    insertStepBeforeGermanCombatMove("germanSurprise", "Germans", "endRound");

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data))
        .containsExactly("germanSurprise: there is a step TripleA can't check");
  }

  @Test
  void anActionThatNeedsConsentOrMoneyIsAReason() throws Exception {
    final UserActionAttachment action =
        new UserActionAttachment(Constants.USERACTION_ATTACHMENT_PREFIX + "Ask", germans, data);
    action.getPropertyOrThrow("actionAccept").setValue("Japanese");
    action.getPropertyOrThrow("costResources").setValue("3:PUs");
    germans.addAttachment(action.getName(), action);
    data.addDelegate(namedDelegate(new UserActionDelegate(), "userActions"));
    insertStepBeforeGermanCombatMove("germanUserActions", "Germans", "userActions");

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data))
        .containsExactly(
            "userActionAttachmentAsk: another player can be asked to agree",
            "userActionAttachmentAsk: resources can be spent");

    action.getPropertyOrThrow("actionAccept").resetValue();
    action.getPropertyOrThrow("costResources").setValue("0:PUs");
    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data)).isEmpty();
  }

  @Test
  void politicsInBetweenIsAReasonWhenItCanHandTerritoriesBack() throws Exception {
    data.addDelegate(namedDelegate(new PoliticsDelegate(), "politics"));
    insertStepBeforeGermanCombatMove("germanPolitics", "Germans", "politics");
    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data)).isEmpty();

    data.getRelationshipTypeList()
        .getDefaultAlliedRelationship()
        .getRelationshipTypeAttachment()
        .getPropertyOrThrow("givesBackOriginalTerritories")
        .setValue("true");

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data))
        .containsExactly("germanPolitics: territories can change owner");
  }

  private static <T extends AbstractDelegate> T namedDelegate(final T delegate, final String name) {
    delegate.initialize(name, name);
    return delegate;
  }

  private void removeAlliedPurchaseInASharedTurn() {
    final GameSequence sequence = data.getSequence();
    sequence.removeStep(
        IntStream.range(0, sequence.size())
            .filter(index -> sequence.getStep(index).getName().equals("chinesePurchase"))
            .findFirst()
            .orElseThrow());
  }

  @ParameterizedTest
  @CsvSource({"true, true, true", "false, false, true", "false, true, false"})
  void aaFireAtPlanesThatFlyOverIsMinor(
      final boolean alwaysOn, final boolean onlyInAttackedTerritory, final boolean isMinor) {
    removeAlliedPurchaseInASharedTurn();
    data.getProperties()
        .getEditablePropertiesByName()
        .get(Constants.ALWAYS_ON_AA_PROPERTY)
        .validateAndSet(alwaysOn);
    data.getProperties().set(Constants.AA_TERRITORY_RESTRICTED, onlyInAttackedTerritory);

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data)).isEmpty();
    assertThat(CombatMovePurchaseCheck.showsMinorInformation(data)).isEqualTo(isMinor);
  }

  @Test
  void aHarmlessTriggerIsMinor() throws Exception {
    removeAlliedPurchaseInASharedTurn();
    assertThat(CombatMovePurchaseCheck.showsMinorInformation(data)).isFalse();

    addTrigger("triggerTest", "when", "before:germanCombatMove", "victory", "Won");

    assertThat(CombatMovePurchaseCheck.findReasonsAgainst(data)).isEmpty();
    assertThat(CombatMovePurchaseCheck.showsMinorInformation(data)).isTrue();
  }
}
