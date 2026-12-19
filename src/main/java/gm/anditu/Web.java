package gm.anditu;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;

/** Tiny HTTP helper on the JDK client. Errors name the host only, never the URL (Telegram puts the token in it). */
final class Web {
  static final ObjectMapper JSON = new ObjectMapper();
  private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

  private Web() {}

  static String get(String url, int seconds, String... headers) {
    return send(HttpRequest.newBuilder(URI.create(url)).GET(), seconds, headers);
  }

  static String post(String url, String json, String... headers) {
    var req = HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(json));
    return send(req, 20, headers);
  }

  private static String send(HttpRequest.Builder req, int seconds, String... headers) {
    for (int i = 0; i + 1 < headers.length; i += 2) req.header(headers[i], headers[i + 1]);
    try {
      var r = HTTP.send(req.timeout(Duration.ofSeconds(seconds)).build(), BodyHandlers.ofString());
      if (r.statusCode() >= 400) {
        String body = r.body().length() > 200 ? r.body().substring(0, 200) : r.body();
        throw new IllegalStateException(r.uri().getHost() + " " + r.statusCode() + ": " + body);
      }
      return r.body();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
