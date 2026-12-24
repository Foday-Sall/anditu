package gm.anditu;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * One long-lived `claude -p` process per chat (stream-json in and out): no cold start per message and a warm
 * prompt cache. All owner chats share ONE process, so WhatsApp and Telegram are one conversation.
 */
@Component
public class Claude {
  public record Result(String text, String error) {}

  // Bash, Edit and Write are left out on purpose: only the hook's "allow" lets them run, so a hook that fails or times out blocks them
  private static final String ADMIN_TOOLS = "Read,Glob,Grep,WebFetch,WebSearch,TodoWrite";
  private static final String GUEST_DENY = "Bash,Edit,Write,NotebookEdit,Read,Glob,Grep,WebFetch,WebSearch,Task,mcp__*";
  // "//" is the whole disk; without it a rule only covers the work folder. Edit rules cover Write too
  static final String DENIED = "Read(//**/.env),Read(//**/.env.*),Edit(//**/.env),Edit(//**/.env.*),Read(//**/internal-secret),"
      + "Read(//**/anditu.db*),Read(//**/.ssh/**),Read(//**/.git-credentials*),Read(//proc/**),Read(~/.claude.json),Read(~/.claude/.credentials.json)";
  private static final String HOOK = """
      #!/bin/sh
      curl -sf --max-time %d -X POST -H "Content-Type: application/json" -H "X-Secret: $ANDITU_SECRET" -H "X-Chat-Key: $ANDITU_CHAT_KEY" --data-binary @- "$ANDITU_URL/hook/pretool" || echo '{"hookSpecificOutput":{"hookEventName":"PreToolUse","permissionDecision":"deny","permissionDecisionReason":"anditu unreachable"}}'
      """;

  private final Settings s;
  private final Memory memory;
  private final Context context;
  private final Secret secret;
  private final int port;
  private final Path work;
  private final Path settingsFile;
  private final Map<String, Live> live = new ConcurrentHashMap<>();

  public Claude(Settings s, Memory memory, Context context, Secret secret, @Value("${server.port:8088}") int port) throws IOException {
    this.s = s;
    this.memory = memory;
    this.context = context;
    this.secret = secret;
    this.port = port;
    Path data = Path.of(s.dataDir()).toAbsolutePath();
    work = Files.createDirectories(data.resolve("work"));
    Path script = data.resolve("pretool.sh");
    // several commands can wait in line for a yes, so the gate may take as long as the turn itself
    Files.writeString(script, HOOK.formatted(s.turnSeconds()));
    var root = Web.JSON.createObjectNode();
    var entry = root.putObject("hooks").putArray("PreToolUse").addObject();
    entry.put("matcher", "Bash|Edit|Write|NotebookEdit");
    entry.putArray("hooks").addObject().put("type", "command").put("command", "sh " + script).put("timeout", s.turnSeconds() + 60).put("onFailure", "block");
    settingsFile = data.resolve("claude-settings.json");
    Files.writeString(settingsFile, root.toString());
  }

  /** Runs one turn. Agent chains the turns of a chat, so only the reaper and the cap compete here, via compute. */
  public Result run(String chatKey, boolean owner, String prompt) {
    for (int attempt = 0; attempt < 3; attempt++) {
      // a process can die for many reasons, so the saved session is only blamed once it died twice
      if (attempt == 2) memory.dropSession(chatKey);
      Live l = live.compute(chatKey, (k, old) -> old != null && old.alive() && !old.outdated ? old.claim() : start(k, owner, old));
      makeRoom(chatKey);
      Result r = l.turn(prompt, s.turnSeconds());
      if (r != null) {
        memory.saveSession(chatKey, l.sessionId); // an error result still leaves a good session behind
        return r;
      }
      live.remove(chatKey, l);
      l.kill();
    }
    return new Result("", "claude failed three times, try again");
  }

  /** "/new": stops the process and forgets the session. Messages and facts stay. */
  public void reset(String chatKey) {
    Live l = live.remove(chatKey);
    if (l != null) l.kill();
    memory.dropSession(chatKey);
  }

  Path workDir() {
    return work;
  }

  /** Stops a contact's process so its next one reads the new instructions. The session is kept. */
  void restartContact(String contact) {
    for (String key : live.keySet()) {
      if (!key.equals(contact) && !key.startsWith(contact + "@")) continue;
      Live l = live.remove(key);
      if (l != null) l.kill();
    }
  }

  /** After the prompt changes: idle processes stop now, busy ones after their turn. */
  void restartIdle() {
    for (String key : live.keySet()) live.computeIfPresent(key, (k, l) -> {
      l.outdated = true;
      return l.busy ? l : stop(l);
    });
  }

  int running() {
    return live.size();
  }

  @Scheduled(fixedDelay = 60_000)
  void reapIdle() {
    long cutoff = System.currentTimeMillis() - s.idleSeconds() * 1000L;
    for (String key : live.keySet()) live.computeIfPresent(key, (k, l) -> l.busy || (l.alive() && l.lastUsed >= cutoff) ? l : stop(l));
  }

  /** A claude process holds about 200 MB: past the cap the least recently used idle one stops, guests before the owner. */
  private void makeRoom(String keep) {
    while (live.size() > s.maxLive()) {
      var idle = live.entrySet().stream().filter(e -> !e.getKey().equals(keep) && !e.getValue().busy)
          .min(Comparator.comparing((Map.Entry<String, Live> e) -> e.getKey().equals("owner")).thenComparingLong(e -> e.getValue().lastUsed));
      if (idle.isEmpty()) return;
      live.computeIfPresent(idle.get().getKey(), (k, l) -> l.busy ? l : stop(l));
    }
  }

  private static Live stop(Live l) {
    l.kill();
    return null;
  }

  private Live start(String chatKey, boolean owner, Live old) {
    if (old != null) old.kill();
    return spawn(chatKey, owner).claim();
  }

  private Live spawn(String chatKey, boolean owner) {
    List<String> cmd = new ArrayList<>(List.of(s.claudeBin(), "-p", "--input-format", "stream-json", "--output-format", "stream-json",
        "--verbose", "--model", s.model(), "--max-turns", String.valueOf(s.maxTurns())));
    if (owner) cmd.addAll(List.of("--allowedTools", ADMIN_TOOLS, "--disallowedTools", DENIED, "--settings", settingsFile.toString()));
    else cmd.addAll(List.of("--tools=", "--disallowedTools", GUEST_DENY, "--strict-mcp-config"));
    Optional<String> resume = memory.sessionId(chatKey);
    String id = resume.orElseGet(() -> UUID.randomUUID().toString());
    cmd.addAll(List.of(resume.isPresent() ? "--resume" : "--session-id", id));
    cmd.addAll(List.of("--append-system-prompt", context.build(chatKey, owner, resume.isEmpty())));

    ProcessBuilder pb = new ProcessBuilder(cmd).directory(work.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT);
    Map<String, String> env = pb.environment();
    Map<String, String> sys = System.getenv();
    env.clear();
    // a clean environment: the agent gets login-related variables, never the daemon's own secrets
    for (String k : List.of("PATH", "HOME", "TZ", "LANG", "ANTHROPIC_API_KEY", "CLAUDE_CODE_OAUTH_TOKEN")) {
      if (sys.containsKey(k)) env.put(k, sys.get(k));
    }
    sys.forEach((k, v) -> {
      if (k.startsWith("FAKE_")) env.put(k, v); // lets tests steer the fake claude
    });
    if (owner) {
      env.put("ANDITU_URL", "http://127.0.0.1:" + port);
      env.put("ANDITU_SECRET", secret.value());
      env.put("ANDITU_CHAT_KEY", chatKey);
      for (String k : List.of("GH_TOKEN", "GITHUB_TOKEN")) if (sys.containsKey(k)) env.put(k, sys.get(k));
    }
    try {
      return new Live(pb.start(), id);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
