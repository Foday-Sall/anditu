package gm.anditu.websites;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.StringJoiner;

/** What the gate needs to know about Scrapling's tools, the ones that read web pages. */
public final class Scrapling {
  public static final String PREFIX = "mcp__ScraplingServer__";
  public static final Path INSTALLED = Path.of("reader/bin/scrapling-mcp");
  private static final Set<String> FETCH = Set.of("make_request", "session_make_request", "browser_fetch_once", "browser_fetch");
  // these only look at what an approved fetch already opened
  private static final Set<String> LOOK = Set.of("list_sessions", "close_session", "browser_open", "open_request_session",
      "browser_extract", "browser_screenshot", "browser_observe", "browser_network_requests", "browser_network_request");

  public enum Kind { LOOK, READ, ACT }

  private Scrapling() {}

  public static boolean installed() {
    return Files.isExecutable(INSTALLED);
  }

  // anything that sends data, clicks, runs a script or changes where the browser is, is asked every time
  public static Kind kind(String tool, JsonNode in) {
    String name = tool.substring(PREFIX.length());
    for (String risky : new String[] {"cdp_url", "proxy", "additional_args"}) {
      if (!in.path(risky).asText("").isEmpty() || in.path(risky).size() > 0) return Kind.ACT;
    }
    if (LOOK.contains(name)) return Kind.LOOK;
    if (!FETCH.contains(name)) return Kind.ACT;
    boolean sends = !in.path("method").asText("GET").equalsIgnoreCase("GET") || in.hasNonNull("data") || in.hasNonNull("json");
    return sends ? Kind.ACT : Kind.READ;
  }

  /** What a tool is about to do, in everyday words read from its real input, never from Claude's description. */
  public static String describe(String tool, JsonNode in) {
    return switch (tool.substring(PREFIX.length())) {
      case "browser_actions" -> {
        StringJoiner steps = new StringJoiner("\n");
        for (JsonNode a : in.path("actions")) {
          String value = a.path("value").isArray() ? a.path("value").toString() : a.path("value").asText("");
          String step = switch (a.path("type").asText()) {
            case "click" -> "- click" + target(a);
            case "textbox" -> "- type \"" + value + "\"" + target(a);
            case "checkbox", "radio" -> "- " + (a.path("value").asBoolean() ? "tick" : "untick") + " a box" + target(a);
            case "combobox" -> "- choose " + value + target(a);
            case "press_key" -> "- press " + a.path("key").asText();
            case "dialog" -> "- " + (a.path("accept").asBoolean() ? "accept" : "dismiss") + " a pop-up";
            case "move", "wheel", "wait_time", "wait_element", "wait_load" -> null;
            default -> "- " + a.path("type").asText();
          };
          if (step != null) steps.add(step);
        }
        yield steps.length() == 0 ? "Scroll or wait on the page" : "Do this on the page:\n" + steps;
      }
      case "browser_evaluate" -> "Run a script on the page";
      case "make_request", "session_make_request" -> "Send data (" + in.path("method").asText("GET") + ") to " + in.path("url").asText();
      default -> "Use the browser: " + tool.substring(PREFIX.length()).replace('_', ' ') + " " + in.path("url").asText("");
    };
  }

  // e12 is only a number Scrapling gave the button, so it says nothing to the owner
  private static String target(JsonNode action) {
    String t = action.path("target").asText("");
    return t.isEmpty() || t.startsWith("aria-ref=") ? "" : " (" + t + ")";
  }

  // Scrapling refuses private addresses written as numbers, but lets the name through
  public static boolean isLocalName(String url) {
    try {
      String host = URI.create(url.strip()).getHost();
      if (host == null) return true;
      host = host.toLowerCase().replaceAll("\\.+$", "");
      return host.equals("localhost") || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".internal");
    } catch (IllegalArgumentException e) {
      return true;
    }
  }

  /** True when the name leads to this server or a private network, whatever the name looks like. */
  public static boolean leadsInside(String url) {
    if (isLocalName(url)) return true;
    try {
      for (InetAddress a : InetAddress.getAllByName(URI.create(url.strip()).getHost())) if (isInside(a)) return true;
      return false;
    } catch (UnknownHostException e) {
      return false; // no such website: the browser says so itself
    }
  }

  private static boolean isInside(InetAddress a) {
    byte[] b = a.getAddress();
    int first = b[0] & 0xff, second = b[1] & 0xff;
    boolean carrier = b.length == 4 && first == 100 && second >= 64 && second < 128;
    boolean unique = b.length == 16 && (first & 0xfe) == 0xfc;
    return a.isLoopbackAddress() || a.isAnyLocalAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress() || a.isMulticastAddress()
        || carrier || unique || b.length == 4 && first == 0;
  }
}
