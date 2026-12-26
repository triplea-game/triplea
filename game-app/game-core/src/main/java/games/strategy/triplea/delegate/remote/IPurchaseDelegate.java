package games.strategy.triplea.delegate.remote;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.ProductionRule;
import games.strategy.engine.data.RepairRule;
import games.strategy.engine.data.Unit;
import games.strategy.engine.message.GameMessage;
import games.strategy.engine.message.GameMessageType;
import games.strategy.engine.message.RemoteActionCode;
import games.strategy.engine.message.SenderRule;
import games.strategy.engine.message.wire.EntityRef;
import games.strategy.engine.message.wire.ErrorResponse;
import games.strategy.engine.message.wire.WireNames;
import games.strategy.net.Messengers;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import lombok.AllArgsConstructor;
import org.triplea.java.collections.IntegerMap;

/** Logic for purchasing and repairing units. */
public interface IPurchaseDelegate extends IAbstractForumPosterDelegate {
  static void registerHandlers(final Messengers messengers, final GameData gameData) {
    messengers.registerMessageHandler(
        PurchaseRequest.TYPE,
        (final PurchaseRequest request, final IPurchaseDelegate delegate) ->
            new ErrorResponse(delegate.purchase(request.getProductionRules(gameData))));
    messengers.registerMessageHandler(
        PurchaseRepairRequest.TYPE,
        (final PurchaseRepairRequest request, final IPurchaseDelegate delegate) ->
            new ErrorResponse(delegate.purchaseRepair(request.getRepairs(gameData))));
  }

  /**
   * Purchases the specified units.
   *
   * @param productionRules - units maps ProductionRule -> count.
   * @return null if units bought, otherwise an error message
   */
  @RemoteActionCode(10)
  @Nullable
  String purchase(IntegerMap<ProductionRule> productionRules);

  class PurchaseRequest implements GameMessage {
    public static final GameMessageType<PurchaseRequest> TYPE =
        GameMessageType.of("purchase.purchaseRequest", SenderRule.ON_TURN, PurchaseRequest.class);

    private final Map<String, Integer> productionRules;

    public PurchaseRequest(final IntegerMap<ProductionRule> productionRules) {
      this.productionRules = WireNames.of(productionRules);
    }

    private IntegerMap<ProductionRule> getProductionRules(final GameData gameData) {
      return WireNames.resolve(
          productionRules, gameData.getProductionRuleList()::getProductionRule);
    }
  }

  /** Returns an error code, or null if all is good. */
  @RemoteActionCode(11)
  @Nullable
  String purchaseRepair(Map<Unit, IntegerMap<RepairRule>> productionRules);

  class PurchaseRepairRequest implements GameMessage {
    public static final GameMessageType<PurchaseRepairRequest> TYPE =
        GameMessageType.of(
            "purchase.purchaseRepairRequest", SenderRule.ON_TURN, PurchaseRepairRequest.class);

    private final List<UnitRepair> repairs;

    public PurchaseRepairRequest(final Map<Unit, IntegerMap<RepairRule>> repairs) {
      this.repairs =
          repairs.entrySet().stream()
              .map(
                  repair ->
                      new UnitRepair(
                          EntityRef.of(repair.getKey()), WireNames.of(repair.getValue())))
              .toList();
    }

    private Map<Unit, IntegerMap<RepairRule>> getRepairs(final GameData gameData) {
      final Map<Unit, IntegerMap<RepairRule>> result = new HashMap<>();
      repairs.forEach(
          repair ->
              result.put(
                  repair.unit.resolveUnit(gameData),
                  WireNames.resolve(repair.repairRules, gameData.getRepairRules()::getRepairRule)));
      return result;
    }

    /** How often each repair rule is bought for a unit. */
    @AllArgsConstructor
    private static final class UnitRepair {
      private final EntityRef unit;
      private final Map<String, Integer> repairRules;
    }
  }

  @RemoteActionCode(14)
  @Override
  void setHasPostedTurnSummary(boolean hasPostedTurnSummary);
}
