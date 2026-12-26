package games.strategy.engine.data.changefactory;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitHolderType;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AddUnitsTest {
  private final GameData data = TestMapGameData.REVISED.getGameData();
  private final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
  private final GamePlayer russians = data.getPlayerList().getPlayerId("Russians");
  private final Territory germany = data.getMap().getTerritoryOrNull("Germany");

  @Test
  void unitsAreAddedInTheirOwnOrderWhateverTheOrderOfTheirOwners() {
    final List<Unit> units =
        data.getUnitTypeList().getUnitTypeOrThrow("infantry").create(3, germans);
    final Map<UUID, String> owners = new LinkedHashMap<>();
    owners.put(units.get(2).getId(), "Germans");
    owners.put(units.get(0).getId(), "Germans");
    owners.put(units.get(1).getId(), "Germans");
    final int before = germany.getUnits().size();

    data.performChange(new AddUnits("Germany", UnitHolderType.TERRITORY, units, owners));

    final List<Unit> unitsInGermany = List.copyOf(germany.getUnits());
    assertThat(unitsInGermany.subList(before, unitsInGermany.size())).isEqualTo(units);
  }

  @Test
  void unitsGetTheOwnerThatTheyHadWhenTheChangeWasMade() {
    final Unit unit = data.getUnitTypeList().getUnitTypeOrThrow("infantry").create(germans);
    final AddUnits change =
        new AddUnits(
            "Germany",
            UnitHolderType.TERRITORY,
            List.of(unit),
            AddUnits.buildUnitOwnerMap(List.of(unit)));
    unit.setOwner(russians);

    data.performChange(change);

    assertThat(unit.getOwner()).isEqualTo(germans);
  }
}
