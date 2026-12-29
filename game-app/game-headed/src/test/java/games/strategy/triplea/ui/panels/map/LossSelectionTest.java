package games.strategy.triplea.ui.panels.map;

import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.british;
import static games.strategy.triplea.delegate.GameDataTestUtil.fighter;
import static games.strategy.triplea.delegate.GameDataTestUtil.infantry;
import static games.strategy.triplea.delegate.GameDataTestUtil.transport;
import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.data.CasualtyDetails;
import games.strategy.triplea.delegate.data.CasualtyList;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class LossSelectionTest {
  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final GamePlayer british = british(gameData);
  private final List<Unit> battleships = battleship(gameData).create(2, british);
  private final List<Unit> fighters = fighter(gameData).create(2, british);

  @Test
  void startsWithTheLossesThatTheGameSuggests() {
    final LossSelection losses =
        pick(3, List.of(fighters.get(0)), List.of(battleships.get(0), battleships.get(1)));

    assertThat(losses.isComplete()).isTrue();
    final CasualtyDetails casualties = losses.getCasualties();
    assertThat(casualties.getKilled()).containsExactly(fighters.get(0));
    assertThat(casualties.getDamaged()).containsExactlyInAnyOrderElementsOf(battleships);
    assertThat(casualties.getAutoCalculated()).isFalse();
  }

  @Test
  void aShipThatTakesTwoHitsHasARowForEach() {
    final LossSelection losses = pick(2, List.of(), List.of());

    assertThat(losses.getRows())
        .filteredOn(row -> row.category().getHitPoints() == 2)
        .extracting(LossSelection.Row::kills)
        .containsExactly(false, true);
  }

  @Test
  void aSingleHitCannotSinkAHealthyBattleship() {
    final LossSelection losses = pick(1, List.of(), List.of());

    assertThat(losses.getRows()).extracting(LossSelection.Row::hit).containsOnly(0);
    losses.pickMore(rowOf(losses, battleships));
    assertThat(losses.getCasualties().getKilled()).isEmpty();
    assertThat(losses.getCasualties().getDamaged()).hasSize(1);
  }

  @Test
  void onlyADamagedShipCanTakeTheSecondHit() {
    final LossSelection losses = pick(3, List.of(), List.of());
    final int healthy = rowOf(losses, battleships);
    final int damaged = healthy + 1;
    assertThat(losses.canPickMore(damaged)).isFalse();

    losses.pickMore(healthy);
    losses.pickMore(damaged);
    assertThat(losses.getCasualties().getKilled())
        .isEqualTo(losses.getCasualties().getDamaged())
        .hasSize(1);
    assertThat(losses.canPickMore(damaged)).isFalse();

    losses.pickLess(healthy);
    assertThat(losses.getHitsPicked()).isZero();
  }

  @Test
  void aShipDamagedEarlierSinksWithOneHit() {
    battleships.get(0).setHits(1);
    final LossSelection losses = pick(1, List.of(battleships.get(0)), List.of());

    assertThat(losses.getCasualties().getKilled()).containsExactly(battleships.get(0));
    assertThat(losses.getCasualties().getDamaged()).isEmpty();
  }

  @Test
  void noMoreThanTheHitsCanBePicked() {
    final LossSelection losses = pick(1, List.of(fighters.get(0)), List.of());
    final int row = rowOf(losses, fighters);
    assertThat(losses.canPickMore(row)).isFalse();

    losses.pickLess(row);
    losses.pickLess(row);
    assertThat(losses.isComplete()).isFalse();
    assertThat(losses.canPickMore(row)).isTrue();
  }

  @Test
  void theCargoOfATransportIsLostWithIt() {
    final List<Unit> transports = transport(gameData).create(2, british);
    final List<Unit> cargo = infantry(gameData).create(1, british);
    final Map<Unit, Collection<Unit>> dependents =
        Map.of(transports.get(0), cargo, transports.get(1), List.of());
    final LossSelection losses =
        new LossSelection(
            transports,
            dependents,
            1,
            british,
            new CasualtyList(List.of(transports.get(0)), List.of()),
            true);

    assertThat(losses.getRows()).as("loaded and empty transports").hasSize(2);
    assertThat(losses.getKilledWithCargo())
        .containsExactlyInAnyOrder(transports.get(0), cargo.get(0));
    assertThat(losses.getCasualties().getKilled()).containsExactly(transports.get(0));
  }

  private LossSelection pick(
      final int hits, final List<Unit> suggestedKilled, final List<Unit> suggestedDamaged) {
    return new LossSelection(
        Stream.concat(battleships.stream(), fighters.stream()).toList(),
        Map.of(),
        hits,
        british,
        new CasualtyList(suggestedKilled, suggestedDamaged),
        true);
  }

  private static int rowOf(final LossSelection losses, final List<Unit> units) {
    for (int row = 0; row < losses.getRows().size(); row++) {
      if (losses.getRows().get(row).category().getUnits().contains(units.get(0))) {
        return row;
      }
    }
    throw new AssertionError("no row");
  }

  @Test
  void otherLossesAreSuggestedUntilThePlayerPicksSome() {
    final LossSelection losses = pick(1, List.of(fighters.get(0)), List.of());
    losses.suggestKilled(killed -> List.of(fighters.get(1)));
    assertThat(losses.getCasualties().getKilled()).hasSize(1);

    losses.pickLess(rowOf(losses, fighters));
    losses.suggestKilled(killed -> List.of(fighters.get(1)));

    assertThat(losses.getHitsPicked()).isZero();
  }
}
