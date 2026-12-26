package games.strategy.engine.vault;

import games.strategy.net.INode;
import java.io.Serializable;
import lombok.EqualsAndHashCode;

/** Uniquely identifies a cryptographic vault used to store random numbers on a particular node. */
@EqualsAndHashCode
public class VaultId implements Serializable {
  private static final long serialVersionUID = 8863728184933393296L;
  private static long currentId;

  private final INode generatedOn;
  // this is a unique and monotone increasing id
  // unique in this vm
  private final long uniqueId;

  VaultId(final INode generatedOn) {
    this(generatedOn, getNextId());
  }

  private VaultId(final INode generatedOn, final long uniqueId) {
    this.generatedOn = generatedOn;
    this.uniqueId = uniqueId;
  }

  /** Returns the id of a value that another node has locked. */
  public static VaultId of(final INode generatedOn, final long number) {
    return new VaultId(generatedOn, number);
  }

  private static synchronized long getNextId() {
    return currentId++;
  }

  /** Tells this value from the others of its node. */
  public long getNumber() {
    return uniqueId;
  }

  INode getGeneratedOn() {
    return generatedOn;
  }

  @Override
  public String toString() {
    return "VaultId generated on: " + generatedOn.getName() + " number: " + uniqueId;
  }
}
