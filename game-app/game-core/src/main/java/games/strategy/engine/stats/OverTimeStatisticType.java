package games.strategy.engine.stats;

import games.strategy.engine.data.Resource;
import games.strategy.engine.framework.I18n;
import lombok.RequiredArgsConstructor;

public interface OverTimeStatisticType {
  String getName();

  String getAxisLabel();

  @RequiredArgsConstructor
  enum PredefinedStatistics implements OverTimeStatisticType {
    TUV("calc.OverTimeStatisticType.tuv", "calc.OverTimeStatisticType.tuv.axis"),
    PRODUCTION(
        "calc.OverTimeStatisticType.production", "calc.OverTimeStatisticType.production.axis"),
    UNITS("calc.OverTimeStatisticType.units", "calc.OverTimeStatisticType.units.axis"),
    VC("calc.OverTimeStatisticType.victoryCities", "calc.OverTimeStatisticType.victoryCities.axis");

    private final String nameKey;
    private final String axisLabelKey;

    @Override
    public String getName() {
      return I18n.text(nameKey);
    }

    @Override
    public String getAxisLabel() {
      return I18n.text(axisLabelKey);
    }
  }

  @RequiredArgsConstructor
  class ResourceStatistic implements OverTimeStatisticType {

    private final Resource resource;

    @Override
    public String getName() {
      return I18n.text("calc.OverTimeStatisticType.resourceOverview", resource.getName());
    }

    @Override
    public String getAxisLabel() {
      return I18n.text("calc.OverTimeStatisticType.resource.axis", resource.getName());
    }
  }
}
