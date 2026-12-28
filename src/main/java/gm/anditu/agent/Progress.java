package gm.anditu.agent;

import com.fasterxml.jackson.databind.JsonNode;
import gm.anditu.websites.Camoufox;
import gm.anditu.websites.Scrapling;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

/** Shows what Claude is doing, as one message that grows while the job runs. */
public final class Progress implements AutoCloseable {
  public static final long SLOW_MILLIS = 2000;
  private static final long TICK_MILLIS = 1000;
  // a question for the owner follows its step within moments, so a step is not shown at once
  private static final long HOLD_MILLIS = 700;
  private static final int MAX_LINES = 8;
  private static final int TYPING_TICKS = 4;

  /** Where the message goes. post returns the id to edit later, or null when the app cannot edit. */
  public interface Board {
    String post(String text);

    void edit(String id, String text);
  }

  private final Board board;
  private final Runnable typing;
  private final Executor executor;
  private final BooleanSupplier waitingForOwner;
  private final IntSupplier refusals;
  private final ReentrantLock drawing = new ReentrantLock();
  private final List<String> steps = new ArrayList<>();
  private final long started = System.currentTimeMillis();
  private long added;
  private int shown;
  private int refused;
  private int ticks;
  private String id;
  private boolean asked;
  private volatile boolean over;

  public Progress(Board board, Runnable typing, Executor executor, BooleanSupplier waitingForOwner, IntSupplier refusals) {
    this.board = board;
    this.typing = typing;
    this.executor = executor;
    this.waitingForOwner = waitingForOwner;
    this.refusals = refusals;
    this.refused = refusals.getAsInt();
    later();
  }

  private void later() {
    CompletableFuture.delayedExecutor(TICK_MILLIS, TimeUnit.MILLISECONDS, executor).execute(this::tick);
  }

  private void tick() {
    if (over) return;
    drawing.lock();
    try {
      if (over) return;
      if (++ticks % TYPING_TICKS == 0 && !waitingForOwner.getAsBoolean()) typing.run();
      synchronized (steps) {
        if (steps.isEmpty() && System.currentTimeMillis() - started >= SLOW_MILLIS && !waitingForOwner.getAsBoolean()) {
          steps.add("💭 Thinking...");
        }
      }
      draw(HOLD_MILLIS);
    } catch (RuntimeException e) {
      // a note that cannot be sent must not stop the job
    } finally {
      drawing.unlock();
      later();
    }
  }

  private void draw(long hold) {
    if (waitingForOwner.getAsBoolean()) {
      asked = true;
      return;
    }
    String text;
    int count;
    synchronized (steps) {
      if (refusals.getAsInt() != refused) {
        // the owner said no: the step that was waiting for that answer did not happen
        refused = refusals.getAsInt();
        while (steps.size() > shown) steps.remove(steps.size() - 1);
      }
      if (steps.size() <= shown || System.currentTimeMillis() - added < hold) return;
      count = steps.size();
      // after a question, start again below the owner's answer, where they are looking
      int from = id == null || asked ? shown : 0;
      text = String.join("\n", steps.subList(Math.max(from, count - MAX_LINES), count));
    }
    if (id == null || asked) {
      asked = false;
      id = board.post(text);
    } else {
      try {
        board.edit(id, text);
      } catch (RuntimeException e) {
        id = board.post(text);
      }
    }
    shown = count;
  }

  public void tool(String name, JsonNode input) {
    String line = line(name, input);
    if (line == null) return;
    synchronized (steps) {
      if (over || steps.contains(line)) return;
      steps.add(line);
      added = System.currentTimeMillis();
    }
  }

  static String line(String name, JsonNode in) {
    if (name.startsWith(Camoufox.PREFIX)) {
      String url = in.path("url").asText("");
      return in.has("action") || in.has("actions") ? "🖱️ Clicking through the page" : "🖥️ Opening in the browser" + (url.isEmpty() ? "" : ": " + url.replaceFirst("^https?://", ""));
    }
    if (name.startsWith(Scrapling.PREFIX)) {
      String tool = name.substring(Scrapling.PREFIX.length());
      if (tool.endsWith("make_request")) return "🌐 Reading " + page(in.path("url").asText(""));
      if (tool.startsWith("browser_fetch")) return "🖥️ Opening in the browser: " + page(in.path("url").asText(""));
      return null;
    }
    return switch (name) {
      case "WebSearch" -> {
        String query = in.path("query").asText("").strip();
        yield query.isEmpty() ? "🔎 Searching the web" : "🔎 Searching: " + cut(query, 60);
      }
      case "WebFetch" -> "🌐 Reading " + page(in.path("url").asText(""));
      case "Read", "Glob", "Grep" -> "📂 Looking through files";
      case "Edit", "Write", "NotebookEdit" -> "✏️ Changing a file";
      case "Skill" -> "📘 Using a skill";
      case "Bash" -> {
        if (in.path("command").asText("").contains("$ANDITU_URL/logins/open")) yield "🔐 Signing in";
        if (in.path("command").asText("").contains("$ANDITU_URL/logins/read")) yield "🔐 Reading your account";
        if (in.path("command").asText("").matches("(?s).*\\$ANDITU_URL/memory/(search|first|chats).*")) yield "🧠 Looking back in memory";
        if (in.path("command").asText("").matches("(?s).*\\$ANDITU_URL/(memory/fact|self/).*")) yield "📝 Saving that to memory";
        if (in.path("command").asText("").contains("$ANDITU_URL")) yield null;
        String words = in.path("description").asText("").replaceAll("\\s+", " ").strip();
        yield "⚙️ " + (words.isEmpty() ? "Running a command" : cut(words, 80));
      }
      default -> null;
    };
  }

  // host and path only: what follows the ? can hold a token
  private static String page(String url) {
    try {
      URI u = URI.create(url.strip());
      if (u.getHost() == null) return "a web page";
      String path = u.getPath() == null ? "" : u.getPath().replaceAll("/+$", "");
      return cut(u.getHost().replaceFirst("^www\\.", "") + path, 50);
    } catch (IllegalArgumentException e) {
      return "a web page";
    }
  }

  private static String cut(String text, int max) {
    return text.length() <= max ? text : text.substring(0, max) + "...";
  }

  /** The answer is next: show any step not shown yet, then stop. */
  @Override
  public void close() {
    drawing.lock();
    try {
      over = true;
      draw(0);
    } catch (RuntimeException e) {
      // the answer matters more than the last note
    } finally {
      drawing.unlock();
    }
  }
}
