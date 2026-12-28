package games.strategy.engine.framework.map.listing;

import feign.FeignException;
import games.strategy.triplea.settings.ClientSetting;
import java.util.List;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import org.triplea.domain.data.SystemIdLoader;
import org.triplea.http.client.ClientIdentifiers;
import org.triplea.http.client.lobby.maps.listing.MapDownloadItem;
import org.triplea.http.client.maps.listing.MapsClient;

@UtilityClass
@Slf4j
public class MapListingFetcher {
  /** Fetches the full listing of maps that are available for download. */
  public static List<MapDownloadItem> getMapDownloadList() {
    final var serverUri = ClientSetting.lobbyUri.getValueOrThrow();
    try {
      return MapsClient.newClient(
              serverUri,
              ClientIdentifiers.builder().systemId(SystemIdLoader.load().getValue()).build())
          .fetchMapListing()
          .getMaps();
    } catch (FeignException e) {
      // The thread is interrupted if the user cancelled, who then needs no error message.
      if (!Thread.currentThread().isInterrupted()) {
        log.warn(
"""
Failed to download the list of available maps from TripleA servers.
You can download the needed maps manually into your TripleA maps subfolder from https://github.com/triplea-maps/""",
            e);
      }
      return List.of();
    }
  }
}
