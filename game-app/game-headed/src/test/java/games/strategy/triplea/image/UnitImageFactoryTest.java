package games.strategy.triplea.image;

import static games.strategy.triplea.delegate.battle.steps.MockGameData.givenGameData;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.MutableProperty;
import games.strategy.engine.data.TechnologyFrontier;
import games.strategy.engine.data.UnitType;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.triplea.Constants;
import games.strategy.triplea.ResourceLoader;
import games.strategy.triplea.attachments.TechAttachment;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.ui.mapdata.MapData;
import java.awt.Image;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class UnitImageFactoryTest {
  GameData gameData = givenGameData().build();

  @Nested
  class GetBaseImageName {

    @BeforeEach
    void setupGameData() {
      final TechnologyFrontier technologyFrontier = new TechnologyFrontier("Tech", gameData);
      when(gameData.getTechnologyFrontier()).thenReturn(technologyFrontier);
      lenient().when(gameData.getDiceSides()).thenReturn(6);
      final GameProperties gameProperties = new GameProperties(gameData);
      lenient().when(gameData.getProperties()).thenReturn(gameProperties);
    }

    @Test
    void basicUnitType() throws MutableProperty.InvalidValueException {
      givenUnitTypeAndTechnologyAssertThatImageHasSuffix(List.of(), List.of(), "");
    }

    @Test
    void basicDamagedUnitType() throws MutableProperty.InvalidValueException {
      givenUnitTypeAndTechnologyAssertThatImageHasName(
          "infantry", List.of(), List.of(), true, false, "infantry_hit");
    }

    @Test
    void basicDisabledUnitType() throws MutableProperty.InvalidValueException {
      givenUnitTypeAndTechnologyAssertThatImageHasName(
          "infantry", List.of(), List.of(), false, true, "infantry_disabled");
    }

    private void givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
        final List<String> unitAttachmentProperties,
        final List<String> techAttachmentProperties,
        final String expectedImageNameSuffix)
        throws MutableProperty.InvalidValueException {
      final String unitTypeName = "unit";
      givenUnitTypeAndTechnologyAssertThatImageHasName(
          unitTypeName,
          unitAttachmentProperties,
          techAttachmentProperties,
          unitTypeName + expectedImageNameSuffix);
    }

    private void givenUnitTypeAndTechnologyAssertThatImageHasName(
        final String unitTypeName,
        final List<String> unitAttachmentProperties,
        final List<String> techAttachmentProperties,
        final String expectedImageName)
        throws MutableProperty.InvalidValueException {
      givenUnitTypeAndTechnologyAssertThatImageHasName(
          unitTypeName,
          unitAttachmentProperties,
          techAttachmentProperties,
          false,
          false,
          expectedImageName);
    }

    private void givenUnitTypeAndTechnologyAssertThatImageHasName(
        final String unitTypeName,
        final List<String> unitAttachmentProperties,
        final List<String> techAttachmentProperties,
        final boolean damaged,
        final boolean disabled,
        final String expectedImageName)
        throws MutableProperty.InvalidValueException {

      final UnitType unitType = givenUnitTypeWithProperties(unitTypeName, unitAttachmentProperties);
      final GamePlayer player = givenPlayerWithTech(techAttachmentProperties);

      final String imageName =
          UnitImageFactory.ImageKey.builder()
              .type(unitType)
              .player(player)
              .damaged(damaged)
              .disabled(disabled)
              .build()
              .getBaseImageName();
      assertThat(imageName).isEqualTo(expectedImageName);
    }

    private UnitType givenUnitTypeWithProperties(
        final String unitTypeName, final List<String> unitAttachmentProperties)
        throws MutableProperty.InvalidValueException {
      final UnitType unitType = new UnitType(unitTypeName, gameData);
      final UnitAttachment unitAttachment =
          new UnitAttachment("unitAttachment", unitType, gameData);
      unitType.addAttachment(Constants.UNIT_ATTACHMENT_NAME, unitAttachment);
      for (final String unitAttachmentProperty : unitAttachmentProperties) {
        if (unitAttachmentProperty.equals("attack")) {
          unitAttachment.getPropertyOrThrow(unitAttachmentProperty).setValue(1);
        } else {
          unitAttachment.getPropertyOrThrow(unitAttachmentProperty).setValue(true);
        }
      }
      return unitType;
    }

    private GamePlayer givenPlayerWithTech(final List<String> techAttachmentProperties)
        throws MutableProperty.InvalidValueException {
      final GamePlayer player = new GamePlayer("player", gameData);
      final TechAttachment techAttachment = new TechAttachment("techAttachment", player, gameData);
      player.addAttachment(Constants.TECH_ATTACHMENT_NAME, techAttachment);
      for (final String techAttachmentProperty : techAttachmentProperties) {
        techAttachment.getPropertyOrThrow(techAttachmentProperty).setValue(true);
      }
      return player;
    }

    @Nested
    class AaGun {

      @Test
      void basic() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasName(List.of(), "aaGun");
      }

      private void givenUnitTypeAndTechnologyAssertThatImageHasName(
          final List<String> techAttachmentProperties, final String expectedImageName)
          throws MutableProperty.InvalidValueException {
        GetBaseImageName.this.givenUnitTypeAndTechnologyAssertThatImageHasName(
            Constants.UNIT_TYPE_AAGUN,
            List.of("isAA"),
            techAttachmentProperties,
            expectedImageName);
      }

      @Test
      void withRadar() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasName(List.of("aARadar"), "aaGun_r");
      }

      @Test
      void withRockets() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasName(List.of("rocket"), "rockets");
      }

      @Test
      void withRocketsAndRadar() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasName(List.of("rocket", "aARadar"), "rockets_r");
      }
    }

    @Nested
    class IsAA {

      @Test
      void basic() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(List.of(), "");
      }

      private void givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
          final List<String> techAttachmentProperties, final String expectedImageNameSuffix)
          throws MutableProperty.InvalidValueException {
        GetBaseImageName.this.givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
            List.of("isAA"), techAttachmentProperties, expectedImageNameSuffix);
      }

      @Test
      void withRadar() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(List.of("aARadar"), "_r");
      }

      @Test
      void withRockets() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(List.of("rocket"), "_rockets");
      }

      @Test
      void withRocketsAndRadar() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
            List.of("rocket", "aARadar"), "_rockets_r");
      }
    }

    @Nested
    class IsRocket {

      @Test
      void basic() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageSuffix(List.of(), "");
      }

      private void givenUnitTypeAndTechnologyAssertThatImageSuffix(
          final List<String> techAttachmentProperties, final String expectedImageNameSuffix)
          throws MutableProperty.InvalidValueException {
        GetBaseImageName.this.givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
            List.of("isRocket"), techAttachmentProperties, expectedImageNameSuffix);
      }

      @Test
      void withRockets() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageSuffix(List.of("rocket"), "_rockets");
      }
    }

    @Nested
    class IsAaForAnything {

      @Test
      void forBombing() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
            List.of("isAAforBombingThisUnitOnly"), List.of("aARadar"), "_r");
      }

      @Test
      void forCombat() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
            List.of("isAAforCombatOnly"), List.of("aARadar"), "_r");
      }

      @Test
      void forFlyover() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
            List.of("isAAforFlyOverOnly"), List.of("aARadar"), "_r");
      }
    }

    @Nested
    class IsAir {

      @Nested
      class IsNotStrategicBomber {
        @Test
        void longRangeAir() throws MutableProperty.InvalidValueException {
          givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
              List.of("isAir"), List.of("longRangeAir"), "_lr");
        }

        @Test
        void jetFighter() throws MutableProperty.InvalidValueException {
          givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
              List.of("isAir", "attack"), List.of("jetPower"), "_jp");
        }

        @Test
        void longRangeAirAndJetFighter() throws MutableProperty.InvalidValueException {
          givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
              List.of("isAir", "attack"), List.of("longRangeAir", "jetPower"), "_lr_jp");
        }

        @Test
        void jetFighterButNoAttackOrDefense() throws MutableProperty.InvalidValueException {
          givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
              List.of("isAir"), List.of("jetPower"), "");
        }
      }

      @Nested
      class IsStrategicBomber {
        @Test
        void longRangeAir() throws MutableProperty.InvalidValueException {
          givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
              List.of("isAir", "isStrategicBomber"), List.of("longRangeAir"), "_lr");
        }

        @Test
        void heavyBomber() throws MutableProperty.InvalidValueException {
          givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
              List.of("isAir", "isStrategicBomber"), List.of("heavyBomber"), "_hb");
        }

        @Test
        void longRangeAirAndHeavyBomber() throws MutableProperty.InvalidValueException {
          givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
              List.of("isAir", "isStrategicBomber"),
              List.of("longRangeAir", "heavyBomber"),
              "_lr_hb");
        }
      }
    }

    @Nested
    class IsSub {

      @Test
      void superSub() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
            List.of("isSub", "attack"), List.of("superSub"), "_ss");
      }

      @Test
      void superSubButNoAttackOrDefense() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
            List.of("isSub"), List.of("superSub"), "");
      }
    }

    @Nested
    class IsFirstStrikeAndCanEvade {

      @Test
      void superSub() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
            List.of("isFirstStrike", "canEvade", "attack"), List.of("superSub"), "_ss");
      }

      @Test
      void superSubButOnlyFirstStrike() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
            List.of("isFirstStrike", "attack"), List.of("superSub"), "");
      }

      @Test
      void superSubButOnlyCanEvade() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
            List.of("canEvade", "attack"), List.of("superSub"), "");
      }
    }

    @Nested
    class IsSuicide {

      @Test
      void shouldNotNeedImageForSuperSub() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
            List.of("isSuicide", "attack"), List.of("superSub"), "");
      }
    }

    @Nested
    class Factory {

      @Test
      void industrialTechnology() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasName(
            Constants.UNIT_TYPE_FACTORY, List.of(), List.of("industrialTechnology"), "factory_it");
      }

      @Test
      void increasedFactoryProduction() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasName(
            Constants.UNIT_TYPE_FACTORY,
            List.of(),
            List.of("increasedFactoryProduction"),
            "factory_it");
      }
    }

    @Nested
    class IsFactory {

      @Test
      void industrialTechnology() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
            List.of("isFactory"), List.of("industrialTechnology"), "_it");
      }

      @Test
      void increasedFactoryProduction() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
            List.of("isFactory"), List.of("increasedFactoryProduction"), "_it");
      }
    }

    @Nested
    class CanProduceUnits {

      @Test
      void industrialTechnology() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
            List.of("canProduceUnits"), List.of("industrialTechnology"), "_it");
      }

      @Test
      void increasedFactoryProduction() throws MutableProperty.InvalidValueException {
        givenUnitTypeAndTechnologyAssertThatImageHasSuffix(
            List.of("canProduceUnits"), List.of("increasedFactoryProduction"), "_it");
      }
    }
  }

  @Test
  void unitGroupImageNameKeepsTheDamageButNotTheTechnology() {
    final UnitType battleship = new UnitType("battleship", gameData);
    final UnitImageFactory.ImageKey.ImageKeyBuilder key =
        UnitImageFactory.ImageKey.builder().type(battleship).player(mock(GamePlayer.class));

    assertThat(key.build().getUnitGroupImageName()).isEqualTo("battleship");
    assertThat(key.damaged(true).build().getUnitGroupImageName()).isEqualTo("battleship_hit");
    assertThat(key.disabled(true).build().getUnitGroupImageName()).isEqualTo("battleship_disabled");
  }

  @Test
  void scaledCopyFollowsAUnitGroupChange() {
    final var factory = new UnitImageFactory(mock(ResourceLoader.class), 1.0, mock(MapData.class));
    final var scaledCopy = factory.withScaleFactor(0.5);

    factory.setUnitGroup("Wooden Throwback");

    assertThat(scaledCopy.getUnitGroup()).hasValue("Wooden Throwback");
  }

  @Nested
  class WithAUnitGroup {
    private final ResourceLoader resourceLoader = mock(ResourceLoader.class);
    private final MapData mapData = mock(MapData.class);
    private final UnitImageFactory factory =
        new UnitImageFactory(resourceLoader, 1.0, mapData, "Wooden Throwback");

    @BeforeEach
    void givenAMapWithIntactImagesButNoJapaneseFighterForGermany() {
      lenient()
          .when(resourceLoader.getResource(anyString(), anyString()))
          .thenAnswer(
              invocation -> {
                final String path = invocation.getArgument(0);
                return path.endsWith("_hit.png") || path.contains("jp_fighter")
                    ? null
                    : URI.create("file:/map/" + path).toURL();
              });
      when(gameData.getTechnologyFrontier()).thenReturn(new TechnologyFrontier("Tech", gameData));
      lenient().when(gameData.getDiceSides()).thenReturn(6);
      lenient().when(gameData.getProperties()).thenReturn(new GameProperties(gameData));
    }

    private UnitImageFactory.ImageKey.ImageKeyBuilder germans(final String unitTypeName) {
      final UnitType type = new UnitType(unitTypeName, gameData);
      type.addAttachment(
          Constants.UNIT_ATTACHMENT_NAME, new UnitAttachment("unitAttachment", type, gameData));
      final GamePlayer germans = new GamePlayer("Germans", gameData);
      germans.addAttachment(
          Constants.TECH_ATTACHMENT_NAME, new TechAttachment("techAttachment", germans, gameData));
      return UnitImageFactory.ImageKey.builder().type(type).player(germans);
    }

    @Test
    void usesTheGroupsDamagedImage() {
      assertThat(factory.getBaseImageUrl(germans("carrier").damaged(true).build()))
          .hasValueSatisfying(
              url -> assertThat(url.toString()).endsWith("Throwback/Germans/carrier_hit.png"));
    }

    @Test
    void keepsTheMapsDamagedImageWhenTheGroupHasNone() throws MalformedURLException {
      final URL mapImage = URI.create("file:/map/units/Germans/super_carrier_hit.png").toURL();
      when(resourceLoader.getResource(
              "units/Germans/super_carrier_hit.png", "units/super_carrier_hit.png"))
          .thenReturn(mapImage);

      assertThat(factory.getBaseImageUrl(germans("super_carrier").damaged(true).build()))
          .hasValue(mapImage);
    }

    @Test
    void usesTheGroupsIntactImageWhenNeitherHasADamagedOne() {
      assertThat(factory.getBaseImageUrl(germans("super_carrier").damaged(true).build()))
          .hasValueSatisfying(
              url -> assertThat(url.toString()).endsWith("Throwback/Germans/super_carrier.png"));
    }

    @Test
    void addsNoUnitTheMapDoesNotDraw() {
      assertThat(factory.hasImage(germans("jp_fighter").build())).isFalse();
    }

    @Test
    void groupImageTakesTheMapUnitSize() throws IOException {
      when(mapData.getDefaultUnitWidth()).thenReturn(32);
      when(mapData.getDefaultUnitHeight()).thenReturn(32);
      final var smallUnits = new UnitImageFactory(resourceLoader, 1.0, mapData, "Wooden Throwback");
      final UnitImageFactory.ImageKey infantry = germans("infantry").build();

      final Image image = smallUnits.getImage(infantry);
      final URL helpImage = smallUnits.getPossiblyTransformedImageUrl(infantry).orElseThrow();

      assertThat(image.getWidth(null)).isEqualTo(32);
      assertThat(image.getHeight(null)).isEqualTo(32);
      assertThat(ImageIO.read(helpImage).getWidth()).isEqualTo(32);
    }
  }
}
