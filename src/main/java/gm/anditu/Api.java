package gm.anditu;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Local endpoints for the agent's own tools. Everything except /health needs the internal secret. */
@RestController
class Api {
  private final Secret secret;
  private final Memory memory;
  private final Approvals approvals;
  private final Agent agent;

  Api(Secret secret, Memory memory, Approvals approvals, Agent agent) {
    this.secret = secret;
    this.memory = memory;
    this.approvals = approvals;
    this.agent = agent;
  }

  @GetMapping("/health")
  String health() {
    return "ok";
  }

  @GetMapping("/memory/search")
  String search(@RequestHeader(value = "X-Secret", required = false) String sec, @RequestParam String q,
      @RequestParam(defaultValue = "10") int limit) {
    secret.check(sec);
    List<Memory.Hit> hits = memory.search(q, Math.min(limit, 50));
    if (hits.isEmpty()) return "no matches";
    return hits.stream().map(h -> h.ts() + " [" + h.channel() + "] " + h.sender() + ": " + h.text()).collect(Collectors.joining("\n"));
  }

  @PostMapping("/memory/fact")
  String fact(@RequestHeader(value = "X-Secret", required = false) String sec, @RequestParam String key, @RequestParam String value) {
    secret.check(sec);
    memory.setFact(key, value);
    return "saved";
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
        return ask(chatKey, "Bash: " + command);
      }
      String file = in.path("file_path").asText(in.path("notebook_path").asText(""));
      return ask(chatKey, (Rules.isProtected(file) ? "PROTECTED FILE " : "") + tool + ": " + file);
    } catch (RuntimeException e) {
      return decision(false, "gate error: " + e.getMessage());
    }
  }

  private Map<String, Object> ask(String chatKey, String what) {
    String shown = Guard.redact(what.length() > 600 ? what.substring(0, 600) + "..." : what, List.of());
    return approvals.ask(chatKey, shown) ? decision(true, "owner approved") : decision(false, "owner did not approve");
  }

  private static Map<String, Object> decision(boolean allow, String why) {
    return Map.of("hookSpecificOutput", Map.of("hookEventName", "PreToolUse",
        "permissionDecision", allow ? "allow" : "deny", "permissionDecisionReason", why));
  }
}
