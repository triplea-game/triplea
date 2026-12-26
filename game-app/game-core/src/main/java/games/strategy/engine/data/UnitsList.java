package games.strategy.engine.data;

import java.io.IOException;
import java.io.ObjectOutputStream;
import java.io.Serial;
import java.io.Serializable;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A keyed collection of {@link Unit}s. It has a lock of its own, because the lock of the {@link
 * GameData} doesn't guard it: delegates create units without holding that one, while messages from
 * other nodes name units on other threads.
 */
public class UnitsList implements Serializable, Iterable<Unit> {
  private static final long serialVersionUID = -3134052492257867416L;

  // TODO - fix this, all units are never gcd
  private final Map<UUID, Unit> allUnits = new HashMap<>();

  UnitsList() {}

  public synchronized Unit get(final UUID id) {
    return allUnits.get(id);
  }

  public synchronized void put(final Unit unit) {
    allUnits.put(unit.getId(), unit);
  }

  /** Gets a copy of all units currently in the game. */
  public synchronized Collection<Unit> getUnits() {
    return List.copyOf(allUnits.values());
  }

  @Override
  public Iterator<Unit> iterator() {
    return getUnits().iterator();
  }

  /** Writes a copy, so that units can be added while the whole game is being written. */
  @Serial
  private void writeObject(final ObjectOutputStream out) throws IOException {
    final ObjectOutputStream.PutField fields = out.putFields();
    synchronized (this) {
      fields.put("allUnits", new HashMap<>(allUnits));
    }
    out.writeFields();
  }
}
