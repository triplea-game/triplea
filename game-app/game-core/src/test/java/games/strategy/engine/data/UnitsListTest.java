package games.strategy.engine.data;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.triplea.xml.TestMapGameData;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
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

  @Test
  void canBeReadIfUnitsWereAddedWhileItWasWritten() throws Exception {
    others.subList(0, 100).forEach(units::put);
    final var bytes = new ByteArrayOutputStream();
    try (var out =
        new ObjectOutputStream(bytes) {
          {
            enableReplaceObject(true);
          }

          /** Writes only the ID of a unit, since the unit itself brings its whole game along. */
          @Override
          protected Object replaceObject(final Object object) {
            if (object instanceof Unit unit) {
              others.subList(100, 1000).forEach(units::put);
              return unit.getId();
            }
            return object;
          }
        }) {
      out.writeObject(units);
    }

    try (var in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
      assertThat(((UnitsList) in.readObject()).getUnits()).hasSize(100);
    }
  }
}
