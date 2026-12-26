package games.strategy.engine.data.changefactory;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.Streams;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.BombingUnitDamageChange;
import games.strategy.engine.data.Change;
import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitHitsChange;
import games.strategy.engine.data.UnitHolderType;
import games.strategy.engine.data.serializer.GameRefResolver;
import games.strategy.engine.history.HistoryNode;
import games.strategy.engine.history.HistoryRecords;
import games.strategy.engine.history.HistoryWriter;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.triplea.java.collections.IntegerMap;

/** Changes that only older releases made, and that only saves of those still have. */
class OldChangesTest {
  private final GameData data = TestMapGameData.REVISED.getGameData();
  private final Territory germany = data.getMap().getTerritoryOrNull("Germany");
  private final Unit unit = germany.getUnits().iterator().next();

  @Test
  void addedUnitsBelongToTheirPresentOwner() {
    final Change old =
        new AddUnits("Germany", UnitHolderType.TERRITORY, List.of(unit), /* unitOwnerMap= */ null);

    assertIsNow(
        old,
        "{'change':'addUnits','territory':'Germany',"
            + "'units':[{'id':'UNIT','type':'"
            + unit.getType().getName()
            + "','owner':'Germans'}]}");
  }

  @Test
  void removedUnitsBelongToTheirPresentOwner() {
    final Change old =
        new RemoveUnits(
            "Germany", UnitHolderType.TERRITORY, List.of(unit), /* unitOwnerMap= */ null);

    assertIsNow(
        old,
        "{'change':'removeUnits','territory':'Germany',"
            + "'units':[{'id':'UNIT','type':'"
            + unit.getType().getName()
            + "','owner':'Germans'}]}");
  }

  @Test
  void hitsReplaceThoseBeforeTheChange() {
    unit.setHits(1);
    final Change old = new UnitHitsChange(new IntegerMap<>(Map.of(unit, 3)), List.of(germany));

    assertIsNow(
        old,
        "{'change':'unitHits','newDamage':{'UNIT':3},'oldDamage':{'UNIT':1},"
            + "'territories':['Germany']}");
  }

  @Test
  void bombingDamageReplacesThatBeforeTheChange() {
    unit.setUnitDamage(1);
    final Change old = new BombingUnitDamageChange(new IntegerMap<>(Map.of(unit, 3)));

    assertIsNow(
        old,
        "{'change':'unitBombingDamage','newDamage':{'UNIT':3},'oldDamage':{'UNIT':1},"
            + "'territories':['Germany']}");
  }

  /** The history of a game in which Germany gets a unit, which the Russians capture and remove. */
  @Test
  void unitsInHistoryBelongToTheirOwnerOfThatTime() {
    final Unit captured = unit.getType().create(1, unit.getOwner()).get(0);
    final GamePlayer russians = data.getPlayerList().getPlayerId("Russians");
    final HistoryWriter history = data.getHistory().getHistoryWriter();
    history.startNextRound(1);
    history.startEvent("Germany gets a unit");
    play(new AddUnits("Germany", UnitHolderType.TERRITORY, List.of(captured), null), history);
    history.startEvent("the Russians capture and remove it");
    play(
        new CompositeChange(
            ChangeFactory.changeOwner(List.of(captured), russians, germany),
            new RemoveUnits("Germany", UnitHolderType.TERRITORY, List.of(captured), null)),
        history);

    data.setHistory(data.getHistory().modernize());

    final List<JsonObject> changes =
        Streams.stream(new HistoryRecords(new GameRefResolver(data)).writeAll())
            .filter(record -> record.has("change"))
            .toList();
    assertThat(ownerIn(changes.get(0))).isEqualTo("Germans");
    assertThat(ownerIn(changes.get(1).getAsJsonArray("changes").get(1).getAsJsonObject()))
        .isEqualTo("Russians");
  }

  /** Undoing a change of owner fails if the unit has another owner than the change gave it. */
  @Test
  void unitThatChangedItsOwnerWithoutRecordHasThatOwnerInHistory() {
    final GamePlayer russians = data.getPlayerList().getPlayerId("Russians");
    final HistoryWriter history = data.getHistory().getHistoryWriter();
    history.startNextRound(1);
    history.startEvent("the Russians capture Germany");
    play(ChangeFactory.changeOwner(List.of(unit), russians, germany), history);
    unit.setOwner(data.getPlayerList().getPlayerId("Germans"));

    data.setHistory(data.getHistory().modernize());

    assertThat(unit.getOwner().getName()).isEqualTo("Germans");
    data.getHistory().enableSeeking(null);
    data.getHistory().gotoNode((HistoryNode) data.getHistory().getRoot());
    assertThat(unit.getOwner().getName()).isEqualTo("Germans");
  }

  /** As in a move that can be undone. */
  @Test
  void everyPartOfCompositeChangeIsReplaced() {
    final Change old =
        new CompositeChange(
            new RemoveUnits("Germany", UnitHolderType.TERRITORY, List.of(unit), null),
            new AddUnits("Germany", UnitHolderType.TERRITORY, List.of(unit), null));

    final JsonObject json = ChangeSavers.write(old.modernize(data), new GameRefResolver(data));

    assertThat(json.getAsJsonArray("changes"))
        .extracting(change -> ownerIn(change.getAsJsonObject()))
        .containsExactly("Germans", "Germans");
  }

  private void play(final Change change, final HistoryWriter history) {
    data.performChange(change);
    history.addChange(change);
  }

  private static String ownerIn(final JsonObject change) {
    return change.getAsJsonArray("units").get(0).getAsJsonObject().get("owner").getAsString();
  }

  private void assertIsNow(final Change old, final String json) {
    assertThat(ChangeSavers.write(old.modernize(data), new GameRefResolver(data)))
        .isEqualTo(
            JsonParser.parseString(
                json.replace('\'', '"').replace("UNIT", unit.getId().toString())));
  }
}
