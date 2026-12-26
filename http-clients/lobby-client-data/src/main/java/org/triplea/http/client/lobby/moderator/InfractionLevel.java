package org.triplea.http.client.lobby.moderator;

/** How bad a player's behavior was. The lobby server decides the penalty for each level. */
public enum InfractionLevel {
  /** EG: spam, attention-seeking. */
  NUISANCE,
  /** EG: hounding someone, defending Nazism "as a question". */
  HOSTILE,
  /** EG: praising Nazis, slurs, threats. */
  OUT
}
