package games.strategy.triplea.odds.calculator;

import games.strategy.engine.data.Unit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/** What the transports on the map carry, to load the calculator's stand-ins for them the same. */
record TransportLoads(List<List<Unit>> lightestFirst) {

  static TransportLoads of(final Collection<Unit> transports, final Collection<Unit> cargo) {
    return new TransportLoads(
        transports.stream()
            .map(transport -> transport.getTransporting(cargo))
            .sorted(Comparator.comparingInt(List::size))
            .toList());
  }

  /**
   * Creates temporary cargo aboard {@code standIns}. Transports added by hand are empty, and
   * transports taken away are the emptiest ones.
   */
  List<Unit> loadOnto(final List<Unit> standIns) {
    final List<Unit> cargo = new ArrayList<>();
    final int empty = standIns.size() - lightestFirst.size();
    for (int i = Math.max(0, empty); i < standIns.size(); i++) {
      for (final Unit unit : lightestFirst.get(i - empty)) {
        final Unit copy = unit.getType().createTemp(1, unit.getOwner()).getFirst();
        copy.setTransportedBy(standIns.get(i));
        cargo.add(copy);
      }
    }
    return cargo;
  }
}
