package games.strategy.engine.message.json;

import static com.google.common.base.Preconditions.checkNotNull;

import java.io.Serializable;

/** A message indicating someone now has an implementor for an end point. */
public record HasEndPointImplementor(String endPointName) implements Serializable {
  public HasEndPointImplementor {
    checkNotNull(endPointName);
  }
}
