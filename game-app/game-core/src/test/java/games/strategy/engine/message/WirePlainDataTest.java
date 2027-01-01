package games.strategy.engine.message;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GameDataComponent;
import games.strategy.engine.message.wire.SavedJson;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.triplea.http.client.web.socket.messages.MessageType;

/**
 * Messages hold plain data only: texts, numbers, flags, and lists, maps or small classes of those.
 * A unit, a territory or a change is written as what the receiver needs to find or create it in its
 * own game, never as the object itself.
 */
class WirePlainDataTest {
  private static final Set<Class<?>> PLAIN_TYPES =
      Set.of(
          String.class,
          boolean.class,
          Boolean.class,
          int.class,
          Integer.class,
          long.class,
          double.class,
          int[].class,
          // JSON of a saver, which refuses labels and fields that it doesn't know
          SavedJson.class);

  private static final Set<Class<?>> COLLECTIONS = Set.of(Collection.class, List.class, Set.class);

  /** Carry a whole game as bytes. */
  private static final Set<String> WHOLE_GAMES =
      Set.of(
          "client.doneSelectingPlayers", "observer.joinGameRequest", "server.getSavedGameResponse");

  /** Go away together with the bots. */
  private static final Set<String> FOR_BOTS =
      Set.of(
          "gameSetup.changeToGameSaveRequest",
          "gameSetup.changeToGameOptionsRequest",
          "gameSetup.getGameOptionsResponse");

  @Test
  void messagesHoldPlainDataOnly() {
    final Map<String, String> notPlain = new TreeMap<>();
    for (final MessageType<?> type : WireMessageTypes.findAll()) {
      findProblem(type.getPayloadType(), "", new HashSet<>())
          .ifPresent(problem -> notPlain.put(type.getMessageTypeId(), problem));
    }

    assertThat(notPlain.keySet()).containsAll(WHOLE_GAMES).containsAll(FOR_BOTS);
    notPlain.keySet().removeAll(WHOLE_GAMES);
    notPlain.keySet().removeAll(FOR_BOTS);
    assertThat(notPlain).as("message -> its first field that is not plain data").isEmpty();
  }

  /** Looks at the types of the fields of {@code type}, and of the fields of those. */
  private static Optional<String> findProblem(
      final Class<?> type, final String path, final Set<Class<?>> visited) {
    if (!visited.add(type)) {
      return Optional.empty();
    }
    return Stream.<Class<?>>iterate(type, c -> c != null && c != Object.class, Class::getSuperclass)
        .flatMap(c -> Stream.of(c.getDeclaredFields()))
        .filter(field -> !Modifier.isStatic(field.getModifiers()))
        .flatMap(
            field ->
                findProblem(field.getGenericType(), path + "." + field.getName(), visited).stream())
        .findFirst();
  }

  private static Optional<String> findProblem(
      final Type type, final String path, final Set<Class<?>> visited) {
    if (type instanceof ParameterizedType generic) {
      final Type[] parameters = generic.getActualTypeArguments();
      if (COLLECTIONS.contains(generic.getRawType())) {
        return findProblem(parameters[0], path + "[]", visited);
      }
      if (generic.getRawType() == Map.class
          && (parameters[0] == String.class || parameters[0] == Integer.class)) {
        return findProblem(parameters[1], path + "{}", visited);
      }
    }
    if (type instanceof Class<?> c && PLAIN_TYPES.contains(c)) {
      return Optional.empty();
    }
    return type instanceof Class<?> c && isValueClass(c)
        ? findProblem(c, path, visited)
        : Optional.of(path.substring(1) + ": " + type.getTypeName());
  }

  /** Whether the class may be a small class of plain fields. */
  private static boolean isValueClass(final Class<?> type) {
    return Stream.of("games.strategy.", "org.triplea.").anyMatch(type.getName()::startsWith)
        && !Modifier.isAbstract(type.getModifiers())
        && !type.isEnum()
        && !GameDataComponent.class.isAssignableFrom(type)
        && type != GameData.class;
  }
}
