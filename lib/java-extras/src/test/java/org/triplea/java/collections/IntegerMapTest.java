package org.triplea.java.collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.common.collect.ImmutableMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class IntegerMapTest {
  private final Object k1 = new Object();
  private final Object k2 = new Object();
  private final Object k3 = new Object();

  @Test
  void shouldBeConstructableFromJavaMap() {
    final IntegerMap<Object> expected = new IntegerMap<>();
    expected.add(k1, 1);
    expected.add(k2, 2);
    expected.add(k3, 3);

    final IntegerMap<Object> actual = new IntegerMap<>(ImmutableMap.of(k1, 1, k2, 2, k3, 3));

    assertThat(actual).isEqualTo(expected);
  }

  @Test
  void countsHowOftenEachMappedValueOccurs() {
    final IntegerMap<Integer> wordsByLength =
        new IntegerMap<>(List.of("a", "bb", "cc", "dd", "e"), String::length);

    assertThat(wordsByLength).isEqualTo(IntegerMap.of(Map.of(1, 2, 2, 3)));
  }

  @Nested
  class EqualityTest {
    @Test
    void emptyMapsEqual() {
      final IntegerMap<String> map1 = new IntegerMap<>();
      final IntegerMap<String> map2 = new IntegerMap<>();

      assertThat(map1).isEqualTo(map2);
    }

    @Test
    void emptyMapsOfDifferentTypesEqual() {
      final IntegerMap<String> map1 = new IntegerMap<>();
      final IntegerMap<Integer> map2 = new IntegerMap<>();

      assertThat(map1).isEqualTo(map2);
    }

    @Test
    void verifyEqualMapsWithOneElement() {
      final IntegerMap<String> map1 = new IntegerMap<>();
      final IntegerMap<String> map2 = new IntegerMap<>();
      map1.put("key", 2);
      map2.put("key", 2);
      assertThat(map1).isEqualTo(map2);
    }

    @Test
    void verifyEqualMapsWithTwoElement() {
      final IntegerMap<String> map1 = new IntegerMap<>();
      final IntegerMap<String> map2 = new IntegerMap<>();
      map1.put("key1", 2);
      map1.put("key2", 2);
      map2.put("key2", 2);
      map2.put("key1", 2);
      assertThat(map1).isEqualTo(map2);
    }

    @Test
    void unequalMapsWithOneMapEmpty() {
      final IntegerMap<String> map1 = new IntegerMap<>();
      final IntegerMap<String> map2 = new IntegerMap<>();
      map1.put("key", 2);
      assertThat(map1).isNotEqualTo(map2);
    }

    @Test
    void unequalMapsWithDifferentValues() {
      final IntegerMap<String> map1 = new IntegerMap<>();
      final IntegerMap<String> map2 = new IntegerMap<>();
      map1.put("key", 2);
      map2.put("key", 0);
      assertThat(map1).isNotEqualTo(map2);
    }
  }

  @Test
  void testAdd() {
    final IntegerMap<Object> map = new IntegerMap<>();
    map.add(k1, 5);
    assertEquals(5, map.getInt(k1));
    map.add(k1, 10);
    assertEquals(15, map.getInt(k1));
    map.add(k1, -20);
    assertEquals(-5, map.getInt(k1));
    map.add(k1, 5);
    assertEquals(0, map.getInt(k1));
  }

  @Test
  void testPositive() {
    IntegerMap<Object> map = new IntegerMap<>();
    map.add(k1, 5);
    map.add(k2, 3);
    map.add(k3, 0);
    assertTrue(map.isPositive());
    map = new IntegerMap<>();
    map.add(k1, 5);
    map.add(k2, -3);
    map.add(k3, 1);
    assertFalse(map.isPositive());
  }

  @Test
  void testAddMap() {
    final IntegerMap<Object> map1 = new IntegerMap<>();
    map1.add(k1, 5);
    map1.add(k2, 3);
    final IntegerMap<Object> map2 = new IntegerMap<>();
    map2.add(k1, 5);
    map2.add(k2, -3);
    map2.add(k3, 1);
    map1.add(map2);
    assertEquals(10, map1.getInt(k1));
    assertEquals(0, map1.getInt(k2));
    assertEquals(1, map1.getInt(k3));
  }

  @Test
  void testGreaterThanOrEqualTo() {
    final IntegerMap<Object> map1 = new IntegerMap<>();
    map1.add(k1, 5);
    map1.add(k2, 3);
    final IntegerMap<Object> map2 = new IntegerMap<>();
    map2.add(k1, 5);
    map2.add(k2, 3);
    map2.add(k3, 1);
    assertFalse(map1.greaterThanOrEqualTo(map2));
    assertTrue(map2.greaterThanOrEqualTo(map2));
    map1.add(k3, 3);
    assertTrue(map1.greaterThanOrEqualTo(map2));
  }

  @Test
  void testGetInt() {
    final IntegerMap<Object> map = new IntegerMap<>();
    map.add(k1, 0);
    map.add(k2, 5);
    assertEquals(0, map.getInt(k1));
    assertEquals(5, map.getInt(k2));
    assertEquals(0, map.getInt(k3));
    map.add(k3, -1);
    assertEquals(-1, map.getInt(k3));
  }

  @Test
  void testMultiplyAllValuesBy() {
    final IntegerMap<Object> map = new IntegerMap<>();
    map.add(k1, 5);
    map.add(k2, -3);
    map.add(k3, 1);
    map.multiplyAllValuesBy(314);
    assertEquals(1570, map.getInt(k1));
    assertEquals(-942, map.getInt(k2));
    assertEquals(314, map.getInt(k3));
  }

  @Test
  void testAllValuesEquals() {
    final IntegerMap<Object> map = new IntegerMap<>();
    assertTrue(map.allValuesEqual(0));
    assertTrue(map.allValuesEqual(-100));
    assertTrue(map.allValuesEqual(100));
    map.put(k1, 0);
    assertTrue(map.allValuesEqual(0));
    assertFalse(map.allValuesEqual(-100));
    assertFalse(map.allValuesEqual(100));
    map.put(k2, 1);
    assertFalse(map.allValuesEqual(0));
    assertFalse(map.allValuesEqual(1));
    map.add(k1, 1);
    assertTrue(map.allValuesEqual(1));
    map.removeKey(k2);
    assertTrue(map.allValuesEqual(1));
  }

  @Test
  void testMin() {
    final IntegerMap<Object> map = new IntegerMap<>();
    assertNull(map.minKey());
    map.put(k1, 0);
    assertEquals(k1, map.minKey());
    map.put(k2, 10);
    assertEquals(k1, map.minKey());
    map.put(k3, -10);
    assertEquals(k3, map.minKey());
  }

  @Test
  void testMax() {
    final IntegerMap<Object> map = new IntegerMap<>();
    assertNull(map.maxKey());
    map.put(k1, 0);
    assertEquals(k1, map.maxKey());
    map.put(k2, 10);
    assertEquals(k2, map.maxKey());
    map.put(k3, -10);
    assertEquals(k2, map.maxKey());
  }

  @Test
  void testTotalValues() {
    final IntegerMap<Object> map = new IntegerMap<>();
    assertEquals(0, map.totalValues());
    map.put(k1, 0);
    assertEquals(0, map.totalValues());
    map.put(k2, 1);
    assertEquals(1, map.totalValues());
    map.put(k3, -2);
    assertEquals(-1, map.totalValues());
  }

  @Test
  void testSubstractMap() {
    final IntegerMap<Object> map1 = new IntegerMap<>();
    map1.add(k1, 5);
    map1.add(k2, 3);
    final IntegerMap<Object> map2 = new IntegerMap<>();
    map2.add(k1, 5);
    map2.add(k2, -3);
    map2.add(k3, 1);
    map1.subtract(map2);
    assertEquals(0, map1.getInt(k1));
    assertEquals(6, map1.getInt(k2));
    assertEquals(-1, map1.getInt(k3));
  }

  @Test
  void testAddMultiple() {
    final IntegerMap<Object> map1 = new IntegerMap<>();
    map1.add(k1, 5);
    map1.add(k2, 3);
    final IntegerMap<Object> map2 = new IntegerMap<>();
    map2.add(k1, 5);
    map2.add(k2, -3);
    map2.add(k3, 1);
    map1.addMultiple(map2, 314);
    assertEquals(1575, map1.getInt(k1));
    assertEquals(-939, map1.getInt(k2));
    assertEquals(314, map1.getInt(k3));
  }

  @Test
  void testInsertionOrderIsKept() {
    final IntegerMap<Object> test = new IntegerMap<>();
    test.add(k1, 2);
    test.add(k2, 1);
    test.add(k3, 0);
    final Iterator<Map.Entry<Object, Integer>> iterator = test.entrySet().iterator();
    final Map.Entry<Object, Integer> first = iterator.next();
    assertEquals(k1, first.getKey());
    assertEquals(2, first.getValue().intValue());
    final Map.Entry<Object, Integer> second = iterator.next();
    assertEquals(k2, second.getKey());
    assertEquals(1, second.getValue().intValue());
    final Map.Entry<Object, Integer> third = iterator.next();
    assertEquals(k3, third.getKey());
    assertEquals(0, third.getValue().intValue());
  }
}
