package gm.anditu.tasks;

import gm.anditu.memory.Db;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Scheduled tasks. */
@Component
public class Tasks {
  public record Task(long id, long runAt, Long repeatMs, String channel, String chatId, String prompt, boolean quiet, String problem, boolean failed) {}

  private static final int TRIES = 3;
  private static final Pattern REMIND = Pattern.compile("(?is)^(?:please )?(?:send (?:the owner |me )?a )?remind(?:er)?\\b[: ]*(?:(?:the owner|owner|me|them|you)\\b)?[: ]*(?:(?:to|that|about|of)\\b)?[: ]*(\\S.*)$");
  // a reminder that also asks for work is a job, not just words
  private static final Pattern WORK = Pattern.compile("(?i)\\b(search|check|look|find|send|read|open|log|sign|get|fetch|build|make|create|write|download|run|summar\\w*)\\b|https?:|\\?");

  public static final int MOST = 50; // waiting at one time

  private final Db db;

  public Tasks(Db db) {
    this.db = db;
  }

  public void add(long runAt, Long repeatMs, String channel, String chatId, String prompt) {
    add(runAt, repeatMs, channel, chatId, prompt, false);
  }

  public void add(long runAt, Long repeatMs, String channel, String chatId, String prompt, boolean quiet) {
    db.sql("INSERT INTO tasks(run_at,repeat_ms,channel,chat_id,prompt,quiet) VALUES (?,?,?,?,?,?)")
        .params(runAt, repeatMs, channel, chatId, prompt, quiet ? 1 : 0).update();
  }

  public List<Task> due(long now) {
    return list("status='pending' AND run_at<=? ORDER BY run_at", now);
  }

  /** What could not be done in the last week. */
  public List<Task> failures(long now) {
    return list("status='failed' AND run_at>? ORDER BY run_at DESC", now - 7 * 86_400_000L);
  }

  private List<Task> list(String which, long time) {
    return db.sql("SELECT id, run_at, repeat_ms, channel, chat_id, prompt, quiet, problem, status FROM tasks WHERE " + which)
        .params(time).query((rs, i) -> {
          long repeat = rs.getLong(3);
          Long repeatMs = rs.wasNull() ? null : repeat;
          return new Task(rs.getLong(1), rs.getLong(2), repeatMs, rs.getString(4), rs.getString(5), rs.getString(6), rs.getInt(7) == 1, rs.getString(8), "failed".equals(rs.getString(9)));
        }).list();
  }

  public boolean full() {
    return db.sql("SELECT count(*) FROM tasks WHERE status='pending'").query(Integer.class).single() >= MOST;
  }

  public List<Task> pending() {
    return due(Long.MAX_VALUE);
  }

  public boolean cancel(long id) {
    return db.sql("UPDATE tasks SET status='cancelled' WHERE id=? AND status IN ('pending','failed')").params(id).update() > 0;
  }

  /** The words of a plain reminder, which needs no Claude to pass on. Empty when there is work to do. */
  public static Optional<String> reminder(String prompt) {
    Matcher m = REMIND.matcher(prompt.strip());
    return m.matches() && !WORK.matcher(m.group(1)).find() ? Optional.of(m.group(1).strip()) : Optional.empty();
  }

  /** Puts a one-time job back for later. False when it had its three tries, or runs again by itself. */
  public boolean retry(long id, long at, String problem) {
    return db.sql("UPDATE tasks SET status='pending', run_at=?, tries=tries+1, problem=? WHERE id=? AND repeat_ms IS NULL AND tries<? AND status<>'cancelled'")
        .params(at, problem, id, TRIES - 1).update() > 0;
  }

  /** Shown on the dashboard. A repeating job stays in the list and gets its next turn. */
  public void failed(long id, String problem) {
    db.sql("UPDATE tasks SET status=CASE WHEN repeat_ms IS NULL THEN 'failed' ELSE status END, problem=? WHERE id=? AND status<>'cancelled'").params(problem, id).update();
  }

  public void worked(long id) {
    db.sql("UPDATE tasks SET problem='' WHERE id=? AND problem<>''").params(id).update();
  }

  public boolean repeats(long id) {
    return db.sql("SELECT count(*) FROM tasks WHERE id=? AND status='pending' AND repeat_ms IS NOT NULL").params(id).query(Integer.class).single() > 0;
  }

  // only the turn it was read for: a job that failed at once may already have a new time
  public void advance(Task t, long now) {
    if (t.repeatMs() == null || t.repeatMs() <= 0) {
      db.sql("UPDATE tasks SET status='done' WHERE id=? AND run_at=? AND status='pending'").params(t.id(), t.runAt()).update();
      return;
    }
    long next = t.runAt() + t.repeatMs() * ((now - t.runAt()) / t.repeatMs() + 1);
    db.sql("UPDATE tasks SET run_at=? WHERE id=?").params(next, t.id()).update();
  }
}
