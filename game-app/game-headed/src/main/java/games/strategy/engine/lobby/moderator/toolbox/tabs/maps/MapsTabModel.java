package games.strategy.engine.lobby.moderator.toolbox.tabs.maps;

import games.strategy.engine.framework.I18n;
import java.util.List;
import javax.annotation.Nonnull;
import lombok.Builder;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.triplea.http.client.GenericServerResponse;
import org.triplea.http.client.lobby.maps.admin.MapTagMetaData;
import org.triplea.http.client.lobby.maps.admin.UpdateMapTagRequest;
import org.triplea.http.client.lobby.maps.listing.MapDownloadItem;
import org.triplea.http.client.maps.admin.MapTagAdminClient;
import org.triplea.http.client.maps.listing.MapsClient;

@Slf4j
public class MapsTabModel {
  @Nonnull private final MapsClient mapsClient;
  @Nonnull private final MapTagAdminClient mapTagAdminClient;

  @Setter private MapsTabUi mapsTabUi;

  @Builder
  public MapsTabModel(
      @Nonnull final MapsClient mapsClient, @Nonnull final MapTagAdminClient mapTagAdminClient) {
    this.mapsClient = mapsClient;
    this.mapTagAdminClient = mapTagAdminClient;
  }

  /** Queries server for the list of known maps. */
  List<MapDownloadItem> fetchMapsList() {
    return List.of();
    //    try {
    //      return mapsClient.fetchMapListing();
    //    } catch (FeignException e) {
    //      log.warn("Failed to download the list of available maps from TripleA servers.", e);
    //      return List.of();
    //    }
  }

  /** Queries server for the set of available tag names mapped to their allowed values. */
  List<MapTagMetaData> fetchAllowedMapTagValues() {
    return List.of();
    //    return mapTagAdminClient.fetchAllowedMapTagValues().stream()
    //        .sorted(Comparator.comparing(MapTagMetaData::getDisplayOrder))
    //        .collect(Collectors.toList());
  }

  /** Sends a request to server to update a map tag to a new value. */
  void updateMapTag(
      final String mapName, final MapTagMetaData mapTagMetaData, final String tagValue) {
    try {
      final GenericServerResponse serverResponse =
          mapTagAdminClient.updateMapTag(
              UpdateMapTagRequest.builder()
                  .mapName(mapName)
                  .tagName(mapTagMetaData.getTagName())
                  .newTagValue(tagValue)
                  .build());
      mapsTabUi.showMessage(
          String.format(
              "%s: %s",
              serverResponse.isSuccess()
                  ? I18n.text("lobby.MapsTabModel.success")
                  : I18n.text("lobby.MapsTabModel.error"),
              serverResponse.getMessage()));
    } catch (final Exception e) {
      mapsTabUi.showMessage(I18n.text("lobby.MapsTabModel.errorDetail", e));
    }
  }
}
