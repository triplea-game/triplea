package games.strategy.triplea.delegate;

import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

class PlaceExtendedDelegateState implements Serializable {
  private static final long serialVersionUID = -4926754941623641735L;

  Serializable superState;
  // add other variables here:
  Map<Territory, Collection<Unit>> produced = new HashMap<>();
  List<UndoablePlacement> placements = new ArrayList<>();
}
