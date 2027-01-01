package games.strategy.engine.data;

import com.google.common.collect.Multimap;
import games.strategy.engine.history.History;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import javax.swing.tree.DefaultMutableTreeNode;
import org.triplea.util.Tuple;

/**
 * Finds the differences between two copies of a game. It follows every field that a saved game
 * would keep, so a field added to a unit or an attachment is compared without a change here.
 */
final class GameDataComparison {
  private static final Set<String> IGNORED_FIELDS =
      Set.of(
          // The map's XML, which copies of a game leave out to save memory
          "GameData.attachmentOrderAndValues",
          // Left over from the last check of a condition, and set again by the next one
          "AbstractRulesAttachment.eachMultiple",
          "AbstractRulesAttachment.territoryCount");

  /** Filled in from other fields on first use, so one game may have them before the other. */
  private static final Set<String> LAZY_FIELDS =
      Set.of(
          "GamePlayer.techAttachment",
          "ProductionFrontier.cachedRules",
          "RepairFrontier.cachedRules",
          "UnitAttachment.canNotBeTargetedBy",
          "UnitAttachment.canNotTarget",
          "UnitType.unitAttachment");

  private static final int MAX_DIFFERENCES = 200;
  private static final Map<Class<?>, List<Field>> fieldsByClass = new ConcurrentHashMap<>();

  private final Queue<Pair> toCompare = new ArrayDeque<>();
  private final Map<Object, Object> clientObjectByHostObject = new IdentityHashMap<>();
  private final Map<Object, Object> hostObjectByClientObject = new IdentityHashMap<>();
  private final List<String> differences = new ArrayList<>();

  private record Pair(String path, Object host, Object client) {}

  private GameDataComparison() {}

  /** Describes each difference by its path from the game data; empty if the games are equal. */
  static List<String> findDifferences(final GameData host, final GameData client) {
    final var comparison = new GameDataComparison();
    try (GameData.Unlocker ignored = host.acquireReadLock();
        GameData.Unlocker ignored2 = client.acquireReadLock()) {
      comparison.compareLater("", host, client);
      while (!comparison.toCompare.isEmpty() && comparison.differences.size() < MAX_DIFFERENCES) {
        comparison.compare(comparison.toCompare.remove());
      }
    }
    return comparison.differences;
  }

  private void compareLater(final String path, final Object host, final Object client) {
    toCompare.add(new Pair(path, host, client));
  }

  private void compare(final Pair pair) {
    final String path = pair.path;
    final Object host = pair.host;
    final Object client = pair.client;
    if (host == null || client == null) {
      if (host != client) {
        addDifference(path, host, client);
      }
    } else if (host instanceof Map<?, ?> hostMap && client instanceof Map<?, ?> clientMap) {
      compareMaps(path, hostMap, clientMap);
    } else if (host instanceof Multimap<?, ?> hostMap && client instanceof Multimap<?, ?> other) {
      compareMaps(path, hostMap.asMap(), other.asMap());
    } else if (host instanceof Set<?> hostSet && client instanceof Set<?> clientSet) {
      compareMaps(path, byKey(hostSet), byKey(clientSet));
    } else if (host instanceof Collection<?> hostItems
        && client instanceof Collection<?> clientItems
        && !isGameClass(host.getClass())) {
      compareLists(path, wrapNulls(hostItems), wrapNulls(clientItems));
    } else if (host instanceof Object[] hostItems && client instanceof Object[] clientItems) {
      compareLists(
          path, wrapNulls(Arrays.asList(hostItems)), wrapNulls(Arrays.asList(clientItems)));
    } else if (host instanceof CompositeChange hostChange
        && client instanceof CompositeChange clientChange) {
      // Over a relay, changes within changes are sent as one list
      compareLists(path, hostChange.flatten().getChanges(), clientChange.flatten().getChanges());
    } else if (host.getClass() != client.getClass()) {
      addDifference(path, host.getClass().getName(), client.getClass().getName());
    } else if (host instanceof Optional<?> hostValue && client instanceof Optional<?> other) {
      compareLater(path, hostValue.orElse(null), other.orElse(null));
    } else if (host instanceof Enum || !isGameClass(host.getClass())) {
      if (!Objects.deepEquals(host, client)) {
        addDifference(path, host, client);
      }
    } else if (!isPairedBefore(path, host, client)) {
      compareFields(path, host, client);
    }
  }

  /**
   * Two objects that stand for the same thing, eg: two copies of one unit, would drift apart later,
   * so each object must have one counterpart in the other game.
   */
  private boolean isPairedBefore(final String path, final Object host, final Object client) {
    final Object pairedClient = clientObjectByHostObject.putIfAbsent(host, client);
    final Object pairedHost = hostObjectByClientObject.putIfAbsent(client, host);
    if (host instanceof GameDataComponent
        && ((pairedClient != null && pairedClient != client)
            || (pairedHost != null && pairedHost != host))) {
      differences.add(path + ": one object in a game is two objects in the other: " + key(host));
    }
    return pairedClient != null;
  }

  private void compareFields(final String path, final Object host, final Object client) {
    if (host instanceof History hostHistory && client instanceof History clientHistory) {
      compareLater(path + ".root", hostHistory.getRoot(), clientHistory.getRoot());
    }
    if (host instanceof DefaultMutableTreeNode hostNode
        && client instanceof DefaultMutableTreeNode clientNode) {
      compareLater(path + ".title", hostNode.getUserObject(), clientNode.getUserObject());
      compareLists(
          path, Collections.list(hostNode.children()), Collections.list(clientNode.children()));
    }
    for (final Field field : fieldsByClass.computeIfAbsent(host.getClass(), this::findFields)) {
      try {
        final Object hostValue = field.get(host);
        final Object clientValue = field.get(client);
        if (!LAZY_FIELDS.contains(name(field)) || (hostValue != null && clientValue != null)) {
          compareLater(path + "." + field.getName(), hostValue, clientValue);
        }
      } catch (final IllegalAccessException e) {
        throw new IllegalStateException(e);
      }
    }
  }

  private List<Field> findFields(final Class<?> type) {
    final List<Field> fields = new ArrayList<>();
    for (Class<?> c = type; isGameClass(c); c = c.getSuperclass()) {
      for (final Field field : c.getDeclaredFields()) {
        if (!Modifier.isStatic(field.getModifiers())
            && !Modifier.isTransient(field.getModifiers())
            && !IGNORED_FIELDS.contains(name(field))) {
          field.setAccessible(true);
          fields.add(field);
        }
      }
    }
    return fields;
  }

  private static String name(final Field field) {
    return field.getDeclaringClass().getSimpleName() + "." + field.getName();
  }

  private static boolean isGameClass(final Class<?> type) {
    return type.getName().startsWith("games.strategy.")
        || type.getName().startsWith("org.triplea.");
  }

  private void compareLists(final String path, final List<?> host, final List<?> client) {
    final List<String> hostKeys = host.stream().map(GameDataComparison::key).toList();
    final List<String> clientKeys = client.stream().map(GameDataComparison::key).toList();
    if (!hostKeys.equals(clientKeys)) {
      addDifference(
          path, withoutCommonStart(hostKeys, clientKeys), withoutCommonStart(clientKeys, hostKeys));
      return;
    }
    for (int i = 0; i < host.size(); i++) {
      compareLater(path + "[" + i + " " + hostKeys.get(i) + "]", host.get(i), client.get(i));
    }
  }

  private static String withoutCommonStart(final List<String> keys, final List<String> others) {
    int start = 0;
    while (start < Math.min(keys.size(), others.size())
        && keys.get(start).equals(others.get(start))) {
      start++;
    }
    return keys.size() + " items, from #" + start + ": " + keys.subList(start, keys.size());
  }

  private void compareMaps(final String path, final Map<?, ?> host, final Map<?, ?> client) {
    final Map<String, Object> hostByKey = withStringKeys(host);
    final Map<String, Object> clientByKey = withStringKeys(client);
    if (!hostByKey.keySet().equals(clientByKey.keySet())) {
      final Set<String> onlyHost = new TreeSet<>(hostByKey.keySet());
      onlyHost.removeAll(clientByKey.keySet());
      final Set<String> onlyClient = new TreeSet<>(clientByKey.keySet());
      onlyClient.removeAll(hostByKey.keySet());
      addDifference(path + " keys", "only " + onlyHost, "only " + onlyClient);
    }
    hostByKey.forEach(
        (key, value) -> {
          if (clientByKey.containsKey(key)) {
            compareLater(path + "[" + key + "]", value, clientByKey.get(key));
          }
        });
  }

  private static Map<String, Object> withStringKeys(final Map<?, ?> map) {
    final Map<String, Object> result = new TreeMap<>();
    map.forEach((key, value) -> result.put(key(key), value));
    return result;
  }

  private static Map<String, Object> byKey(final Set<?> items) {
    final Map<String, Object> result = new TreeMap<>();
    items.forEach(item -> result.put(key(item), item));
    return result;
  }

  private static List<?> wrapNulls(final Collection<?> items) {
    return items.stream().map(item -> item == null ? "null" : item).toList();
  }

  /** Names an object in a way that is the same in both games. */
  private static String key(final Object o) {
    if (o instanceof Unit unit) {
      return unit.getType().getName() + " " + unit.getId();
    }
    if (o instanceof Named named) {
      return o.getClass().getSimpleName() + " " + named.getName();
    }
    if (o instanceof IAttachment attachment) {
      return attachment.getName() + " of " + key(attachment.getAttachedTo());
    }
    if (o instanceof Tuple<?, ?> tuple) {
      return "(" + key(tuple.getFirst()) + ", " + key(tuple.getSecond()) + ")";
    }
    if (o instanceof Object[] items) {
      return key(Arrays.asList(items));
    }
    if (o instanceof Collection<?> items && !isGameClass(o.getClass())) {
      return items.stream().map(GameDataComparison::key).toList().toString();
    }
    if (o == null || o instanceof Enum || !isGameClass(o.getClass())) {
      return String.valueOf(o);
    }
    if (o instanceof DefaultMutableTreeNode) {
      return o.getClass().getSimpleName() + " " + o;
    }
    return o.getClass().getSimpleName();
  }

  private void addDifference(final String path, final Object host, final Object client) {
    differences.add(path + ": host has " + shorten(host) + ", client has " + shorten(client));
  }

  private static String shorten(final Object o) {
    final String text = o instanceof String ? (String) o : key(o);
    return text.length() > 300 ? text.substring(0, 300) + "..." : text;
  }
}
