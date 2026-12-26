package games.strategy.engine.data.changefactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.Change;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.ProductionFrontier;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.TechnologyFrontier;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.data.serializer.ObjectGraphDiff;
import games.strategy.engine.framework.GameDataManager;
import games.strategy.engine.framework.GameDataUtils;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.delegate.data.BattleRecords;
import games.strategy.triplea.xml.TestMapGameData;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.triplea.java.collections.IntegerMap;

class GameDifferenceTest {
  private final GameData to = TestMapGameData.REVISED.getGameData();
  private final GameData from = copy(to);

  /** One of each kind of change, except for the edit mode, which is a property of the game. */
  static Stream<Named<Function<GameData, Change>>> changes() {
    return Stream.of(
        Named.of(
            "units go to another territory",
            data ->
                ChangeFactory.moveUnits(
                    germany(data), territory("Ukraine S.S.R.", data), germanUnits(3, data))),
        Named.of(
            "units die", data -> ChangeFactory.removeUnits(germany(data), germanUnits(3, data))),
        Named.of(
            "all units of a territory die",
            data ->
                ChangeFactory.removeUnits(germany(data), List.copyOf(germany(data).getUnits()))),
        Named.of(
            "player gets units", data -> ChangeFactory.addUnits(germans(data), newInfantry(data))),
        Named.of(
            "units are captured",
            data -> ChangeFactory.changeOwner(germanUnits(2, data), russians(data), germany(data))),
        Named.of(
            "unit gets hits",
            data ->
                ChangeFactory.unitsHit(
                    new IntegerMap<>(Map.of(germanUnits(1, data).get(0), 1)),
                    List.of(germany(data)))),
        Named.of(
            "unit gets bombing damage",
            data ->
                ChangeFactory.bombingUnitDamage(
                    new IntegerMap<>(Map.of(germanUnits(1, data).get(0), 2)),
                    List.of(germany(data)))),
        Named.of(
            "unit has moved",
            data ->
                ChangeFactory.unitPropertyChange(
                    germanUnits(1, data).get(0),
                    new BigDecimal("1.50"),
                    Unit.PropertyName.ALREADY_MOVED)),
        Named.of(
            "unit is on a transport",
            data ->
                ChangeFactory.unitPropertyChange(
                    germanUnits(1, data).get(0),
                    territory("5 Sea Zone", data).getUnits().iterator().next(),
                    Unit.PropertyName.TRANSPORTED_BY)),
        Named.of(
            "new unit has moved",
            data -> {
              final List<Unit> units = newInfantry(data);
              return new CompositeChange(
                  ChangeFactory.addUnits(germany(data), units),
                  ChangeFactory.unitPropertyChange(
                      units.get(1), BigDecimal.ONE, Unit.PropertyName.ALREADY_MOVED));
            }),
        Named.of(
            "territory gets another owner",
            data -> ChangeFactory.changeOwner(germany(data), russians(data))),
        Named.of(
            "player pays",
            data ->
                ChangeFactory.changeResourcesChange(
                    germans(data), data.getResourceList().getResourceOrThrow("PUs"), -7)),
        Named.of(
            "another person plays",
            data -> ChangeFactory.changePlayerWhoAmIChange(germans(data), "Human:Alice")),
        Named.of(
            "player gets a production frontier",
            data ->
                ChangeFactory.changeProductionFrontier(
                    germans(data),
                    data.getProductionFrontierList()
                        .getProductionFrontier("productionIndustrialTechnology"))),
        Named.of(
            "frontier gets a rule",
            data ->
                ChangeFactory.addProductionRule(
                    data.getProductionRuleList()
                        .getProductionRule("buyInfantryIndustrialTechnology"),
                    production(data))),
        Named.of(
            "frontier loses a rule",
            data ->
                ChangeFactory.removeProductionRule(
                    production(data).getRules().get(1), production(data))),
        Named.of(
            "player loses an available tech",
            data ->
                ChangeFactory.removeAvailableTech(
                    techs(data), techs(data).getTechs().get(0), germans(data))),
        Named.of(
            "players make peace",
            data ->
                ChangeFactory.relationshipChange(
                    germans(data),
                    russians(data),
                    data.getRelationshipTypeList().getDefaultWarRelationship(),
                    data.getRelationshipTypeList().getDefaultAlliedRelationship())),
        Named.of(
            "unit type gets another number",
            data ->
                ChangeFactory.attachmentPropertyChange(
                    infantry(data).getUnitAttachment(), 3, "movement")),
        Named.of(
            "player researches a tech",
            data ->
                ChangeFactory.attachmentPropertyChange(
                    germans(data).getTechAttachment(), true, "heavyBomber")),
        Named.of(
            "player gets a tech of the map",
            data ->
                ChangeFactory.genericTechChange(
                    germans(data).getTechAttachment(), true, "techOfTheMap")),
        Named.of(
            "battle is recorded",
            data -> {
              final BattleRecords records = new BattleRecords();
              records.addBattle(
                  germans(data), UUID.randomUUID(), germany(data), BattleType.BOMBING_RAID);
              return ChangeFactory.addBattleRecords(records, data);
            }));
  }

  /** A forgotten part of the game shows as a difference that is left. */
  @ParameterizedTest
  @MethodSource("changes")
  void gameIsTheSameAfterTheDifference(final Function<GameData, Change> makeChange) {
    Stream.of(from, to)
        .forEach(data -> germans(data).getTechAttachment().setGenericTech("techOfTheMap", false));
    to.performChange(makeChange.apply(to));
    assertThat(findDifferences()).as("the change has an effect").isNotEmpty();

    from.performChange(findAndRead());

    assertThat(findDifferences()).isEmpty();
  }

  /** Not one of the samples, as every player on this map starts with all techs. */
  @Test
  void availableTechIsAdded() {
    from.performChange(
        ChangeFactory.removeAvailableTech(
            techs(from), techs(from).getTechs().getLast(), germans(from)));

    from.performChange(findAndRead());

    assertThat(findDifferences()).isEmpty();
  }

  private List<String> findDifferences() {
    return ObjectGraphDiff.between(
        to,
        from,
        "GameData.gameHistory",
        // has dead units too, see unitThatIsNowhereIsKnownAfterwards
        "GameData.unitsList",
        // only for exporting a new game
        "GameData.attachmentOrderAndValues",
        // filled on first use
        "ProductionFrontier.cachedRules");
  }

  /** Returns the difference for the other game, as reading a save does. */
  private Change findAndRead() {
    final JsonObject json =
        ChangeSavers.write(GameDifference.between(from, to), new GameRefResolver(to));
    return ChangeSavers.read(
        JsonParser.parseString(json.toString()).getAsJsonObject(), new GameRefResolver(from));
  }

  @Test
  void equalGamesHaveNoDifference() {
    assertThat(GameDifference.between(from, to).getChanges()).isEmpty();
  }

  @Test
  void unitsOfAnotherGameOnTheMapAreReplaced() {
    final GameData otherGame = TestMapGameData.REVISED.getGameData();
    assertThat(List.copyOf(germany(otherGame).getUnits()))
        .doesNotContainAnyElementsOf(germany(to).getUnits());

    otherGame.performChange(
        ChangeSavers.read(
            ChangeSavers.write(GameDifference.between(otherGame, to), new GameRefResolver(to)),
            new GameRefResolver(otherGame)));

    for (final Territory territory : to.getMap().getTerritories()) {
      assertThat(List.copyOf(territory(territory.getName(), otherGame).getUnits()))
          .as(territory.getName())
          .isEqualTo(List.copyOf(territory.getUnits()));
    }
  }

  @Test
  void unitsAreInTheSameOrderAfterwards() {
    final List<Unit> first = germanUnits(1, to);
    to.performChange(ChangeFactory.removeUnits(germany(to), first));
    to.performChange(ChangeFactory.addUnits(germany(to), first));

    from.performChange(findAndRead());

    assertThat(List.copyOf(germany(from).getUnits()))
        .isEqualTo(List.copyOf(germany(to).getUnits()))
        .last()
        .isEqualTo(first.get(0));
  }

  /** Undoing a change puts a rule at the end, and the player sees them in this order. */
  @Test
  void rulesAreInTheSameOrderAfterwards() {
    final ProductionRule first = production(to).getRules().get(0);
    to.performChange(ChangeFactory.removeProductionRule(first, production(to)));
    to.performChange(ChangeFactory.addProductionRule(first, production(to)));

    from.performChange(findAndRead());

    assertThat(production(from).getRules())
        .isEqualTo(production(to).getRules())
        .last()
        .isEqualTo(first);
  }

  /** The state of a delegate can mention a dead unit. */
  @Test
  void unitThatIsNowhereIsKnownAfterwards() {
    final Unit dead = infantry(to).create(germans(to));
    dead.setHits(1);

    from.performChange(findAndRead());

    assertThat(from.getUnits().get(dead.getId())).isEqualTo(dead);
    assertThat(from.getUnits().get(dead.getId()).getHits()).isEqualTo(1);
    assertThat(places(from)).noneMatch(territory -> territory.getUnits().contains(dead));
  }

  /** The history view undoes the difference to show the game before it. */
  @Test
  void undoingTheDifferenceDoesNotPlaceUnitThatIsNowhere() {
    final Unit dead = infantry(to).create(germans(to));
    final Change difference = findAndRead();
    from.performChange(difference);

    from.performChange(difference.invert());

    assertThat(places(from)).noneMatch(territory -> territory.getUnits().contains(dead));
  }

  private static List<Territory> places(final GameData data) {
    return data.getMap().getTerritories();
  }

  @Test
  void gameWithAnotherTerritoryIsRefused() {
    final GameData otherMap = TestMapGameData.LHTR.getGameData();

    assertThatThrownBy(() -> GameDifference.between(TestMapGameData.TEST.getGameData(), otherMap))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void gameWithAnotherAttachmentIsRefused() {
    infantry(to).addAttachment("other", infantry(to).getUnitAttachment());

    assertThatThrownBy(() -> GameDifference.between(from, to))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage(
            "UnitType{name=infantry} has other attachments: [unitAttachment], %s",
            infantry(to).getAttachments().keySet());
  }

  private static GameData copy(final GameData data) {
    return GameDataUtils.cloneGameData(data, GameDataManager.Options.builder().build())
        .orElseThrow();
  }

  private static Territory territory(final String name, final GameData data) {
    return data.getMap().getTerritoryOrThrow(name);
  }

  private static Territory germany(final GameData data) {
    return territory("Germany", data);
  }

  private static GamePlayer germans(final GameData data) {
    return data.getPlayerList().getPlayerId("Germans");
  }

  private static GamePlayer russians(final GameData data) {
    return data.getPlayerList().getPlayerId("Russians");
  }

  private static UnitType infantry(final GameData data) {
    return data.getUnitTypeList().getUnitTypeOrThrow("infantry");
  }

  private static List<Unit> newInfantry(final GameData data) {
    return infantry(data).create(3, germans(data));
  }

  private static List<Unit> germanUnits(final int count, final GameData data) {
    return List.copyOf(germany(data).getUnits()).subList(0, count);
  }

  private static ProductionFrontier production(final GameData data) {
    return data.getProductionFrontierList().getProductionFrontier("production");
  }

  private static TechnologyFrontier techs(final GameData data) {
    return germans(data).getTechnologyFrontierList().getFrontiers().get(0);
  }
}
