package gm.anditu.safety;

import gm.anditu.logins.Seal;
import gm.anditu.memory.Db;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** API keys from the dashboard. Same Linux user as Claude, so the owner reading a command is what guards them. */
@Component
public class Vault {
  private static final Pattern NAME = Pattern.compile("[A-Z][A-Z0-9_]{1,63}");
  private static final Pattern RESERVED = Pattern.compile("PATH|HOME|LANG|TZ|SHELL|USER|IFS|ENV|BASH.*|LD_.*|ANDITU_.*");
  private static final int MAX_OUTPUT = 20_000;
  public static final int RUN_SECONDS = 420;

  private static final String SEALED = "sealed:";

  private final Db db;
  private final Seal seal;
  private final Map<String, Process> running = new ConcurrentHashMap<>();

  public Vault(Db db, Seal seal) {
    this.db = db;
    this.seal = seal;
    sealOld();
  }

  // keys saved before they were encrypted: locked now, and the readable copy wiped from the file
  private void sealOld() {
    List<String> old = db.sql("SELECT name FROM vault WHERE value NOT LIKE ?").param(SEALED + "%").query(String.class).list();
    if (old.isEmpty()) return;
    for (String name : old) {
      String value = db.sql("SELECT value FROM vault WHERE name = ?").param(name).query(String.class).single();
      db.sql("UPDATE vault SET value = ? WHERE name = ?").param(close(name, value)).param(name).update();
    }
    db.sql("VACUUM").update();
    db.sql("PRAGMA wal_checkpoint(TRUNCATE)").query().listOfRows();
  }

  private String close(String name, String value) {
    return SEALED + seal.close(value, "key " + name);
  }

  /** Every key that opens. One that does not must not stop every message. */
  private Map<String, String> open() {
    Map<String, String> all = new LinkedHashMap<>();
    db.sql("SELECT name, value FROM vault ORDER BY name").query((rs, i) -> Map.entry(rs.getString(1), rs.getString(2))).list().forEach(e -> {
      try {
        all.put(e.getKey(), seal.open(e.getValue().substring(SEALED.length()), "key " + e.getKey()));
      } catch (IllegalStateException unreadable) {
        // the owner saves it again on the dashboard
      }
    });
    return all;
  }

  public List<String> names() {
    return db.sql("SELECT name FROM vault ORDER BY name").query(String.class).list();
  }

  public List<String> values() {
    return List.copyOf(open().values());
  }

  public void put(String name, String value) {
    if (!NAME.matcher(name).matches() || RESERVED.matcher(name).matches()) {
      throw new IllegalArgumentException("Use a name in capitals, like CLOUDFLARE_API_TOKEN.");
    }
    if (value.length() < 6 || value.length() > 8000 || value.indexOf('\0') >= 0) throw new IllegalArgumentException("Paste the whole key (6 to 8000 characters).");
    db.sql("INSERT INTO vault (name, value) VALUES (?, ?) ON CONFLICT(name) DO UPDATE SET value = excluded.value").param(name).param(close(name, value)).update();
  }

  public void remove(String name) {
    db.sql("DELETE FROM vault WHERE name = ?").param(name).update();
  }

  public String hide(String text) {
    for (var key : open().entrySet()) text = text.replace(key.getValue(), "[" + key.getKey() + "]");
    return text;
  }

  public void cancel(String chatKey) {
    Process p = running.get(chatKey);
    if (p != null) kill(p);
  }

  public String run(String chatKey, List<String> use, String command, Path work, int seconds) {
    ProcessBuilder pb = new ProcessBuilder("bash", "-c", command).directory(work.toFile()).redirectErrorStream(true)
        .redirectInput(ProcessBuilder.Redirect.from(new java.io.File("/dev/null")));
    Map<String, String> env = pb.environment();
    env.clear();
    for (String k : List.of("PATH", "HOME", "TZ", "LANG")) if (System.getenv(k) != null) env.put(k, System.getenv(k));
    Map<String, String> keys = open();
    for (String name : use) {
      if (!keys.containsKey(name)) return "not run: " + name + " cannot be opened, the owner should save it again on the dashboard";
      env.put(name, keys.get(name));
    }
    try {
      Process p = pb.start();
      running.put(chatKey, p);
      var out = new ByteArrayOutputStream();
      Thread reader = Thread.startVirtualThread(() -> keepTail(p.getInputStream(), out));
      boolean done = p.waitFor(seconds, TimeUnit.SECONDS);
      if (!done) kill(p);
      reader.join(2000);
      running.remove(chatKey, p);
      String text;
      synchronized (out) {
        text = out.toString(StandardCharsets.UTF_8);
      }
      text = hide(text);
      if (text.length() > MAX_OUTPUT) text = "... " + text.substring(text.length() - MAX_OUTPUT);
      return (done ? "exit " + p.exitValue() : "stopped after " + seconds + " seconds") + "\n" + text;
    } catch (IOException e) {
      return "could not run: " + e.getClass().getSimpleName();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return "stopped";
    }
  }

  private static void keepTail(InputStream in, ByteArrayOutputStream out) {
    byte[] buf = new byte[8192];
    try {
      for (int n; (n = in.read(buf)) >= 0; ) {
        synchronized (out) {
          out.write(buf, 0, n);
          if (out.size() > 4 * MAX_OUTPUT) {
            byte[] all = out.toByteArray();
            out.reset();
            out.write(Arrays.copyOfRange(all, all.length - 2 * MAX_OUTPUT, all.length), 0, 2 * MAX_OUTPUT);
          }
        }
      }
    } catch (IOException ignored) {
    }
  }

  private static void kill(Process p) {
    p.descendants().forEach(ProcessHandle::destroyForcibly);
    p.destroyForcibly();
  }
}
