package games.strategy.engine.data;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

/** A delegate creates units while messages that name others are handled on other threads. */
class UnitsListTest {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final Unit known = infantry(gameData).createTemp(1, germans(gameData)).get(0);
  private final List<Unit> others = infantry(gameData).createTemp(200_000, germans(gameData));
  private final UnitsList units = new UnitsList();

  @Test
  void findsKnownUnitWhileOthersAreAdded() {
    units.put(known);
    int misses = 0;

    final var adding = CompletableFuture.runAsync(() -> others.forEach(units::put));
    while (!adding.isDone()) {
      if (units.get(known.getId()) == null) {
        misses++;
      }
    }

    assertThat(misses).isZero();
  }

  @Test
  void listsKnownUnitWhileOthersAreAdded() {
    units.put(known);
    int misses = 0;

    final var adding = CompletableFuture.runAsync(() -> others.forEach(units::put));
    while (!adding.isDone()) {
      if (units.getUnits().stream().noneMatch(known::equals)) {
        misses++;
      }
    }

    assertThat(misses).isZero();
  }
}
