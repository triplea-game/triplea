package games.strategy.triplea.planner;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.GameDataTestUtil;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class UnitPickerTest {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final List<Unit> stack =
      GameDataTestUtil.infantry(gameData).create(3, GameDataTestUtil.germans(gameData));

  @Test
  void unitsWithoutAPlanAreAddedFirst() {
    final Set<Unit> picked =
        UnitPicker.pickMore(
            List.of(stack.get(1)), stack, Set.of(stack.get(0).getId(), stack.get(1).getId()), 1);

    assertThat(picked).containsExactly(stack.get(1), stack.get(2));
  }

  @Test
  void picksNoMoreThanThereAre() {
    assertThat(UnitPicker.pickMore(List.of(), stack, Set.of(), 10)).hasSize(3);
  }
}
