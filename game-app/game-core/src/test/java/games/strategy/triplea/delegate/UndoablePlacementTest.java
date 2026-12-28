package games.strategy.triplea.delegate;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.CompositeChange;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.UnitType;
import java.io.ByteArrayInputStream;
import java.io.ObjectInputStream;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

final class UndoablePlacementTest {
  private static final String UNIT_TYPE_NAME = "infantry";

  private final GameData gameData = new GameData();
  private final Territory placeTerritory = new Territory("placeTerritory", gameData);

  private UndoablePlacement newUndoablePlacement(
      final Territory producerTerritory, final Territory placeTerritory) {
    return new UndoablePlacement(
        new CompositeChange(),
        producerTerritory,
        placeTerritory,
        List.of(new Unit(new UnitType(UNIT_TYPE_NAME, gameData), null, gameData)));
  }

  /** Placements in saves from before version 2.7.15528 have no dependencies or dependents. */
  @Nested
  final class PlacementFromAnOlderSaveTest {
    private static final String SERIALIZED_PLACEMENT =
        "rO0ABXNyADFnYW1lcy5zdHJhdGVneS50cmlwbGVhLmRlbGVnYXRlLlVuZG9hYmxlUGxhY2VtZW5060YP/SAW"
            + "y1UCAAJMAA5wbGFjZVRlcnJpdG9yeXQAJkxnYW1lcy9zdHJhdGVneS9lbmdpbmUvZGF0YS9UZXJyaXRvcnk7"
            + "TAARcHJvZHVjZXJUZXJyaXRvcnlxAH4AAXhyADRnYW1lcy5zdHJhdGVneS50cmlwbGVhLmRlbGVnYXRlLkFi"
            + "c3RyYWN0VW5kb2FibGVNb3Zl1BRBzfXUpVMCAANJAAVpbmRleEwABmNoYW5nZXQALExnYW1lcy9zdHJhdGVn"
            + "eS9lbmdpbmUvZGF0YS9Db21wb3NpdGVDaGFuZ2U7TAAFdW5pdHN0ABZMamF2YS91dGlsL0NvbGxlY3Rpb247"
            + "eHAAAAAAc3IAKmdhbWVzLnN0cmF0ZWd5LmVuZ2luZS5kYXRhLkNvbXBvc2l0ZUNoYW5nZXElJKGRQKjeAgAB"
            + "TAAHY2hhbmdlc3QAEExqYXZhL3V0aWwvTGlzdDt4cgAhZ2FtZXMuc3RyYXRlZ3kuZW5naW5lLmRhdGEuQ2hh"
            + "bmdlssqFWa9KyqICAAB4cHNyABNqYXZhLnV0aWwuQXJyYXlMaXN0eIHSHZnHYZ0DAAFJAARzaXpleHAAAAAA"
            + "dwQAAAAAeHNyABFqYXZhLnV0aWwuQ29sbFNlcleOq7Y6G6gRAwABSQADdGFneHAAAAABdwQAAAAAeHBw";

    private UndoablePlacement readPlacement() throws Exception {
      final byte[] bytes = Base64.getDecoder().decode(SERIALIZED_PLACEMENT);
      try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
        return (UndoablePlacement) input.readObject();
      }
    }

    @Test
    void canBeUndone() throws Exception {
      final UndoablePlacement placement = readPlacement();

      assertThat(placement.getCanUndo()).isTrue();
      assertThat(placement.getDependencies()).isEmpty();
    }

    @Test
    void cannotBeUndoneBeforeAPlacementThatDependsOnIt() throws Exception {
      final UndoablePlacement placement = readPlacement();

      placement.addDependent(newUndoablePlacement(placeTerritory, placeTerritory));

      assertThat(placement.getCanUndo()).isFalse();
    }
  }

  @Nested
  final class GetMoveLabelTest {
    @Test
    void shouldUsePlaceTerritoryWhenPlaceTerritoryEqualsProducerTerritory() {
      final Territory producerTerritory = new Territory(placeTerritory.getName(), gameData);
      final UndoablePlacement undoablePlacement =
          newUndoablePlacement(producerTerritory, placeTerritory);

      assertThat(undoablePlacement.getMoveLabel()).isEqualTo(placeTerritory.getName());
    }

    @Test
    void shouldUsePlaceTerritoryAndProducerTerritoryWhenPlaceTerritoryNotEqualsProducerTerritory() {
      final Territory producerTerritory = new Territory("producerTerritory", gameData);
      final UndoablePlacement undoablePlacement =
          newUndoablePlacement(producerTerritory, placeTerritory);

      assertThat(undoablePlacement.getMoveLabel())
          .isEqualTo(producerTerritory.getName() + " -> " + placeTerritory.getName());
    }
  }

  @Nested
  final class ToStringTest {
    @Test
    void shouldUsePlaceTerritoryWhenPlaceTerritoryEqualsProducerTerritory() {
      final Territory producerTerritory = new Territory(placeTerritory.getName(), gameData);
      final UndoablePlacement undoablePlacement =
          newUndoablePlacement(producerTerritory, placeTerritory);

      assertThat(undoablePlacement.toString())
          .isEqualTo(placeTerritory.getName() + ": 1 " + UNIT_TYPE_NAME);
    }

    @Test
    void shouldUsePlaceTerritoryAndProducerTerritoryWhenPlaceTerritoryNotEqualsProducerTerritory() {
      final Territory producerTerritory = new Territory("producerTerritory", gameData);
      final UndoablePlacement undoablePlacement =
          newUndoablePlacement(producerTerritory, placeTerritory);

      assertThat(undoablePlacement.toString())
          .isEqualTo(
              producerTerritory.getName()
                  + " produces in "
                  + placeTerritory.getName()
                  + ": 1 "
                  + UNIT_TYPE_NAME);
    }
  }
}
