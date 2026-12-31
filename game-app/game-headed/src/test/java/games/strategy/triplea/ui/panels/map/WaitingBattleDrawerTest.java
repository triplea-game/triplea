package games.strategy.triplea.ui.panels.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.Territory;
import games.strategy.triplea.delegate.battle.BattleState.Side;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import org.junit.jupiter.api.Test;

class WaitingBattleDrawerTest extends AbstractClientSettingTestCase {
  private static final String LONG_NAME =
      "Alberta Saskatchewan Manitoba and Everything North of It";

  private final Graphics2D g =
      new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB).createGraphics();

  @Test
  void theCardGrowsWithTheNameOfTheTerritory() {
    assertThat(sizeOf("French Equatorial Africa", BattleType.NORMAL, null).width)
        .isGreaterThan(sizeOf("Ukraine", BattleType.NORMAL, null).width);
  }

  @Test
  void longNamesDoNotMakeTheCardWiderThanItsUnitsCan() {
    assertThat(sizeOf(LONG_NAME, BattleType.NORMAL, null).width).isLessThanOrEqualTo(250);
    assertThat(sizeOf("Ukraine", BattleType.NORMAL, LONG_NAME).width).isLessThanOrEqualTo(250);
  }

  @Test
  void aBombingRaidSaysThatItIsOne() {
    assertThat(sizeOf("Ukraine", BattleType.BOMBING_RAID, null).height)
        .isGreaterThan(sizeOf("Ukraine", BattleType.NORMAL, null).height);
  }

  @Test
  void aBattleThatOthersStartHasNoRoomForTheFightButton() {
    assertThat(
            sizeOf(WaitingBattle.startedElsewhere(territory("Ukraine"), List.of(), List.of()))
                .height)
        .isLessThan(sizeOf("Ukraine", BattleType.NORMAL, null).height);
  }

  @Test
  void theFightButtonStaysInPlaceWhenTheOddsAreKnown() {
    final AtomicReference<Consumer<Optional<BattleOddsCard>>> result = new AtomicReference<>();
    final WaitingBattle battle =
        new WaitingBattle(territory("Ukraine"), BattleType.NORMAL, null, List.of(), List.of())
            .withOdds(new OpeningOdds(result::set), Side.OFFENSE);
    battle.askForOdds();
    final Dimension calculating = sizeOf(battle);
    assertThat(calculating.height).isGreaterThan(sizeOf("Ukraine", BattleType.NORMAL, null).height);

    result
        .get()
        .accept(
            Optional.of(
                new BattleOddsCard(
                    battle.territory(),
                    0.62,
                    0.58,
                    new BattleOddsCard.Side(5, 2.5, 15, 10),
                    new BattleOddsCard.Side(4, 1, 12, 8),
                    -12.4,
                    false,
                    null,
                    Set.of())));

    assertThat(sizeOf(battle)).isEqualTo(calculating);
  }

  private Dimension sizeOf(
      final String name, final BattleType type, final @Nullable String foughtFirst) {
    return sizeOf(
        new WaitingBattle(
            territory(name),
            type,
            foughtFirst == null ? null : territory(foughtFirst),
            List.of(),
            List.of()));
  }

  private Dimension sizeOf(final WaitingBattle battle) {
    final BattleCardDrawer cardDrawer =
        new BattleCardDrawer(
            g,
            new BattleCardDrawer.Pictures(
                (value, dieType) -> null,
                (value, dieType) -> true,
                unit -> null,
                player -> null,
                (unitType, owner, count) -> ""),
            6,
            new Dimension(1000, 800),
            0,
            (question, button) -> {},
            (card, button) -> {});
    return new WaitingBattleDrawer(g, cardDrawer).sizeOf(battle);
  }

  private static Territory territory(final String name) {
    final Territory territory = mock(Territory.class);
    when(territory.getName()).thenReturn(name);
    return territory;
  }
}
