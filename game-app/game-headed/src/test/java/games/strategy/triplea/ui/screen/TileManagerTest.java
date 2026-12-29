package games.strategy.triplea.ui.screen;

import static games.strategy.triplea.delegate.GameDataTestUtil.addTo;
import static games.strategy.triplea.delegate.GameDataTestUtil.americans;
import static games.strategy.triplea.delegate.GameDataTestUtil.battleship;
import static games.strategy.triplea.delegate.GameDataTestUtil.territory;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.description;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.image.UnitImageFactory;
import games.strategy.triplea.ui.UiContext;
import games.strategy.triplea.ui.mapdata.MapData;
import games.strategy.triplea.xml.TestMapGameData;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TileManagerTest {
  @Nested
  class GetUnitRect {
    private static final int UNIT_SIZE = 48;
    private static final Point FIRST_PLACEMENT = new Point(100, 100);
    private static final Point SECOND_PLACEMENT = new Point(200, 100);

    private final GameData gameData = TestMapGameData.REVISED.getGameData();
    private final Territory seaZone = territory("1 Sea Zone", gameData);

    @Mock private UiContext uiContext;
    @Mock private MapData mapData;
    @Mock private UnitImageFactory unitImageFactory;

    private TileManager tileManager;

    @BeforeEach
    void setUp() {
      when(uiContext.getMapData()).thenReturn(mapData);
      when(uiContext.getUnitImageFactory()).thenReturn(unitImageFactory);
      when(uiContext.getShowUnits()).thenReturn(true);
      when(unitImageFactory.getUnitImageWidth()).thenReturn(UNIT_SIZE);
      when(unitImageFactory.getUnitImageHeight()).thenReturn(UNIT_SIZE);
      when(mapData.getMapDimensions()).thenReturn(new Dimension(1000, 1000));
      when(mapData.getBoundingRect(seaZone.getName())).thenReturn(new Rectangle(0, 0, 500, 500));
      when(mapData.shouldDrawUnit(anyString())).thenReturn(true);
      when(mapData.getPlacementPoints(seaZone))
          .thenReturn(List.of(FIRST_PLACEMENT, SECOND_PLACEMENT));
      tileManager = new TileManager(uiContext);
      seaZone.getUnitCollection().clear();
    }

    private void drawSeaZoneWith(final List<Unit> units) {
      addTo(seaZone, units);
      tileManager.updateTerritories(List.of(seaZone), gameData, mapData);
    }

    @Test
    void findsStackWhenOnlySomeOfItsUnitsAreSpecified() {
      final List<Unit> battleships = battleship(gameData).create(3, americans(gameData));
      drawSeaZoneWith(battleships);

      final Rectangle rect = tileManager.getUnitRect(battleships.subList(0, 1), gameData);

      assertThat(rect).isEqualTo(new Rectangle(FIRST_PLACEMENT, new Dimension(48, 48)));
      assertThat(tileManager.getUnitRects(seaZone)).containsExactly(rect);
    }

    @Test
    void tellsApartStacksThatDifferOnlyInAmountOfDamage() {
      final List<Unit> battleships = battleship(gameData).create(2, americans(gameData));
      final Unit lightlyDamaged = battleships.get(0);
      final Unit heavilyDamaged = battleships.get(1);
      lightlyDamaged.setHits(1);
      heavilyDamaged.setHits(2);
      drawSeaZoneWith(battleships);

      final Rectangle lightlyDamagedRect =
          tileManager.getUnitRect(List.of(lightlyDamaged), gameData);
      final Rectangle heavilyDamagedRect =
          tileManager.getUnitRect(List.of(heavilyDamaged), gameData);

      assertThat(lightlyDamagedRect.getLocation()).isEqualTo(FIRST_PLACEMENT);
      assertThat(heavilyDamagedRect.getLocation()).isEqualTo(SECOND_PLACEMENT);
    }

    @Test
    void findsNothingForUnitsThatAreNotDrawn() {
      drawSeaZoneWith(battleship(gameData).create(1, americans(gameData)));

      final List<Unit> undrawnUnits = battleship(gameData).create(1, americans(gameData));

      assertThat(tileManager.getUnitRect(undrawnUnits, gameData)).isNull();
    }

    @Test
    void lostUnitsAreNotDrawn() {
      final List<Unit> ships = battleship(gameData).create(2, americans(gameData));
      ships.get(0).setHits(1);
      drawSeaZoneWith(ships);
      assertThat(tileManager.getUnitRect(List.of(ships.get(0)), gameData)).isNotNull();

      assertThat(tileManager.setLostUnits(Map.of(seaZone, Set.of(ships.get(0)))))
          .containsExactly(seaZone);
      tileManager.updateTerritories(List.of(seaZone), gameData, mapData);

      assertThat(tileManager.getUnitRect(List.of(ships.get(0)), gameData)).isNull();
      assertThat(tileManager.getUnitRect(List.of(ships.get(1)), gameData)).isNotNull();
    }
  }

  @Nested
  class NewTerritoryImage {
    private final GameData gameData = TestMapGameData.REVISED.getGameData();
    private final Territory germany = territory("Germany", gameData);

    @Mock private UiContext uiContext;
    @Mock private MapData mapData;

    @Test
    void drawsTerritoryOnceWhenItSpansSeveralTiles() {
      final int side = 2 * TileManager.TILE_SIZE;
      when(uiContext.getMapData()).thenReturn(mapData);
      when(mapData.getMapDimensions()).thenReturn(new Dimension(side, side));
      when(mapData.getBoundingRect(germany.getName())).thenReturn(new Rectangle(0, 0, side, side));
      when(mapData.getBoundingRect(germany)).thenReturn(new Rectangle(0, 0, side, side));
      when(mapData.getPlayerColor("Germans")).thenReturn(Color.GRAY);
      final TileManager tileManager = new TileManager(uiContext);
      tileManager.createTiles(new Rectangle(0, 0, side, side));
      tileManager.updateTerritories(List.of(germany), gameData, mapData);

      tileManager.newTerritoryImage(germany, gameData, mapData);

      verify(mapData, description("the fill color is looked up once per drawing"))
          .getPlayerColor("Germans");
    }
  }

  @Test
  void onlyTerritoriesWithOtherEarlierUnitsAreDrawnAgain() {
    final GameData gameData = TestMapGameData.REVISED.getGameData();
    final Territory first = territory("1 Sea Zone", gameData);
    final Territory second = territory("2 Sea Zone", gameData);
    final Unit battleship = battleship(gameData).create(1, americans(gameData)).get(0);
    final TileManager tileManager = new TileManager(null);

    assertThat(tileManager.setEarlierUnits(Map.of(first, Map.of(battleship, 0))))
        .containsExactly(first);
    assertThat(tileManager.setEarlierUnits(Map.of(first, Map.of(battleship, 0)))).isEmpty();
    assertThat(tileManager.setEarlierUnits(Map.of(first, Map.of(battleship, 1), second, Map.of())))
        .containsExactlyInAnyOrder(first, second);
    assertThat(tileManager.setEarlierUnits(Map.of())).containsExactlyInAnyOrder(first, second);
  }
}
