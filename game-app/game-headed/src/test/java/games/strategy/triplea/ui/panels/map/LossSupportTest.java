package games.strategy.triplea.ui.panels.map;

import static games.strategy.triplea.delegate.GameDataTestUtil.germans;
import static games.strategy.triplea.delegate.GameDataTestUtil.japanese;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.Sets;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.delegate.data.CasualtyList;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import games.strategy.triplea.ui.EngineStrengths;
import games.strategy.triplea.ui.panels.map.BattleCard.Strengths;
import games.strategy.triplea.ui.panels.map.BattleCard.Support;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class LossSupportTest extends AbstractClientSettingTestCase {
  private static final Support BOOSTED = new Support(1, false);
  private static final Support BOOSTING = new Support(0, true);

  private final GameData gameData = TestMapGameData.REVISED.getGameData();
  private final GamePlayer germans = germans(gameData);
  private final Strengths strengths =
      EngineStrengths.in(territory("Karelia S.S.R.", gameData), gameData);
  private final List<Unit> artillery = create("artillery", 10);
  private final List<Unit> infantry = create("infantry", 5);

  @Test
  void spareUnitsAreApartFromThoseThatBoostOthers() {
    final LossSelection losses = select(Side.OFFENSE, artillery, infantry);

    assertThat(support(losses, artillery)).isEqualTo(Map.of(Support.NONE, 5, BOOSTING, 5));
    assertThat(support(losses, infantry)).isEqualTo(Map.of(BOOSTED, 5));
  }

  @Test
  void aBoostIsLostOnlyOnceTheSparesAreGone() {
    final LossSelection losses = select(Side.OFFENSE, artillery, infantry);
    final int row = rowOf(losses, artillery);

    for (int picked = 1; picked <= 10; picked++) {
      losses.pickMore(row);
      assertThat(losses.getSupport(row).boostLost())
          .as("with %s picked", picked)
          .isEqualTo(Math.max(0, picked - 5));
    }
    assertThat(support(losses, artillery))
        .as("doesn't change with the picks of the same row")
        .isEqualTo(Map.of(Support.NONE, 5, BOOSTING, 5));
    assertThat(support(losses, infantry)).isEmpty();
  }

  @Test
  void picksInAnotherRowMoveTheCrossover() {
    final LossSelection losses = select(Side.OFFENSE, artillery, infantry);
    final int row = rowOf(losses, artillery);
    for (int i = 0; i < 6; i++) {
      losses.pickMore(row);
    }
    assertThat(losses.getSupport(row).boostLost()).isEqualTo(1);

    losses.pickMore(rowOf(losses, infantry));

    assertThat(losses.getSupport(row).boostLost()).isZero();
    assertThat(support(losses, artillery)).isEqualTo(Map.of(Support.NONE, 6, BOOSTING, 4));
  }

  @Test
  void ofTwoRowsThatCouldGiveTheSameBoostOneIsMarked() {
    final List<Unit> allied =
        gameData.getUnitTypeList().getUnitTypeOrThrow("artillery").create(1, japanese(gameData));
    final LossSelection losses =
        select(
            Side.OFFENSE,
            Stream.concat(artillery.stream().limit(1), allied.stream()).toList(),
            infantry.subList(0, 1));

    assertThat(List.of(support(losses, artillery), support(losses, allied)))
        .containsExactlyInAnyOrder(Map.of(BOOSTING, 1), Map.of());
    losses.pickMore(rowOf(losses, artillery));
    assertThat(losses.getSupport(rowOf(losses, artillery)).boostLost())
        .as("the other one takes over")
        .isZero();
    assertThat(support(losses, allied)).isEqualTo(Map.of(BOOSTING, 1));
  }

  @Test
  void onlySomeInfantryIsBoostedByFewArtillery() {
    final LossSelection losses = select(Side.OFFENSE, artillery.subList(0, 2), infantry);

    assertThat(support(losses, artillery)).isEqualTo(Map.of(BOOSTING, 2));
    assertThat(support(losses, infantry)).isEqualTo(Map.of(Support.NONE, 3, BOOSTED, 2));
  }

  @Test
  void nothingIsMarkedWhereUnitsDoNotHelpEachOther() {
    final LossSelection losses = select(Side.DEFENSE, artillery, infantry);

    assertThat(losses.isAnyBoosting(0)).isFalse();
    assertThat(support(losses, artillery)).isEmpty();
    assertThat(support(losses, infantry)).isEmpty();
  }

  @Test
  void theRoomForTheMarksDoesNotShrinkWhilePicking() {
    final LossSelection losses = select(Side.OFFENSE, artillery, infantry);
    final Map<Support, Integer> before = Map.copyOf(losses.getMostSupport(1));

    for (int i = 0; i < 5; i++) {
      losses.pickMore(rowOf(losses, infantry));
    }

    assertThat(losses.isAnyBoosting(0)).isTrue();
    assertThat(losses.getMostSupport(1)).containsAllEntriesOf(before);
  }

  @Test
  void hiddenBoostsAreBackOnceTheyAreShownAgain() {
    final LossSelection losses = select(Side.OFFENSE, artillery, infantry);
    final int row = rowOf(losses, artillery);
    for (int i = 0; i < 6; i++) {
      losses.pickMore(row);
    }

    ClientSetting.showBattleBoosts.setValue(false);
    assertThat(losses.isAnyBoosting(0)).isFalse();
    assertThat(losses.getSupport(row).bySupport()).isEmpty();
    assertThat(losses.getSupport(row).boostLost()).isZero();

    ClientSetting.showBattleBoosts.setValue(true);
    assertThat(losses.isAnyBoosting(0)).isTrue();
    assertThat(losses.getSupport(row).boostLost()).isEqualTo(1);
  }

  private LossSelection select(
      final Side side, final List<Unit> artillery, final List<Unit> infantry) {
    final Set<Unit> units = Set.copyOf(Sets.union(Set.copyOf(artillery), Set.copyOf(infantry)));
    final LossSelection losses =
        new LossSelection(
            Stream.concat(artillery.stream(), infantry.stream()).toList(),
            Map.of(),
            12,
            germans,
            new CasualtyList(),
            true);
    losses.setStrengthsWithout(
        killed -> strengths.of(side, Sets.difference(units, killed), List.of(), true));
    return losses;
  }

  private static Map<Support, Integer> support(final LossSelection losses, final List<Unit> units) {
    return losses.getSupport(rowOf(losses, units)).bySupport();
  }

  private static int rowOf(final LossSelection losses, final List<Unit> units) {
    for (int row = 0; row < losses.getRows().size(); row++) {
      if (losses.getRows().get(row).category().getUnits().contains(units.getFirst())) {
        return row;
      }
    }
    throw new AssertionError("no row");
  }

  private List<Unit> create(final String type, final int count) {
    return gameData.getUnitTypeList().getUnitTypeOrThrow(type).create(count, germans);
  }
}
