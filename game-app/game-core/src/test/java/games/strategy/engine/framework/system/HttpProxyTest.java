package games.strategy.engine.framework.system;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.settings.ClientSetting;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.util.List;
import org.apache.http.HttpHost;
import org.apache.http.client.methods.HttpGet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class HttpProxyTest extends AbstractClientSettingTestCase {
  private final ProxySelector defaultProxySelector = ProxySelector.getDefault();
  private final HttpGet request = new HttpGet("http://example.com");

  @AfterEach
  void restoreDefaultProxySelector() {
    ProxySelector.setDefault(defaultProxySelector);
  }

  @Test
  void requestUsesTheProxyFromTheSettings() {
    ClientSetting.proxyHost.setValue("proxy.example.com");
    ClientSetting.proxyPort.setValue(8080);

    HttpProxy.addProxy(request);

    assertThat(request.getConfig().getProxy()).isEqualTo(new HttpHost("proxy.example.com", 8080));
  }

  @Test
  void requestHasTimeLimitsWithoutProxy() {
    HttpProxy.addProxy(request);

    assertThat(request.getConfig().getProxy()).isNull();
    assertThat(request.getConfig().getConnectTimeout()).isPositive();
    assertThat(request.getConfig().getSocketTimeout()).isPositive();
  }

  @Test
  void systemProxyIsStillFoundOnTheSecondUpdate() {
    ProxySelector.setDefault(
        new ProxySelector() {
          @Override
          public List<Proxy> select(final URI uri) {
            return List.of(
                new Proxy(
                    Proxy.Type.HTTP,
                    InetSocketAddress.createUnresolved("system.example.com", 3128)));
          }

          @Override
          public void connectFailed(
              final URI uri, final SocketAddress address, final IOException e) {}
        });

    HttpProxy.updateSystemProxy();
    HttpProxy.updateSystemProxy();

    assertThat(ClientSetting.proxyHost.getValue()).hasValue("system.example.com");
    assertThat(ClientSetting.proxyPort.getValue()).hasValue(3128);
  }
}
