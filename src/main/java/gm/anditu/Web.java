package gm.anditu;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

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

  /** multipart/form-data upload; the file is streamed from disk. */
  static String upload(String url, Map<String, String> fields, String fileField, Path file, String... headers) throws IOException {
    String edge = "anditu" + UUID.randomUUID();
    StringBuilder head = new StringBuilder();
    fields.forEach((k, v) -> head.append("--").append(edge).append("\r\nContent-Disposition: form-data; name=\"").append(k)
        .append("\"\r\n\r\n").append(v).append("\r\n"));
    String name = file.getFileName().toString().replaceAll("[\"\\r\\n]", "_");
    head.append("--").append(edge).append("\r\nContent-Disposition: form-data; name=\"").append(fileField)
        .append("\"; filename=\"").append(name).append("\"\r\nContent-Type: application/octet-stream\r\n\r\n");
    var body = HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(head.toString()),
        HttpRequest.BodyPublishers.ofFile(file), HttpRequest.BodyPublishers.ofString("\r\n--" + edge + "--\r\n"));
    var req = HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "multipart/form-data; boundary=" + edge).POST(body);
    return send(req, 120, headers);
  }

  /** Streams to disk and stops at the limit, so a huge file cannot fill memory or the VPS. */
  static void download(String url, Path to, long maxBytes, String... headers) throws IOException {
    var req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60));
    for (int i = 0; i + 1 < headers.length; i += 2) req.header(headers[i], headers[i + 1]);
    try {
      var r = HTTP.send(req.build(), BodyHandlers.ofInputStream());
      try (var body = r.body(); var out = Files.newOutputStream(to)) {
        if (r.statusCode() >= 400) throw new IOException("status " + r.statusCode());
        byte[] buffer = new byte[64 * 1024];
        long total = 0;
        for (int n; (n = body.read(buffer)) != -1; out.write(buffer, 0, n)) {
          if ((total += n) > maxBytes) throw new IOException("file too big");
        }
      } catch (IOException e) {
        Files.deleteIfExists(to);
        throw e;
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException(e);
    }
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
