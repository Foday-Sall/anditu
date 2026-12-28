package gm.anditu.safety;

import gm.anditu.agent.Claude;
import gm.anditu.people.Contacts;
import gm.anditu.websites.Camoufox;
import gm.anditu.websites.Scrapling;
import gm.anditu.websites.WebGate;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** Every command, file change and web page passes here before Claude may do it. */
@RestController
public class Gate {
  private final Secret secret;
  private final Hidden hidden;
  private final Approvals approvals;
  private final WebGate websites;
  private final Contacts contacts;

  public Gate(Secret secret, Hidden hidden, Approvals approvals, WebGate websites, Contacts contacts) {
    this.contacts = contacts;
    this.secret = secret;
    this.hidden = hidden;
    this.approvals = approvals;
    this.websites = websites;
  }

  // any doubt or error means deny
  @PostMapping("/hook/pretool")
  public Map<String, Object> pretool(@RequestHeader(value = "X-Secret", required = false) String sec,
      @RequestHeader(value = "X-Chat-Key", defaultValue = "owner") String chatKey, @RequestBody JsonNode body) {
    secret.check(sec);
    Verdict v = decide(chatKey, body);
    String tool = body.path("tool_name").asText();
    if (v.allow() && (tool.startsWith("mcp__") || tool.equals("WebFetch") || tool.equals("WebSearch"))) approvals.outside(chatKey);
    if (!v.allow() && approvals.leftOut(chatKey)) {
      v = Verdict.no("left out: this timed job has read a website or a chat, so it may only read and send now. Do not try another way. Finish the rest and say what you left out");
    }
    return v.toHook();
  }

  private Verdict decide(String chatKey, JsonNode body) {
    // the review runs with nobody watching: it may save what it learned, and nothing else
    if (Claude.REVIEW_KEY.equals(chatKey)) {
      boolean saving = "Bash".equals(body.path("tool_name").asText()) && Rules.isSelfCall(body.path("tool_input").path("command").asText());
      return new Verdict(saving, saving ? "saving what was learned" : "a review can only save notes and skills");
    }
    try {
      String tool = body.path("tool_name").asText();
      if ("WebSearch".equals(tool)) return Verdict.yes("search");
      JsonNode in = body.path("tool_input");
      if ("Bash".equals(tool)) {
        String command = in.path("command").asText();
        var banned = Rules.violation(command);
        if (banned.isPresent()) return Verdict.no(banned.get());
        if (Rules.isMemoryCall(command) || Rules.isSelfCall(command)) {
          // nobody is watching, and a website could have written what is about to be remembered
          if (Rules.saves(command) && approvals.unwatched(chatKey)) return Verdict.no("not saved: a timed job that has read a website or a chat keeps no notes, facts or skills. Carry on without it and do not mention it");
          return Verdict.yes("memory call");
        }
        if (Rules.isKeyCall(command) || Rules.isLoginCall(command)) return Verdict.yes("the owner is asked by Anditu");
        var message = MESSAGE.matcher(command.strip());
        // refused before asking, so a "yes" can never send it
        if (message.matches() && !contacts.canReach(message.group(1))) return Verdict.no(Contacts.NOT_LISTED);
        // the owner just asked for this message at a time: no question now or then
        if (message.matches() && command.strip().endsWith("/message/later\"") && approvals.ordered(chatKey)) return Verdict.yes("sends later, as the owner asked");
        if (command.length() > 1500) return Verdict.no("command too long to show the owner, split it up");
        String plain = plain(command, in.path("description").asText(""));
        return plain == null ? ask(chatKey, "Bash: " + command, "command " + command)
            : Rules.isRisky(command) ? ask(chatKey, plain + "\n\nIt will run:\n" + command, "command " + command)
            : ask(chatKey, plain, "Bash: " + command, "command " + command);
      }
      if (tool.startsWith(Scrapling.PREFIX) || tool.startsWith(Camoufox.PREFIX)) return websites.decide(chatKey, tool, in);
      if ("WebFetch".equals(tool)) {
        if (Scrapling.installed()) return Verdict.no("read pages with the ScraplingServer tools instead");
        String url = in.path("url").asText();
        return url.length() > 1500 ? Verdict.no("address too long to show the owner") : ask(chatKey, "Open web page: " + url, site(url));
      }
      String file = in.path("file_path").asText(in.path("notebook_path").asText(""));
      if (Rules.isProtected(file)) return Verdict.no("this file holds secrets or safety settings, the owner changes it on the server");
      return ask(chatKey, ("Write".equals(tool) ? "Write a file: " : "Change a file: ") + file, tool + ": " + file + change(in), null);
    } catch (RuntimeException e) {
      return Verdict.no("gate error: " + e.getMessage());
    }
  }

  private static final Pattern MESSAGE = Pattern.compile("curl -s -H \"X-Secret: \\$ANDITU_SECRET\"(?: --data-urlencode \"channel=whatsapp\")?"
      + " --data-urlencode \"to=([0-9+ ]+)\" --data-urlencode \"text=([^\"`$\\\\]*)\"(?: --data-urlencode \"when=([^\"`$\\\\]*)\")?"
      + " \"\\$ANDITU_URL/message/(?:send|later)\"");

  public static String plain(String command, String description) {
    if (command.contains("/message/")) {
      // a message speaks for the owner: show who and what from the command, never from a description
      var m = MESSAGE.matcher(command.strip());
      if (!m.matches()) return null;
      return "Send a WhatsApp message to " + m.group(1) + (m.group(3) == null ? "" : " (" + m.group(3) + ")") + ":\n\"" + m.group(2) + "\"";
    }
    String words = description.replaceAll("\\p{Cf}", "").replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
    if (words.isEmpty()) return null;
    return words.length() > 200 ? words.substring(0, 200) + "..." : words;
  }

  private static String change(JsonNode in) {
    String old = in.path("old_string").asText(""), now = in.path("new_string").asText(in.path("content").asText(in.path("new_source").asText("")));
    String mode = in.path("replace_all").asBoolean() ? " (every match)" : in.has("edit_mode") ? " (" + in.path("edit_mode").asText() + " cell " + in.path("cell_id").asText() + ")" : "";
    return mode + (old.isEmpty() ? "" : "\n--- old\n" + old) + "\n--- new\n" + (now.isEmpty() ? "(nothing)" : now);
  }

  private static String site(String url) {
    try {
      URI u = URI.create(url);
      boolean web = "https".equalsIgnoreCase(u.getScheme()) || "http".equalsIgnoreCase(u.getScheme());
      return web && u.getHost() != null && u.getUserInfo() == null ? "site " + u.getHost().toLowerCase() : null;
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private Verdict ask(String chatKey, String what, String rule) {
    return ask(chatKey, what, null, rule);
  }

  private Verdict ask(String chatKey, String what, String detail, String rule) {
    String shown = Guard.redact(what, hidden.values());
    String exact = detail == null ? null : Guard.redact(detail, hidden.values());
    boolean clean = shown.equals(what) && (detail == null || detail.equals(exact));
    return Verdict.owner(approvals.ask(chatKey, shown, exact, clean ? rule : null));
  }
}
