package games.strategy.engine.framework.system;

import com.google.common.base.Strings;
import games.strategy.triplea.settings.ClientSetting;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;
import org.apache.http.HttpHost;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.HttpRequestBase;

/** Provides methods to configure the proxy to use for HTTP requests. */
@Slf4j
public final class HttpProxy {
  private static final int CONNECT_TIMEOUT_MS = 20_000;

  /** The longest pause between two packets, not the time for the whole response. */
  private static final int SOCKET_TIMEOUT_MS = 60_000;

  /** Kept because the first lookup clears Java's default selector. */
  private static @Nullable ProxySelector systemProxySelector;

  private HttpProxy() {}

  /**
   * Set of possible proxy options. Users can change between these via settings. System preferences
   * will load proxy settings from the OS.
   */
  public enum ProxyChoice {
    NONE,
    USE_SYSTEM_SETTINGS,
    USE_USER_PREFERENCES
  }

  public static boolean isUsingSystemProxy() {
    return ClientSetting.proxyChoice.getValueOrThrow().equals(ProxyChoice.USE_SYSTEM_SETTINGS);
  }

  /** Get the latest system proxy settings and apply them. */
  public static void updateSystemProxy() {
    final Optional<InetSocketAddress> address = getSystemProxy();
    final @Nullable String host;
    final @Nullable Integer port;
    if (address.isEmpty()) {
      host = null;
      port = null;
    } else {
      host = Strings.nullToEmpty(address.get().getHostName()).trim();
      port = host.isEmpty() ? null : address.get().getPort();
    }

    ClientSetting.proxyHost.setValue(host);
    ClientSetting.proxyPort.setValue(port);
    ClientSetting.flush();
  }

  private static Optional<InetSocketAddress> getSystemProxy() {
    // this property is temporarily needed to turn on proxying
    SystemProperties.setJavaNetUseSystemProxies("true");
    try {
      if (systemProxySelector == null) {
        systemProxySelector = ProxySelector.getDefault();
      }
      if (systemProxySelector != null) {
        // TODO: if we switch to HTTPS, we will potentially need an https URL, proxies can very by
        // protocol.
        final String anyUrlThatShouldAvailable = "http://sourceforge.net/";
        final List<Proxy> proxyList =
            systemProxySelector.select(new URI(anyUrlThatShouldAvailable));
        ProxySelector.setDefault(null);
        if (proxyList != null && !proxyList.isEmpty()) {
          final Proxy proxy = proxyList.get(0);
          final InetSocketAddress address = (InetSocketAddress) proxy.address();
          return Optional.ofNullable(address);
        }
      }
    } catch (final Exception e) {
      log.error("Failed to get system HTTP proxy", e);
    } finally {
      SystemProperties.setJavaNetUseSystemProxies("false");
    }
    return Optional.empty();
  }

  /** Sets time limits on the request, and the proxy if there is one. */
  public static void addProxy(final HttpRequestBase request) {
    final RequestConfig.Builder config =
        RequestConfig.custom()
            .setConnectTimeout(CONNECT_TIMEOUT_MS)
            .setSocketTimeout(SOCKET_TIMEOUT_MS);
    if (ClientSetting.proxyHost.isSet() && ClientSetting.proxyPort.isSet()) {
      config.setProxy(
          new HttpHost(
              ClientSetting.proxyHost.getValueOrThrow(),
              ClientSetting.proxyPort.getValueOrThrow()));
    }
    request.setConfig(config.build());
  }
}
