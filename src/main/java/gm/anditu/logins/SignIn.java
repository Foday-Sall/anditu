package gm.anditu.logins;

import gm.anditu.Settings;
import gm.anditu.util.Web;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/** Runs scripts/signin.py: the only place a saved password goes, straight into the website's own form. */
@Component
public class SignIn {
  private static final int SECONDS = 330;
  private static final long COOL_MILLIS = 600_000;

  private final Settings s;
  private final Logins logins;
  private final Map<String, Process> running = new ConcurrentHashMap<>();
  private final Map<Long, Long> refused = new ConcurrentHashMap<>();
  private final ReentrantLock one = new ReentrantLock(); // one browser at a time, for a small server

  public SignIn(Settings s, Logins logins) {
    this.s = s;
    this.logins = logins;
  }

  /** Null when signed in, otherwise why not, in words for Claude to pass on. */
  public String run(String chatKey, Login l, Supplier<String> askCode) {
    if (!Files.isExecutable(Path.of(s.readerPython()))) return "the web reader is not installed: run the install command on the server again";
    // websites lock an account after a few wrong tries
    if (System.currentTimeMillis() - refused.getOrDefault(l.id(), 0L) < COOL_MILLIS) {
      return "the website refused this login a moment ago. Do not try again now: the owner should check it on the dashboard, or wait 10 minutes";
    }
    one.lock();
    try {
      JsonNode end = talk(chatKey, l, askCode);
      String status = end.path("status").asText();
      if (status.equals("in")) {
        String host = end.path("host").asText("");
        if (!host.isEmpty()) logins.landed(l, host.toLowerCase());
        return null;
      }
      if (status.equals("refused") || status.equals("stayed")) refused.put(l.id(), System.currentTimeMillis());
      return switch (status) {
        case "refused" -> "the website did not accept it and said so. The email or password is probably wrong: the owner can save it again on the dashboard";
        case "stayed" -> "the website stayed on the sign-in page without saying why. The password may be right: the owner should try it on the website themselves";
        case "captcha" -> "the website shows an \"I am not a robot\" check, which only a person can pass";
        case "no-form" -> "there is no sign-in form at that address. The owner should save the address of the sign-in page itself";
        case "elsewhere" -> "the address leads to another website to sign in, so the password was not typed. The owner should save that website's own sign-in page";
        case "no-code" -> "the website sent a code and it was not given in time";
        case "unreachable" -> "the website did not open";
        default -> "it stopped before the end";
      };
    } catch (IOException e) {
      return "the browser did not start";
    } finally {
      one.unlock();
    }
  }

  private JsonNode talk(String chatKey, Login l, Supplier<String> askCode) throws IOException {
    var pb = new ProcessBuilder(s.readerPython(), "scripts/signin.py").redirectError(ProcessBuilder.Redirect.DISCARD);
    Map<String, String> env = pb.environment();
    env.keySet().removeIf(k -> !List.of("PATH", "HOME", "LANG", "TZ").contains(k));
    env.put("SCRAPLING_STATE_DIR", logins.sessions().toString());
    env.put("SCRAPLING_INTERNAL_REQUESTS", "0"); // a website may not lead it to addresses inside the server
    var secrets = logins.secrets(l);
    Process p = pb.start();
    running.put(chatKey, p);
    CompletableFuture.delayedExecutor(SECONDS, TimeUnit.SECONDS).execute(() -> kill(p));
    try (var in = p.outputWriter(StandardCharsets.UTF_8); var out = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
      in.write(Web.JSON.createObjectNode().put("url", l.url()).put("email", secrets.email()).put("password", secrets.password()).put("file", l.file()) + "\n");
      in.flush();
      for (String line = out.readLine(); line != null; line = out.readLine()) {
        JsonNode said = Web.JSON.readTree(line);
        if (!said.path("status").asText().equals("code")) return said;
        String code = askCode.get();
        in.write(Web.JSON.createObjectNode().put("code", code == null ? "" : code) + "\n");
        in.flush();
      }
      return Web.JSON.createObjectNode();
    } finally {
      running.remove(chatKey, p);
      kill(p);
    }
  }

  public void cancel(String chatKey) {
    Process p = running.get(chatKey);
    if (p != null) kill(p);
  }

  private static void kill(Process p) {
    p.descendants().forEach(ProcessHandle::destroyForcibly);
    p.destroyForcibly();
  }
}
