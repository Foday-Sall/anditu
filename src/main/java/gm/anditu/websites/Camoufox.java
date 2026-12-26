package gm.anditu.websites;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** What the gate needs to know about Camoufox's tools, the browser that clicks and types. */
public final class Camoufox {
  public static final String PREFIX = "mcp__camoufox__";
  // these only look at a page that is already open
  private static final Set<String> LOOK = Set.of("camoufox_status", "browse_session_start", "browse_session_snapshot",
      "browse_session_resume", "browse_session_close");
  // each of these opens an address and reads it
  private static final Set<String> READ = Set.of("browse", "browse_snapshot", "browse_links", "browse_forms", "browse_outline",
      "browse_find", "browse_screenshot", "browse_console", "browse_network_summary", "browse_session_navigate");
  // moving around a page changes nothing on the website
  private static final Set<String> HARMLESS = Set.of("hover", "scroll", "waitFor");

  private Camoufox() {}

  /** Settings that change how the browser itself runs. Claude has no reason to set them. */
  public static boolean tampers(JsonNode in) {
    for (String risky : new String[] {"proxy", "args", "firefox_user_prefs", "exclude_addons"}) {
      if (in.has(risky)) return true;
    }
    return steps(in).stream().anyMatch(a -> a.path("type").asText().equals("evaluate"));
  }

  public static Scrapling.Kind kind(String tool, JsonNode in) {
    String name = tool.substring(PREFIX.length());
    var steps = steps(in);
    if (!steps.isEmpty() && !steps.stream().allMatch(a -> HARMLESS.contains(a.path("type").asText()))) return Scrapling.Kind.ACT;
    if (LOOK.contains(name) || (name.equals("browse_session_action") && !steps.isEmpty())) return Scrapling.Kind.LOOK;
    return READ.contains(name) || name.equals("browse_sequence") ? Scrapling.Kind.READ : Scrapling.Kind.ACT;
  }

  /** The clicks and typing about to happen, read from the real input. */
  public static String describe(JsonNode in) {
    List<String> lines = new ArrayList<>();
    for (JsonNode a : steps(in)) {
      String type = a.path("type").asText(), on = a.path("selector").asText("");
      String value = a.has("value") ? a.path("value").asText() : a.path("text").asText("");
      if (HARMLESS.contains(type)) continue;
      lines.add("- " + switch (type) {
        case "click" -> "click " + on;
        case "fill", "type" -> "type \"" + value + "\" into " + on;
        case "select" -> "choose " + value + " in " + on;
        case "press" -> "press " + a.path("key").asText("a key");
        default -> type + " " + on;
      });
    }
    String url = in.path("url").asText("");
    return "Do this on the page" + (url.isEmpty() ? "" : " " + url) + ":\n" + String.join("\n", lines);
  }

  private static List<JsonNode> steps(JsonNode in) {
    List<JsonNode> all = new ArrayList<>();
    in.path("actions").forEach(all::add);
    if (in.has("action")) all.add(in.path("action"));
    return all;
  }
}
