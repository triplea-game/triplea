package games.strategy.triplea.delegate.data;

import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.battle.IBattle;
import games.strategy.triplea.delegate.battle.IBattle.BattleType;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import lombok.AccessLevel;
import lombok.Getter;

/**
 * Sent by the battle delegate to the game player to indicate which battles are left to be fought.
 */
@Getter
public class BattleListing implements Serializable {
  private static final long serialVersionUID = 2700129486225793827L;
  private final Map<BattleType, Collection<Territory>> battlesMap;

  // null when it comes from a host with an older version
  @Getter(AccessLevel.NONE)
  private final @Nullable Map<BattleType, Map<Territory, Territory>> foughtFirst;

  // null when it comes from a host with an older version
  @Getter(AccessLevel.NONE)
  private final @Nullable Map<Territory, Collection<Unit>> bombardingUnits;

  /**
   * Creates new BattleListing.
   *
   * @param battles battles to list
   * @param mustBeFoughtFirst the battles that the given one has to wait for
   */
  public BattleListing(
      final Set<IBattle> battles, final Function<IBattle, Collection<IBattle>> mustBeFoughtFirst) {
    this.battlesMap = new EnumMap<>(BattleType.class);
    this.foughtFirst = new EnumMap<>(BattleType.class);
    this.bombardingUnits = new HashMap<>();
    battles.stream()
        .filter(b -> !b.isEmpty())
        .forEach(
            b -> {
              Collection<Territory> territories = battlesMap.get(b.getBattleType());
              if (territories == null) {
                territories = new HashSet<>();
              }
              territories.add(b.getTerritory());
              battlesMap.put(b.getBattleType(), territories);
              if (b.getBattleType() == BattleType.NORMAL && !b.getBombardingUnits().isEmpty()) {
                bombardingUnits.put(b.getTerritory(), new ArrayList<>(b.getBombardingUnits()));
              }
              mustBeFoughtFirst.apply(b).stream()
                  .findFirst()
                  .ifPresent(
                      first ->
                          foughtFirst
                              .computeIfAbsent(b.getBattleType(), type -> new HashMap<>())
                              .put(b.getTerritory(), first.getTerritory()));
            });
  }

  public Set<Territory> getNormalBattlesIncludingAirBattles() {
    return getBattlesWith(b -> !b.isBombingRun());
  }

  public Set<Territory> getStrategicBombingRaidsIncludingAirBattles() {
    return getBattlesWith(BattleType::isBombingRun);
  }

  private Set<Territory> getBattlesWith(Predicate<BattleType> predicate) {
    final Set<Territory> territories = new HashSet<>();
    for (final Entry<BattleType, Collection<Territory>> entry : battlesMap.entrySet()) {
      if (predicate.test(entry.getKey())) {
        territories.addAll(entry.getValue());
      }
    }
    return territories;
  }

  /** Where another battle has to be fought before the given one can be. */
  public Optional<Territory> getFoughtFirst(final BattleType type, final Territory territory) {
    return Optional.ofNullable(foughtFirst)
        .map(battles -> battles.get(type))
        .map(battles -> battles.get(territory));
  }

  /** The ships that support the battle on land in the given territory. */
  public Collection<Unit> getBombardingUnits(final Territory territory) {
    return bombardingUnits == null ? List.of() : bombardingUnits.getOrDefault(territory, List.of());
  }

  public boolean isEmpty() {
    return battlesMap.isEmpty();
  }

  public void forEachBattle(BiConsumer<? super BattleType, ? super Territory> action) {
    for (final Entry<BattleType, Collection<Territory>> battleTypeCollection :
        battlesMap.entrySet()) {
      final BattleType battleType = battleTypeCollection.getKey();
      for (final Territory territory : battleTypeCollection.getValue()) {
        action.accept(battleType, territory);
      }
    }
  }
}
