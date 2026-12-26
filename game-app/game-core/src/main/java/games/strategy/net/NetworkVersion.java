package games.strategy.net;

import java.util.Map;
import lombok.experimental.UtilityClass;
import org.jetbrains.annotations.NonNls;

/**
 * Tells which versions of the game can play with each other: those that have the same number here.
 */
@UtilityClass
public class NetworkVersion {
  /**
   * Increase this for a change to what hosts and clients send each other that the other side must
   * know about, eg: a changed method of a remote interface.
   */
  public static final int CURRENT = 1;

  @NonNls private static final String PROPERTY = "Network Version";

  /** Versions of the game that don't send a number all speak version 1. */
  public static final int UNSPECIFIED = 1;

  public static void addTo(final Map<String, String> properties) {
    properties.put(PROPERTY, String.valueOf(CURRENT));
  }

  /** Reads what {@link #addTo} added on the other side. */
  public static int readFrom(final Map<String, String> properties) {
    final String version = properties.get(PROPERTY);
    return version != null && version.matches("\\d{1,9}") ? Integer.parseInt(version) : UNSPECIFIED;
  }
}
