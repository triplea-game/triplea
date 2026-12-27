package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.RelationshipType;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.RemoteName;
import games.strategy.engine.message.json.MessageRefusedException;
import games.strategy.engine.message.wire.ErrorResponse;
import games.strategy.engine.message.wire.VoidAck;
import games.strategy.net.Messengers;
import games.strategy.triplea.delegate.TechAdvance;
import java.util.Collection;
import org.triplea.java.collections.IntegerMap;
import org.triplea.util.Triple;

/** Sends the edits of a player as messages. */
class EditDelegateMessages extends DelegateMessages implements IEditDelegate {
  EditDelegateMessages(
      final RemoteName delegate, final Messengers messengers, final GameData gameData) {
    super(delegate, messengers, gameData);
  }

  @Override
  public void setEditMode(final boolean editMode) {
    ask(new SetEditModeRequest(editMode), VoidAck.TYPE);
  }

  @Override
  public String removeUnits(final Territory t, final Collection<Unit> units) {
    return edit(new RemoveUnitsRequest(t, units));
  }

  @Override
  public String addUnits(final Territory t, final Collection<Unit> units) {
    return edit(new AddUnitsRequest(t, units));
  }

  @Override
  public String changeTerritoryOwner(final Territory t, final GamePlayer player) {
    return edit(new ChangeTerritoryOwnerRequest(t, player));
  }

  @Override
  public String changeResource(
      final GamePlayer player, final String resourceName, final int newTotal) {
    return edit(new ChangeResourceRequest(player, resourceName, newTotal));
  }

  @Override
  public String addTechAdvance(final GamePlayer player, final Collection<TechAdvance> advance) {
    return edit(new AddTechAdvanceRequest(player, advance));
  }

  @Override
  public String removeTechAdvance(final GamePlayer player, final Collection<TechAdvance> advance) {
    return edit(new RemoveTechAdvanceRequest(player, advance));
  }

  @Override
  public String changeUnitHitDamage(
      final IntegerMap<Unit> unitDamageMap, final Territory territory) {
    return edit(new ChangeUnitHitDamageRequest(unitDamageMap, territory));
  }

  @Override
  public String changeUnitBombingDamage(
      final IntegerMap<Unit> unitDamageMap, final Territory territory) {
    return edit(new ChangeUnitBombingDamageRequest(unitDamageMap, territory));
  }

  @Override
  public String addComment(final String message) {
    return edit(new AddCommentRequest(message));
  }

  @Override
  public String changePoliticalRelationships(
      final Collection<Triple<GamePlayer, GamePlayer, RelationshipType>> relationshipChanges) {
    return edit(new ChangePoliticalRelationshipsRequest(relationshipChanges));
  }

  private String edit(final GameMessage request) {
    try {
      return ask(request, ErrorResponse.TYPE).getError();
    } catch (final RuntimeException e) {
      if (e.getCause() instanceof MessageRefusedException) {
        // The step ended a moment before
        return "You can only do this during your turn";
      }
      throw e;
    }
  }
}
