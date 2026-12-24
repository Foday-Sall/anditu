package gm.anditu;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Local endpoints for the agent's own tools. Everything except /health needs the internal secret. */
@RestController
class Api {
  private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM HH:mm");
  private final Secret secret;
  private final Memory memory;
  private final Approvals approvals;
  private final Agent agent;
  private final Tasks tasks;
  private final ZoneId zone;
  private final Contacts contacts;

  Api(Secret secret, Memory memory, Approvals approvals, Agent agent, Tasks tasks, Settings s, Contacts contacts) {
    this.contacts = contacts;
    this.secret = secret;
    this.memory = memory;
    this.approvals = approvals;
    this.agent = agent;
    this.tasks = tasks;
    this.zone = ZoneId.of(s.tz());
  }

  @GetMapping("/health")
  String health() {
    return "ok";
  }

  /** GET, or a form POST so curl --data-urlencode copes with spaces and any language. */
  @RequestMapping(path = "/memory/search", method = {RequestMethod.GET, RequestMethod.POST})
  String search(@RequestHeader(value = "X-Secret", required = false) String sec, @RequestParam String q,
      @RequestParam(defaultValue = "10") int limit) {
    secret.check(sec);
    List<Memory.Hit> hits = memory.search(q, Math.clamp(limit, 1, 50));
    if (hits.isEmpty()) return "no matches";
    return hits.stream().map(h -> h.ts() + " [" + h.channel() + "] " + h.sender() + ": " + h.text()).collect(Collectors.joining("\n"));
  }

  /** Who was talked to, one line per person per day. */
  @RequestMapping(path = "/memory/chats", method = {RequestMethod.GET, RequestMethod.POST})
  String chats(@RequestHeader(value = "X-Secret", required = false) String sec, @RequestParam(defaultValue = "1") int days) {
    secret.check(sec);
    List<String> lines = memory.chats(Math.clamp(days, 1, 90));
    return lines.isEmpty() ? "nobody" : String.join("\n", lines);
  }

  @PostMapping("/memory/fact")
  String fact(@RequestHeader(value = "X-Secret", required = false) String sec, @RequestParam String key, @RequestParam String value) {
    secret.check(sec);
    // the allow list is only changed on the web dashboard
    if (key.startsWith("contact:") || key.startsWith("gender:")) return "not saved: people are added on the web dashboard only";
    if (key.length() > 100 || value.length() > 500) return "not saved: keep a fact under 500 characters";
    memory.setFact(key, value);
    return "saved";
  }

  @GetMapping("/tasks")
  String tasks(@RequestHeader(value = "X-Secret", required = false) String sec) {
    secret.check(sec);
    List<Tasks.Task> all = tasks.pending();
    if (all.isEmpty()) return "no scheduled tasks";
    return all.stream().map(t -> t.id() + ": " + WHEN.format(Instant.ofEpochMilli(t.runAt()).atZone(zone))
        + (t.repeatMs() == null ? "" : " (every " + t.repeatMs() / 60_000 + " min)")
        + ("send".equals(t.channel()) ? " send to +" + t.chatId() : " @" + t.channel()) + " :: " + t.prompt())
        .collect(Collectors.joining("\n"));
  }

  @PostMapping("/tasks/cancel")
  String cancel(@RequestHeader(value = "X-Secret", required = false) String sec, @RequestParam long id) {
    secret.check(sec);
    return tasks.cancel(id) ? "cancelled" : "no pending task " + id;
  }

  /** The gate never auto-allows this one: the owner says yes to every message that goes to a contact. */
  @PostMapping("/message/send")
  String send(@RequestHeader(value = "X-Secret", required = false) String sec, @RequestParam String channel,
      @RequestParam String to, @RequestParam String text) {
    secret.check(sec);
    try {
      contacts.send(channel.strip().toLowerCase(), to, text);
      return "sent";
    } catch (RuntimeException e) {
      return "not sent: " + e.getMessage();
    }
  }

  /** Asks once, now; the message then goes out at that time without asking again. */
  @PostMapping("/message/later")
  String later(@RequestHeader(value = "X-Secret", required = false) String sec, @RequestParam String to,
      @RequestParam String text, @RequestParam("when") String at) {
    secret.check(sec);
    String id = Access.clean(to);
    var when = When.parse(at, zone, System.currentTimeMillis());
    if (!Access.isFullNumber(id) || text.isBlank() || when.isEmpty()) return "not scheduled: check the number (with country code), the text and the time";
    tasks.add(when.get().at(), when.get().repeatMs(), "send", id, text);
    return "scheduled for " + WHEN.format(Instant.ofEpochMilli(when.get().at()).atZone(zone));
  }

  @PostMapping("/internal/say")
  String say(@RequestHeader(value = "X-Secret", required = false) String sec, @RequestBody String text) {
    secret.check(sec);
    return agent.ask(new Inbound("cli", "local", "owner", "owner", true, text));
  }

  /** Claude Code calls this before every Bash, Edit and Write. Any doubt or error means deny. */
  @PostMapping("/hook/pretool")
  Map<String, Object> pretool(@RequestHeader(value = "X-Secret", required = false) String sec,
      @RequestHeader(value = "X-Chat-Key", defaultValue = "owner") String chatKey, @RequestBody JsonNode body) {
    secret.check(sec);
    try {
      String tool = body.path("tool_name").asText();
      JsonNode in = body.path("tool_input");
      if ("Bash".equals(tool)) {
        String command = in.path("command").asText();
        var banned = Rules.violation(command);
        if (banned.isPresent()) return decision(false, banned.get());
        if (Rules.isMemoryCall(command)) return decision(true, "memory call");
        // the owner must be able to read all of what they say yes to
        if (command.length() > 1500) return decision(false, "command too long to show the owner, split it up");
        return ask(chatKey, "Bash: " + command);
      }
      String file = in.path("file_path").asText(in.path("notebook_path").asText(""));
      return ask(chatKey, (Rules.isProtected(file) ? "PROTECTED FILE " : "") + tool + ": " + file);
    } catch (RuntimeException e) {
      return decision(false, "gate error: " + e.getMessage());
    }
  }

  private Map<String, Object> ask(String chatKey, String what) {
    String shown = Guard.redact(what, List.of());
    return approvals.ask(chatKey, shown) ? decision(true, "owner approved") : decision(false, "owner did not approve");
  }

  private static Map<String, Object> decision(boolean allow, String why) {
    return Map.of("hookSpecificOutput", Map.of("hookEventName", "PreToolUse",
        "permissionDecision", allow ? "allow" : "deny", "permissionDecisionReason", why));
  }
}
