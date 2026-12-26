package games.strategy.triplea.image;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.triplea.xml.TestMapGameData;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UnitGroupsTest {
  private static final String WOODEN = "Wooden Throwback";

  @TempDir Path userGroups;

  private Optional<URL> find(final String group, final String player, final String unitType) {
    return UnitGroups.findImageUrl(userGroups, group, player, unitType);
  }

  private URL givenUserImage(final String path) throws IOException {
    final Path file = userGroups.resolve(path);
    Files.createDirectories(file.getParent());
    ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), "png", file.toFile());
    return file.toFile().toURI().toURL();
  }

  @Test
  void findsBundledImage() {
    assertThat(find(WOODEN, "Germans", "infantry"))
        .hasValueSatisfying(
            url -> assertThat(url.toString()).endsWith("Throwback/Germans/infantry.png"));
  }

  @Test
  void damagedVariantUsesItsOwnImageWhenThereIsOne() {
    assertThat(find(WOODEN, "British", "battleship_hit"))
        .hasValueSatisfying(
            url -> assertThat(url.toString()).endsWith("British/battleship_hit.png"));
  }

  @Test
  void everyNationHasADamagedCarrier() {
    for (final String nation :
        List.of("Americans", "British", "Chinese", "Germans", "Italians", "Japanese", "Russians")) {
      assertThat(find(WOODEN, nation, "carrier_hit"))
          .hasValueSatisfying(
              url -> assertThat(url.toString()).endsWith(nation + "/carrier_hit.png"));
    }
  }

  @Test
  void damagedAndDisabledVariantsWithoutAnImageHaveNoImage() {
    assertThat(find(WOODEN, "British", "super_carrier_hit")).isEmpty();
    assertThat(find(WOODEN, "Russians", "aaGun_disabled")).isEmpty();
  }

  @Test
  void japanOnlyUnitCopiesUseTheStandardImage() {
    assertThat(find(WOODEN, "Japanese", "jp_fighter"))
        .isEqualTo(find(WOODEN, "Japanese", "fighter"))
        .isPresent();
  }

  @Test
  void unknownGroupPlayerOrUnitTypeHasNoImage() {
    assertThat(find("Plastic", "Germans", "infantry")).isEmpty();
    assertThat(find(WOODEN, "Gondor", "infantry")).isEmpty();
    assertThat(find(WOODEN, "Germans", "Wizard")).isEmpty();
  }

  @Test
  void playerNameThatIsNotAValidFileNameHasNoImage() {
    assertThat(find(WOODEN, "Who?: \"Them\"", "infantry")).isEmpty();
  }

  @Test
  void userGroupsAreListedAfterBundledOnes() throws IOException {
    givenUserImage("Plastic/Germans/infantry.png");
    givenUserImage("Metal/Germans/infantry.png");

    assertThat(UnitGroups.getGroupNames(userGroups)).containsExactly(WOODEN, "Metal", "Plastic");
  }

  @Test
  void missingUserFolderStillListsBundledGroups() {
    assertThat(UnitGroups.getGroupNames(userGroups.resolve("missing"))).containsExactly(WOODEN);
  }

  @Test
  void findsUserImage() throws IOException {
    final URL image = givenUserImage("Plastic/Gondor/Wizard.png");

    assertThat(find("Plastic", "Gondor", "Wizard")).hasValue(image);
  }

  @Test
  void userImageReplacesBundledImageOfTheSameGroup() throws IOException {
    final URL image = givenUserImage(WOODEN + "/Germans/infantry.png");

    assertThat(find(WOODEN, "Germans", "infantry")).hasValue(image);
  }

  @Test
  void coversEveryUnitButBuildingsOnPactOfSteel2() {
    assertThat(
            UnitGroups.getSupportedPercent(
                userGroups, WOODEN, TestMapGameData.PACT_OF_STEEL_2.getGameData()))
        .isEqualTo(100);
  }

  @Test
  void groupWithoutImagesForTheMapCoversNothing() {
    assertThat(
            UnitGroups.getSupportedPercent(
                userGroups, "Plastic", TestMapGameData.PACT_OF_STEEL_2.getGameData()))
        .isZero();
  }

  @Test
  void groupWithOneImageForTheMapCoversAtLeastOnePercent() throws IOException {
    givenUserImage("Plastic/Germans/infantry.png");

    assertThat(
            UnitGroups.getSupportedPercent(
                userGroups, "Plastic", TestMapGameData.PACT_OF_STEEL_2.getGameData()))
        .isPositive();
  }

  @Test
  void listsNoMissingImagesOnPactOfSteel2() {
    assertThat(
            UnitGroups.getMissingImages(
                userGroups, WOODEN, TestMapGameData.PACT_OF_STEEL_2.getGameData()))
        .isEmpty();
  }

  @Test
  void piecesAreTheUnitsANationCanBuyOrHasButNotBuildings() {
    final var pieces = UnitGroups.getPieces(TestMapGameData.PACT_OF_STEEL_2.getGameData());

    assertThat(pieces.get("Japanese")).contains("jp_fighter", "infantry").doesNotContain("factory");
    assertThat(pieces.get("Germans")).contains("fighter").doesNotContain("jp_fighter");
  }

  @Test
  void unitsThatTakeMoreThanOneHitAlsoNeedADamagedImage() {
    final var pieces = UnitGroups.getPieces(TestMapGameData.PACT_OF_STEEL_2.getGameData());

    assertThat(pieces.get("Germans"))
        .contains("battleship", "battleship_hit")
        .doesNotContain("infantry_hit", "carrier_hit");
  }

  private void givenGroupWithEveryPieceBut(
      final GameData data, final String group, final String left) throws IOException {
    for (final var nation : UnitGroups.getPieces(data).entrySet()) {
      for (final String piece : nation.getValue()) {
        if (!(nation.getKey() + "/" + piece).equals(left)) {
          givenUserImage(group + "/" + nation.getKey() + "/" + piece + ".png");
        }
      }
    }
  }

  @Test
  void anyMissingImageKeepsTheShareBelow100() throws IOException {
    final GameData data = TestMapGameData.PACT_OF_STEEL_2.getGameData();
    givenGroupWithEveryPieceBut(data, "Plastic", "Germans/battleship_hit");

    assertThat(UnitGroups.getMissingImages(userGroups, "Plastic", data))
        .isEqualTo(Map.of("Germans", List.of("battleship_hit")));
    assertThat(UnitGroups.getSupportedPercent(userGroups, "Plastic", data)).isEqualTo(99);
  }

  @Test
  void piecesOnTheBoardWeighMoreThanOnesANationCanOnlyBuy() throws IOException {
    final GameData data = TestMapGameData.PACT_OF_STEEL_2.getGameData();
    givenGroupWithEveryPieceBut(data, "NoInfantry", "Germans/infantry");
    givenGroupWithEveryPieceBut(data, "NoDamagedBattleship", "Germans/battleship_hit");

    assertThat(UnitGroups.getSupportedPercent(userGroups, "NoInfantry", data))
        .isLessThan(UnitGroups.getSupportedPercent(userGroups, "NoDamagedBattleship", data));
  }

  @Test
  void userFileThatIsNotAnImageCountsAsMissing() throws IOException {
    final Path file = userGroups.resolve("Plastic/Germans/infantry.png");
    Files.createDirectories(file.getParent());
    Files.writeString(file, "not a picture");

    assertThat(find("Plastic", "Germans", "infantry")).isEmpty();
  }

  @Test
  void userImageTheGameCannotDrawCountsAsMissing() throws IOException {
    final Path file = userGroups.resolve("Plastic/Germans/infantry.png");
    Files.createDirectories(file.getParent());
    ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "bmp", file.toFile());

    assertThat(find("Plastic", "Germans", "infantry")).isEmpty();
  }

  @Test
  void aaGunsCountAsUnitsNotBuildings() {
    assertThat(UnitGroups.getPieces(TestMapGameData.PACT_OF_STEEL_2.getGameData()).get("Germans"))
        .contains("aaGun")
        .doesNotContain("factory");
  }
}
