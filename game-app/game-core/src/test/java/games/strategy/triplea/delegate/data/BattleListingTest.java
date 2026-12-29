package games.strategy.triplea.delegate.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.battle.IBattle;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BattleListingTest {
  @Test
  void tellsWhichShipsBombardAndWhatIsFoughtFirst() {
    final Unit ship = mock(Unit.class);
    final IBattle sea = battle(List.of());
    final IBattle landing = battle(List.of(ship));

    final BattleListing listing =
        new BattleListing(Set.of(sea, landing), b -> b == landing ? List.of(sea) : List.of());

    assertThat(listing.getBombardingUnits(landing.getTerritory())).containsExactly(ship);
    assertThat(listing.getBombardingUnits(sea.getTerritory())).isEmpty();
    assertThat(listing.getFoughtFirst(BattleType.NORMAL, landing.getTerritory()))
        .contains(sea.getTerritory());
    assertThat(listing.getFoughtFirst(BattleType.NORMAL, sea.getTerritory())).isEmpty();
  }

  private static IBattle battle(final List<Unit> bombarding) {
    final Territory territory = mock(Territory.class);
    final IBattle battle = mock(IBattle.class);
    when(battle.getTerritory()).thenReturn(territory);
    when(battle.getBattleType()).thenReturn(BattleType.NORMAL);
    when(battle.getBombardingUnits()).thenReturn(bombarding);
    return battle;
  }
}
