package games.strategy.triplea.ui.unit.scroller;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Dimension;
import java.awt.Point;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class AvatarCoordinateCalculatorTest {

  @Nested
  class OutputCardinalityMatchesUnitCount {

    @RepeatedTest(250)
    @DisplayName("Verify output count always matches the number of units we are rendering")
    void calculatedPointCountMatchesNumberOfUnitsToDraw() {
      final int unitCount = (int) (Math.random() * 100);

      final AvatarCoordinateCalculator input =
          AvatarCoordinateCalculator.builder()
              .renderingHeight((int) (Math.random() * 100) + 20)
              .renderingWidth((int) (Math.random() * 100) + 20)
              .unitImageSizes(
                  Collections.nCopies(
                      unitCount,
                      new Dimension((int) (Math.random() * 5) + 5, (int) (Math.random() * 5) + 5)))
              .build();

      final List<Point> points = input.computeDrawCoordinates();

      assertThat(points)
          .as(
              "Input: %s, with %s units, should have computed as many points as there are units",
              input, unitCount)
          .hasSize(unitCount);
    }
  }

  @Nested
  class XCoordinateCalculation {
    @Test
    @DisplayName("100x100 grid - Single unit is rendered in middle")
    void singleDrawUnitCoordinates0() {
      final List<Point> points =
          AvatarCoordinateCalculator.builder()
              .renderingHeight(100)
              .renderingWidth(100)
              .unitImageSizes(Collections.nCopies(1, new Dimension(20, 20)))
              .build()
              .computeDrawCoordinates();

      final int midpoint = 100 / 2;
      final int halfImageWidth = 20 / 2;
      assertThat(points.get(0).x).isEqualTo(midpoint - halfImageWidth);
    }

    @Test
    @DisplayName("30x30 grid - Single unit is rendered in middle")
    void singleDrawUnitCoordinates1() {
      final List<Point> points =
          AvatarCoordinateCalculator.builder()
              .renderingHeight(30)
              .renderingWidth(30)
              .unitImageSizes(Collections.nCopies(1, new Dimension(10, 10)))
              .build()
              .computeDrawCoordinates();

      final int midpoint = 30 / 2;
      final int halfImageWidth = 10 / 2;
      assertThat(points.get(0).x).isEqualTo(midpoint - halfImageWidth);
    }

    @Test
    @DisplayName("100x100 grid - 2 units rendered")
    void drawUnits2() {
      final List<Point> points =
          AvatarCoordinateCalculator.builder()
              .renderingHeight(100)
              .renderingWidth(100)
              .unitImageSizes(Collections.nCopies(2, new Dimension(10, 10)))
              .build()
              .computeDrawCoordinates();

      final int spacing = 100 / 3;
      final int halfImageWidth = (10 / 2);

      assertThat(points.get(0).x).isEqualTo(spacing - halfImageWidth);
      assertThat(points.get(1).x).isEqualTo((2 * spacing) - halfImageWidth);
    }

    @Test
    @DisplayName("100x100 grid - 4 units rendered")
    void drawUnits4() {
      final List<Point> points =
          AvatarCoordinateCalculator.builder()
              .renderingHeight(100)
              .renderingWidth(100)
              .unitImageSizes(Collections.nCopies(4, new Dimension(10, 10)))
              .build()
              .computeDrawCoordinates();

      final int spacing = 100 / 5;
      final int halfImageWidth = (10 / 2);

      assertThat(points.get(0).x).isEqualTo(spacing - halfImageWidth);
      assertThat(points.get(1).x).isEqualTo((2 * spacing) - halfImageWidth);
      assertThat(points.get(2).x).isEqualTo((3 * spacing) - halfImageWidth);
      assertThat(points.get(3).x).isEqualTo((4 * spacing) - halfImageWidth);
    }

    @Test
    @DisplayName("100x100 grid - 5 units rendered")
    void drawUnits5() {
      final List<Point> points =
          AvatarCoordinateCalculator.builder()
              .renderingHeight(100)
              .renderingWidth(100)
              .unitImageSizes(Collections.nCopies(5, new Dimension(10, 10)))
              .build()
              .computeDrawCoordinates();

      final int spacing = 100 / 6;
      final int halfImageWidth = (10 / 2);

      assertThat(points.get(0).x).isEqualTo(spacing - halfImageWidth);
      assertThat(points.get(1).x).isEqualTo((2 * spacing) - halfImageWidth);
      assertThat(points.get(2).x).isEqualTo((3 * spacing) - halfImageWidth);
      assertThat(points.get(3).x).isEqualTo((4 * spacing) - halfImageWidth);
      assertThat(points.get(4).x).isEqualTo((5 * spacing) - halfImageWidth);
    }
  }

  @SuppressWarnings("unused")
  private static List<Arguments> verifyYCoordinate() {
    return List.of(
        Arguments.of(100, 5), //
        Arguments.of(50, 10),
        Arguments.of(80, 15),
        Arguments.of(10, 10));
  }

  @MethodSource
  @ParameterizedTest
  @DisplayName("Y value is a constant for each calculated point")
  void verifyYCoordinate(final int height, final int imageHeight) {
    final int unitCount = 10;
    final List<Point> points =
        AvatarCoordinateCalculator.builder()
            .renderingHeight(height)
            .renderingWidth(30)
            .unitImageSizes(Collections.nCopies(unitCount, new Dimension(10, imageHeight)))
            .build()
            .computeDrawCoordinates();

    for (int i = 0; i < unitCount; i++) {
      assertThat(points.get(i).y).isEqualTo(height - imageHeight);
    }
  }

  @Test
  @DisplayName("Images of different sizes are centered in their column and rest on the bottom")
  void unitImagesOfDifferentSizes() {
    final List<Point> points =
        AvatarCoordinateCalculator.builder()
            .renderingHeight(80)
            .renderingWidth(300)
            .unitImageSizes(List.of(new Dimension(48, 48), new Dimension(60, 80)))
            .build()
            .computeDrawCoordinates();

    assertThat(points).containsExactly(new Point(100 - 24, 80 - 48), new Point(200 - 30, 0));
  }
}
