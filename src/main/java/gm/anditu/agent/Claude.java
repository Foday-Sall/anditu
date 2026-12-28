package gm.anditu.agent;

import com.fasterxml.jackson.databind.JsonNode;
import gm.anditu.Settings;
import gm.anditu.memory.Memory;
import gm.anditu.safety.Secret;
import gm.anditu.util.Web;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Starts and stops the Claude Code processes, one per chat. */
@Component
public class Claude {
  public static final String REVIEW_KEY = "review";
  private static final int THINK_MINUTES = 15;
  public record Result(String text, String error) {}

  // no Bash, Edit, Write or WebFetch here: only the hook allows them, so a broken hook blocks them
  private static final String ADMIN_TOOLS = "Read,Glob,Grep,WebSearch,TodoWrite,Skill";
  static final Set<String> LOOKING = Set.of(ADMIN_TOOLS.split(","));
  private static final String GUEST_DENY = "Bash,Edit,Write,NotebookEdit,Read,Glob,Grep,WebFetch,WebSearch,Task,mcp__*";
  // "//" means the whole disk; without it a rule covers only the work folder
  public static final String DENIED = "Read(//**/.env),Read(//**/.env.*),Edit(//**/.env),Edit(//**/.env.*),Read(//**/internal-secret),"
      + "Read(//**/anditu.db*),Read(//**/.ssh/**),Read(//**/.git-credentials*),Read(//proc/**),Read(~/.claude.json),Read(~/.claude/.credentials.json),"
      + "Read(//**/saving.env),Read(//**/.aws/**),Read(//**/.config/gh/**),Read(//**/.config/gcloud/**),Read(//**/.kube/**),"
      + "Read(//**/.docker/config.json),Read(//**/.gnupg/**),Read(//**/.netrc),Read(//**/.npmrc),Read(//**/data/whatsapp/**),"
      + "Read(//**/logins.key),Read(//**/sign-ins/**)";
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
  private final Models models;
  // each Claude is a whole program: contacts wait here in turn, and one place is always left for the owner
  private final Semaphore places;
  private final ReentrantLock starting = new ReentrantLock();

  public Claude(Settings s, Memory memory, Context context, Secret secret, @Value("${server.port:8088}") int port, Models models) throws IOException {
    this.models = models;
    this.places = new Semaphore(Math.max(1, s.maxLive() - 1), true);
    this.s = s;
    this.memory = memory;
    this.context = context;
    this.secret = secret;
    this.port = port;
    Path data = Path.of(s.dataDir()).toAbsolutePath();
    work = Files.createDirectories(data.resolve("work"));
    Path script = data.resolve("pretool.sh");
    Files.writeString(script, HOOK.formatted(s.jobSeconds()));
    var root = Web.JSON.createObjectNode();
    // a downloaded skill must not run commands just by being opened: those would skip the gate
    root.put("disableSkillShellExecution", true);
    var entry = root.putObject("hooks").putArray("PreToolUse").addObject();
    entry.put("matcher", "Bash|Edit|Write|NotebookEdit|WebFetch|WebSearch|mcp__ScraplingServer__.*|mcp__camoufox__.*");
    entry.putArray("hooks").addObject().put("type", "command").put("command", "sh " + script).put("timeout", s.jobSeconds() + 60).put("onFailure", "block");
    settingsFile = data.resolve("claude-settings.json");
    Files.writeString(settingsFile, root.toString());
  }

  public Result run(String chatKey, boolean owner, String prompt) {
    return run(chatKey, owner, prompt, (name, input) -> {});
  }

  public Result run(String chatKey, boolean owner, String prompt, BiConsumer<String, JsonNode> onTool) {
    if (owner) return answer(chatKey, true, prompt, null, onTool);
    return contact(chatKey, prompt, null, onTool);
  }

  /** A contact's message with a photo in it. */
  public Result show(String chatKey, String prompt, byte[] picture) {
    return contact(chatKey, prompt, picture, (name, input) -> {});
  }

  private Result contact(String chatKey, String prompt, byte[] picture, BiConsumer<String, JsonNode> onTool) {
    places.acquireUninterruptibly();
    try {
      return answer(chatKey, false, prompt, picture, onTool);
    } finally {
      places.release();
    }
  }

  private Result answer(String chatKey, boolean owner, String prompt, byte[] picture, BiConsumer<String, JsonNode> onTool) {
    AtomicBoolean acted = new AtomicBoolean();
    for (int attempt = 0; attempt < 3; attempt++) {
      if (attempt == 2) memory.dropSession(chatKey);
      Live l = claim(chatKey, owner);
      Result r = l.turn(prompt, picture, owner ? s.jobSeconds() : s.turnSeconds(), (tool, input) -> {
        if (!LOOKING.contains(tool)) acted.set(true);
        onTool.accept(tool, input);
      });
      if (r != null) {
        memory.saveSession(chatKey, l.sessionId);
        return r;
      }
      live.remove(chatKey, l);
      l.kill();
      // never the same job twice: it may have sent or deleted something already
      if (acted.get()) return new Result("", "Claude stopped in the middle, so the job may be half done. Tell me to continue and I will check first");
    }
    return new Result("", "claude failed three times, try again");
  }

  // one at a time, so two chats starting together cannot both take the last place
  private Live claim(String chatKey, boolean owner) {
    starting.lock();
    try {
      makeRoom(chatKey, live.containsKey(chatKey) ? s.maxLive() : s.maxLive() - 1);
      return live.compute(chatKey, (k, old) -> old != null && old.alive() && !old.outdated ? old.claim() : start(k, owner, old));
    } finally {
      starting.unlock();
    }
  }

  public void reset(String chatKey) {
    Live l = live.remove(chatKey);
    if (l != null) l.kill();
    memory.dropSession(chatKey);
  }

  public boolean cancel(String chatKey) {
    Live l = live.get(chatKey);
    return l != null && l.cancel();
  }

  public Path workDir() {
    return work;
  }

  public void restartContact(String contact) {
    for (String key : live.keySet()) {
      if (!key.equals(contact) && !key.startsWith(contact + "@")) continue;
      Live l = live.remove(key);
      if (l != null) l.kill();
    }
  }

  public void restartIdle() {
    for (String key : live.keySet()) live.computeIfPresent(key, (k, l) -> {
      l.outdated = true;
      return l.busy ? l : stop(l);
    });
  }

  public int running() {
    return live.size();
  }

  @Scheduled(fixedDelay = 60_000)
  public void reapIdle() {
    long cutoff = System.currentTimeMillis() - s.idleSeconds() * 1000L;
    for (String key : live.keySet()) live.computeIfPresent(key, (k, l) -> l.busy || (l.alive() && l.lastUsed >= cutoff) ? l : stop(l));
  }

  private void makeRoom(String keep, int most) {
    while (live.size() > most) {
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

  /** One throwaway turn on a copy of the owner's conversation. The gate lets it save what it learned and nothing else. */
  void review(String ask) {
    places.acquireUninterruptibly();
    try {
      look(ask);
    } finally {
      places.release();
    }
  }

  /** One answer from a Claude with no tools at all: it can only write text. */
  public String think(String role, String text, String model) {
    places.acquireUninterruptibly();
    Path out = null;
    try {
      out = Files.createTempFile(work, "dream", ".txt");
      Process p = process(List.of(s.claudeBin(), "-p", "--model", model, "--tools=", "--strict-mcp-config", "--setting-sources", "",
          "--no-session-persistence", "--system-prompt", role), false, "dream").redirectOutput(out.toFile()).start();
      stopAfter(p, THINK_MINUTES * 60);
      try (var in = p.getOutputStream()) {
        in.write(text.getBytes(StandardCharsets.UTF_8));
      }
      if (!p.waitFor(THINK_MINUTES, TimeUnit.MINUTES)) {
        p.descendants().forEach(ProcessHandle::destroyForcibly);
        p.destroyForcibly();
        throw new IllegalStateException("Claude took too long");
      }
      if (p.exitValue() != 0) throw new IllegalStateException("Claude did not answer, the limit may be used up");
      return Files.readString(out);
    } catch (IOException e) {
      throw new UncheckedIOException("Claude could not be started", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Anditu was stopped");
    } finally {
      places.release();
      if (out != null) out.toFile().delete();
    }
  }

  /** After a dream the owner's next message starts a fresh chat on the tidied memory. A running job is left alone. */
  public void wake() {
    starting.lock();
    try {
      Live l = live.get("owner");
      if (l != null && l.busy) {
        l.outdated = true;
        return;
      }
      if (l != null) stop(live.remove("owner"));
      memory.dropSession("owner");
    } finally {
      starting.unlock();
    }
  }

  private void look(String ask) {
    var session = memory.sessionId("owner");
    if (session.isEmpty()) return;
    List<String> cmd = List.of(s.claudeBin(), "-p", "--resume", session.get(), "--fork-session", "--no-session-persistence",
        "--model", models.forChat(true), "--max-turns", "8", "--tools", "Bash", "--strict-mcp-config", "--settings", settingsFile.toString(),
        "--append-system-prompt", context.build("owner", true, false));
    try {
      Process p = process(cmd, true, REVIEW_KEY).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
      stopAfter(p, s.turnSeconds());
      try (var in = p.getOutputStream()) {
        in.write(ask.getBytes(StandardCharsets.UTF_8));
      }
      if (!p.waitFor(s.turnSeconds(), TimeUnit.SECONDS)) {
        p.descendants().forEach(ProcessHandle::destroyForcibly);
        p.destroyForcibly();
      }
    } catch (IOException e) {
      LoggerFactory.getLogger(Claude.class).warn("review not run: {}", e.getClass().getSimpleName());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  // also covers the writing: a program that stops reading would block it, and its place, forever
  private static void stopAfter(Process p, int seconds) {
    var timer = CompletableFuture.runAsync(() -> {
      p.descendants().forEach(ProcessHandle::destroyForcibly);
      p.destroyForcibly();
    }, CompletableFuture.delayedExecutor(seconds, TimeUnit.SECONDS));
    p.onExit().thenRun(() -> timer.cancel(false));
  }

  private ProcessBuilder process(List<String> cmd, boolean owner, String chatKey) {
    ProcessBuilder pb = new ProcessBuilder(cmd).directory(work.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT);
    Map<String, String> env = pb.environment();
    Map<String, String> sys = System.getenv();
    env.clear();
    // a clean environment: Claude never gets Anditu's own secrets
    for (String k : List.of("PATH", "HOME", "TZ", "LANG", "ANTHROPIC_API_KEY", "CLAUDE_CODE_OAUTH_TOKEN")) {
      if (sys.containsKey(k)) env.put(k, sys.get(k));
    }
    sys.forEach((k, v) -> {
      if (k.startsWith("FAKE_")) env.put(k, v);
    });
    if (owner) {
      env.put("ANDITU_URL", "http://127.0.0.1:" + port);
      env.put("ANDITU_SECRET", secret.value());
      env.put("ANDITU_CHAT_KEY", chatKey);
      for (String k : List.of("GH_TOKEN", "GITHUB_TOKEN")) if (sys.containsKey(k)) env.put(k, sys.get(k));
    } else {
      // Claude Code's own notes and instruction files are the owner's, and so is what it says about the server
      for (String off : List.of("AUTO_MEMORY", "CLAUDE_MDS", "ENVIRONMENT_INFO")) env.put("CLAUDE_CODE_DISABLE_" + off, "1");
    }
    return pb;
  }

  private Live spawn(String chatKey, boolean owner) {
    List<String> cmd = new ArrayList<>(List.of(s.claudeBin(), "-p", "--input-format", "stream-json", "--output-format", "stream-json",
        "--verbose", "--model", models.forChat(owner), "--max-turns", String.valueOf(s.maxTurns())));
    if (owner) cmd.addAll(List.of("--allowedTools", ADMIN_TOOLS, "--disallowedTools", DENIED, "--settings", settingsFile.toString()));
    else cmd.addAll(List.of("--tools=", "--disallowedTools", GUEST_DENY, "--strict-mcp-config", "--setting-sources", ""));
    Optional<String> resume = memory.sessionId(chatKey);
    String id = resume.orElseGet(() -> UUID.randomUUID().toString());
    cmd.addAll(List.of(resume.isPresent() ? "--resume" : "--session-id", id));
    // off: Claude Code would keep the first instructions of a chat forever, and miss every change to memory, people or prompts
    cmd.addAll(List.of("--system-prompt-snapshot", "off", owner ? "--append-system-prompt" : "--system-prompt", context.build(chatKey, owner, resume.isEmpty())));

    ProcessBuilder pb = process(cmd, owner, chatKey);
    try {
      return new Live(pb.start(), id);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
