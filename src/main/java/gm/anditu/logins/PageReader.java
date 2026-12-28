package gm.anditu.logins;

import com.fasterxml.jackson.databind.JsonNode;
import gm.anditu.util.Web;
import gm.anditu.websites.Scrapling;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Reads one page of a website with the saved sign-in, without a browser. Claude gets the words, never the cookies. */
@Component
public class PageReader {
  private static final int MAX_TEXT = 12_000, MAX_BYTES = 2_000_000, MAX_FILE = 10_000_000, HOPS = 5;
  private static final Pattern PASSWORD_BOX = Pattern.compile("(?i)<input[^>]{0,500}?type\\s{0,9}=\\s{0,9}[\"']?password");
  private static final Pattern HREF = Pattern.compile("(?i)\\shref\\s*=\\s*[\"']([^\"'#][^\"']*)[\"']");
  private static final Set<String> SILENT = Set.of("script", "style", "svg", "noscript", "template", "head");
  private static final Set<String> BREAKS = Set.of("br", "/p", "/div", "/tr", "/li", "/h1", "/h2", "/h3", "/h4", "/h5", "/h6", "/table", "/option");
  private static final Pattern NUMBERED = Pattern.compile("&#(x?)([0-9a-fA-F]{1,6});");

  public record Page(int status, String location, String type, String body, byte[] file) {
    public Page(int status, String location, String type, String body) {
      this(status, location, type, body, null);
    }
  }

  /** A page's words, or a file such as a letter, with the name to save it under. */
  public record Read(boolean signedOut, String text, byte[] file, String name) {
    public Read(boolean signedOut, String text) {
      this(signedOut, text, null, null);
    }
  }

  private final Logins logins;
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NEVER).build();

  public PageReader(Logins logins) {
    this.logins = logins;
  }

  /** The full address for what was asked, a path or a whole address, or null when it is not on this website. */
  public static String address(Login l, String asked) {
    try {
      String base = "https://" + (l.landed().isEmpty() ? l.host() : l.landed()) + "/";
      String full = URI.create(base).resolve(asked.strip().replace(" ", "%20")).toString();
      return full.startsWith("https://") && l.covers(full) ? full : null;
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  // every hop is checked again, so a redirect can never carry the cookies to another website
  public Read read(Login l, String address) throws IOException {
    String url = address;
    for (int hop = 0; hop < HOPS; hop++) {
      if (!url.startsWith("https://") || !l.covers(url) || Scrapling.leadsInside(url)) return new Read(false, "that page leads to another website: " + url);
      URI uri = URI.create(url);
      Page page = get(uri, cookies(l, uri));
      if (page.status() >= 300 && page.status() < 400 && !page.location().isEmpty()) {
        url = uri.resolve(page.location()).toString();
        if (url.equals(l.url())) return new Read(true, "");
        continue;
      }
      if (page.status() == 401 || PASSWORD_BOX.matcher(page.body()).find()) return new Read(true, "");
      if (page.status() >= 400) return new Read(false, "the website answered with error " + page.status());
      if (page.file() != null) return file(url, page);
      String text = page.type().contains("html") ? text(page.body()) : page.body();
      return new Read(false, "Page " + url + "\n" + (text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) + "\n(cut off)" : text));
    }
    return new Read(false, "the website kept redirecting");
  }

  private static Read file(String url, Page page) {
    byte[] bytes = page.file();
    String kind = kind(bytes, page.type());
    if (kind == null) return new Read(false, "that address is a kind of file that is not fetched: " + page.type());
    if (bytes.length > MAX_FILE) return new Read(false, "that file is too big to send");
    String path = URI.create(url).getPath();
    String last = path.substring(path.lastIndexOf('/') + 1).replaceAll("\\.[A-Za-z0-9]{1,5}$", "").replaceAll("[^A-Za-z0-9_-]+", "-").replaceAll("^-+|-+$", "");
    if (last.isEmpty()) last = "file";
    return new Read(false, "", bytes, last.substring(0, Math.min(last.length(), 60)) + "." + kind);
  }

  // what the file really is, never what its address claims
  private static String kind(byte[] b, String type) {
    String start = new String(b, 0, Math.min(b.length, 8), StandardCharsets.ISO_8859_1);
    if (start.startsWith("%PDF")) return "pdf";
    if (start.startsWith("\u0089PNG")) return "png";
    if (start.startsWith("\u00ff\u00d8\u00ff")) return "jpg";
    if (start.startsWith("PK") && type.contains("wordprocessingml")) return "docx";
    if (start.startsWith("PK") && type.contains("spreadsheetml")) return "xlsx";
    return null;
  }

  private static boolean words(String type) {
    String t = type.toLowerCase(Locale.ROOT);
    return t.isEmpty() || t.startsWith("text/") || t.contains("json") || t.contains("javascript") || t.contains("/xml") || t.contains("+xml");
  }

  public Page get(URI uri, String cookie) throws IOException {
    var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30))
        .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64; rv:140.0) Gecko/20100101 Firefox/140.0").header("Accept", "text/html,application/json,application/pdf,*/*;q=0.5");
    if (!cookie.isEmpty()) request.header("Cookie", cookie);
    try {
      HttpResponse<java.io.InputStream> r = http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
      var limit = Web.closeAfter(r.body(), 30);
      try (var in = r.body()) {
        String type = r.headers().firstValue("content-type").orElse(""), location = r.headers().firstValue("location").orElse("");
        if (words(type)) return new Page(r.statusCode(), location, type, new String(in.readNBytes(MAX_BYTES), StandardCharsets.UTF_8));
        // one byte more than allowed, so a file that is too big is refused and never sent cut in half
        return new Page(r.statusCode(), location, type, "", in.readNBytes(MAX_FILE + 1));
      } finally {
        limit.cancel(false);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("stopped", e);
    }
  }

  /** The Cookie header a browser would send there, from the saved sign-in. */
  public String cookies(Login l, URI uri) throws IOException {
    var file = logins.sessions().resolve(l.file());
    if (!Files.exists(file)) return "";
    String host = uri.getHost().toLowerCase(), path = uri.getPath().isEmpty() ? "/" : uri.getPath();
    double now = System.currentTimeMillis() / 1000.0;
    List<String> found = new ArrayList<>();
    for (JsonNode c : Web.JSON.readTree(file.toFile()).path("cookies")) {
      String domain = c.path("domain").asText("").toLowerCase();
      boolean ours = domain.startsWith(".") ? host.endsWith(domain) || host.equals(domain.substring(1)) : host.equals(domain);
      double expires = c.path("expires").asDouble(-1);
      if (ours && path.startsWith(c.path("path").asText("/")) && (expires <= 0 || expires > now)) {
        found.add(c.path("name").asText() + "=" + c.path("value").asText());
      }
    }
    return String.join("; ", found);
  }

  /** The words on the page, with the addresses of its links so the next page can be asked for directly. */
  public static String text(String html) {
    String s = strip(html);
    s = NUMBERED.matcher(s).replaceAll(m -> {
      int code = Integer.parseInt(m.group(2), m.group(1).isEmpty() && m.group(2).matches("[0-9]+") ? 10 : 16);
      return Matcher.quoteReplacement(Character.isValidCodePoint(code) ? Character.toString(code) : " ");
    });
    s = s.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
    return s.replaceAll("[ \\t\\x0B\\f\\r]+", " ").replaceAll(" ?\n[ \n]*", "\n").strip();
  }

  // reads the page once from start to end: a pattern with .*? starts over at every "<" and takes minutes on a hostile page
  private static String strip(String html) {
    StringBuilder out = new StringBuilder();
    Set<String> neverClosed = new HashSet<>();
    String address = "";
    int at = 0;
    while (true) {
      int open = html.indexOf('<', at);
      if (open < 0) break;
      out.append(html, at, open);
      if (html.startsWith("<!--", open) && !neverClosed.contains("-->")) {
        int end = html.indexOf("-->", open + 4);
        if (end >= 0) {
          out.append(' ');
          at = end + 3;
          continue;
        }
        neverClosed.add("-->");
      }
      int close = html.indexOf('>', open);
      if (close < 0) {
        at = open;
        break;
      }
      String name = name(html, open + 1, close);
      at = close + 1;
      if (SILENT.contains(name) && !neverClosed.contains(name)) {
        int end = closing(html, name, at);
        if (end >= 0) at = end;
        else neverClosed.add(name);
      }
      if (name.equals("a")) {
        var href = HREF.matcher(html).region(open, Math.min(close, open + 4000));
        address = href.find() && !href.group(1).startsWith("javascript:") ? href.group(1).strip() : "";
      } else if (name.equals("/a") && !address.isEmpty()) {
        out.append(" [").append(address).append("] ");
        address = "";
      }
      out.append(name.equals("/td") || name.equals("/th") ? " | " : BREAKS.contains(name) ? "\n" : " ");
    }
    return out.append(html, at, html.length()).toString();
  }

  private static String name(String html, int from, int to) {
    int end = from;
    while (end < to && end - from < 12 && (Character.isLetterOrDigit(html.charAt(end)) || end == from && html.charAt(end) == '/')) end++;
    return html.substring(from, end).toLowerCase(Locale.ROOT);
  }

  /** Where the text goes on after </name>, or -1 when it is never closed. */
  private static int closing(String html, String name, int from) {
    for (int i = html.indexOf("</", from); i >= 0; i = html.indexOf("</", i + 2)) {
      if (!html.regionMatches(true, i + 2, name, 0, name.length())) continue;
      int end = html.indexOf('>', i);
      return end < 0 ? -1 : end + 1;
    }
    return -1;
  }
}
