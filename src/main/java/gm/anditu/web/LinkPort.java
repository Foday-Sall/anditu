package gm.anditu.web;

import org.apache.catalina.connector.Connector;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.stereotype.Component;

/** A second door into the server, for the dashboard link only. What arrives here sees the dashboard and nothing else. */
@Component
public class LinkPort implements WebServerFactoryCustomizer<TomcatServletWebServerFactory> {
  private final Connector connector = new Connector();

  @Override
  public void customize(TomcatServletWebServerFactory factory) {
    connector.setPort(0); // any free port: only our own cloudflared needs to know it
    connector.setProperty("address", "127.0.0.1");
    factory.addAdditionalTomcatConnectors(connector);
  }

  public int number() {
    return connector.getLocalPort();
  }
}
