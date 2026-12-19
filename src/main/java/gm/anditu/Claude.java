package gm.anditu;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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

  private static final String ADMIN_TOOLS = "Read,Edit,Write,Bash,Glob,Grep,WebFetch,WebSearch";
  private static final String GUEST_DENY = "Bash,Edit,Write,NotebookEdit,Read,Glob,Grep,WebFetch,WebSearch,Task,mcp__*";
  private static final String DENIED = "Read(.env),Read(**/.env),Read(**/.env.*),Edit(.env),Edit(**/.env),Write(.env),Write(**/.env),"
      + "Read(~/.claude.json),Read(~/.ssh/**),Read(**/.git-credentials*)";
  private static final String HOOK = """
      #!/bin/sh
      curl -s --max-time 300 -X POST -H "Content-Type: application/json" -H "X-Secret: $ANDITU_SECRET" -H "X-Chat-Key: $ANDITU_CHAT_KEY" --data-binary @- "$ANDITU_URL/hook/pretool" || echo '{"hookSpecificOutput":{"hookEventName":"PreToolUse","permissionDecision":"deny","permissionDecisionReason":"anditu unreachable"}}'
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
    Files.writeString(script, HOOK);
    var root = Web.JSON.createObjectNode();
    var entry = root.putObject("hooks").putArray("PreToolUse").addObject();
    entry.put("matcher", "Bash|Edit|Write|NotebookEdit");
    entry.putArray("hooks").addObject().put("type", "command").put("command", "sh " + script).put("timeout", s.approvalSeconds() + 30);
    settingsFile = data.resolve("claude-settings.json");
    Files.writeString(settingsFile, root.toString());
  }

  /** Runs one turn. Callers hold the per-chat lock, so turns of one chat never overlap. */
  public Result run(String chatKey, boolean owner, String prompt) {
    for (int attempt = 0; attempt < 2; attempt++) {
      Live l = live.get(chatKey);
      if (l == null || !l.alive() || l.owner != owner) {
        if (l != null) l.kill();
        l = spawn(chatKey, owner);
        live.put(chatKey, l);
      }
      Result r = l.turn(prompt, s.turnSeconds());
      if (r != null) {
        if (r.error() == null) memory.saveSession(chatKey, l.sessionId);
        return r;
      }
      // the process died mid-turn: forget the session id (a stale one can cause this) and start fresh once
      live.remove(chatKey);
      l.kill();
      memory.dropSession(chatKey);
    }
    return new Result("", "claude failed twice, try again");
  }

  @Scheduled(fixedDelay = 60_000)
  void reapIdle() {
    long cutoff = System.currentTimeMillis() - s.idleSeconds() * 1000L;
    live.values().removeIf(l -> {
      boolean idle = !l.alive() || l.lastUsed < cutoff;
      if (idle) l.kill();
      return idle;
    });
  }

  private Live spawn(String chatKey, boolean owner) {
    List<String> cmd = new ArrayList<>(List.of(s.claudeBin(), "-p", "--input-format", "stream-json", "--output-format", "stream-json",
        "--verbose", "--model", s.model(), "--max-turns", String.valueOf(s.maxTurns())));
    if (owner) cmd.addAll(List.of("--allowedTools", ADMIN_TOOLS, "--disallowedTools", DENIED, "--settings", settingsFile.toString()));
    else cmd.addAll(List.of("--tools=", "--disallowedTools", GUEST_DENY, "--strict-mcp-config"));
    Optional<String> resume = memory.sessionId(chatKey);
    String id = resume.orElseGet(() -> UUID.randomUUID().toString());
    cmd.addAll(List.of(resume.isPresent() ? "--resume" : "--session-id", id));
    cmd.addAll(List.of("--append-system-prompt", context.build(owner)));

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
      return new Live(pb.start(), owner, id);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
