package games.strategy.engine.framework;

/**
 * Whether to open a save whose map is installed in another version than the one that the game was
 * started on. The game can then differ from the one that was saved, or fail to open. This also
 * decides about a game that differs because the engine changed.
 */
public enum OtherMapVersion {
  /** For a network game: everybody has to have the same map. */
  REFUSED,
  /** For a save, if the player wants to try. */
  ACCEPTED
}
