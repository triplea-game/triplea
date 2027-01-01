package games.strategy.engine.data.serializer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Resource;
import games.strategy.engine.data.ResourceCollection;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.UnitType;
import games.strategy.triplea.attachments.UnitAttachment.WhenCombatDamaged;
import games.strategy.triplea.attachments.UnitSupportAttachment.BonusType;
import games.strategy.triplea.xml.TestMapGameData;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.triplea.java.collections.IntegerMap;
import org.triplea.util.Triple;
import org.triplea.util.Tuple;

class PropertyValuesTest {
  private static final GameData data = TestMapGameData.REVISED.getGameData();
  private static final GameRefResolver refs = new GameRefResolver(data);

  static List<Object> values() {
    final Territory germany = data.getMap().getTerritoryOrNull("Germany");
    final GamePlayer germans = data.getPlayerList().getPlayerId("Germans");
    final UnitType infantry = data.getUnitTypeList().getUnitTypeOrThrow("infantry");
    final Resource pus = data.getResourceList().getResourceOrThrow("PUs");
    return Arrays.asList(
        null,
        "text",
        "",
        true,
        -1,
        // the scale counts: 1.50 is not equal to 1.5
        new BigDecimal("1.50"),
        germany,
        germans,
        infantry,
        germany.getUnits().iterator().next(),
        infantry.getUnitAttachment(),
        germans.getTechnologyFrontierList().getAdvances().get(0),
        List.of(),
        List.of(Tuple.of("a", germans), Tuple.of("b", germans)),
        List.<Object>of(new String[] {"a", "b"}, new String[0]),
        Set.of(germany),
        Set.of(Triple.of(1, "owned", Set.of(infantry))),
        Map.of("a", Map.of("b", true)),
        Map.of(germany, new IntegerMap<>(Map.of(infantry, 2))),
        new IntegerMap<>(Map.of("a", 1)),
        new ResourceCollection(data, new IntegerMap<>(Map.of(pus, 5))),
        new BonusType("bonus", 2),
        new WhenCombatDamaged(Tuple.of(Tuple.of(1, 2), Tuple.of("effect", null))));
  }

  @ParameterizedTest
  @MethodSource("values")
  void valueSurvives(final Object value) {
    assertThat(ObjectGraphDiff.between(value, writeAndRead(value))).isEmpty();
  }

  /** An attachment keeps the collection it is given, and later adds to it. */
  @Test
  @SuppressWarnings("unchecked")
  void collectionsCanBeAddedTo() {
    final Collection<Object> list = (Collection<Object>) writeAndRead(List.of("a"));
    final Collection<Object> set = (Collection<Object>) writeAndRead(Set.of("a"));

    list.add("b");
    set.add("b");

    assertThat(list).containsExactly("a", "b");
    assertThat(set).containsExactlyInAnyOrder("a", "b");
  }

  @Test
  void unlimitedBonusStaysUnlimited() {
    final BonusType read = (BonusType) writeAndRead(new BonusType("bonus", -1));

    assertThat(read.getCount()).isEqualTo(Integer.MAX_VALUE);
  }

  @Test
  void valueOfAnotherTypeIsNotWritten() {
    assertThatThrownBy(() -> PropertyValues.write(LocalDate.EPOCH, refs))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("java.time.LocalDate");
  }

  @Test
  void unknownTypeIsRefused() {
    assertThatThrownBy(() -> read("{'type':'java.util.ArrayList','value':[]}"))
        .hasMessage("Unknown type of property value: java.util.ArrayList");
  }

  @Test
  void numberThatIsNoIntegerIsRefused() {
    assertThatThrownBy(() -> read("1.5")).isInstanceOf(ArithmeticException.class);
  }

  /** Each of them, or calculating with it, would take from half a minute to hours. */
  static List<String> endlessNumbers() {
    return List.of(
        "1e600000000",
        "1e-600000000",
        "{'type':'decimal','value':'1e100000000'}",
        "{'type':'decimal','value':'1e-100000000'}",
        "{'type':'decimal','value':'" + "9".repeat(4_000_000) + "'}");
  }

  @ParameterizedTest(name = "{index}")
  @MethodSource("endlessNumbers")
  void endlessNumberIsRefusedAtOnce(final String json) {
    assertTimeoutPreemptively(
        Duration.ofSeconds(5),
        () -> assertThatThrownBy(() -> read(json)).isInstanceOf(NumberFormatException.class));
  }

  /** Goes through text, as a save does. */
  @Test
  void orderCountsOnlyInList() {
    final Map<String, Object> map = new LinkedHashMap<>();
    map.put("a", new LinkedHashSet<>(List.of(1, 2)));
    map.put("b", 3);
    final Map<String, Object> reordered = new LinkedHashMap<>();
    reordered.put("b", 3);
    reordered.put("a", new LinkedHashSet<>(List.of(2, 1)));

    assertThat(areSame(map, reordered)).isTrue();
    assertThat(areSame(List.of(1, 2), List.of(2, 1))).isFalse();
  }

  @Test
  void valueThatDiffersAnywhereIsNotTheSame() {
    assertThat(areSame(Map.of("a", 1), Map.of("a", 2))).isFalse();
    assertThat(areSame(Set.of(1), Set.of(1, 2))).isFalse();
    assertThat(areSame(Set.of(1), List.of(1))).isFalse();
    assertThat(areSame(null, Set.of())).isFalse();
    // these two are equal by their own standard
    assertThat(areSame(new BonusType("bonus", 1), new BonusType("bonus", 2))).isFalse();
  }

  private static boolean areSame(final Object one, final Object other) {
    return PropertyValues.areSame(
        PropertyValues.write(one, refs), PropertyValues.write(other, refs));
  }

  private static Object writeAndRead(final Object value) {
    return read(PropertyValues.write(value, refs).toString());
  }

  private static Object read(final String json) {
    return PropertyValues.read(JsonParser.parseString(json), refs);
  }
}
