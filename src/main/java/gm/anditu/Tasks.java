package gm.anditu;

import java.util.List;
import org.springframework.stereotype.Component;

/** Scheduled tasks. channel + chatId is where the answer goes ("reply to"), chosen when the task is made. */
@Component
public class Tasks {
  public record Task(long id, long runAt, Long repeatMs, String channel, String chatId, String prompt) {}

  private final Db db;

  public Tasks(Db db) {
    this.db = db;
  }

  public void add(long runAt, Long repeatMs, String channel, String chatId, String prompt) {
    db.sql("INSERT INTO tasks(run_at,repeat_ms,channel,chat_id,prompt) VALUES (?,?,?,?,?)")
        .params(runAt, repeatMs, channel, chatId, prompt).update();
  }

  public List<Task> due(long now) {
    return db.sql("SELECT id, run_at, repeat_ms, channel, chat_id, prompt FROM tasks WHERE status='pending' AND run_at<=? ORDER BY run_at")
        .params(now).query((rs, i) -> {
          long repeat = rs.getLong(3);
          Long repeatMs = rs.wasNull() ? null : repeat; // wasNull must be asked right after reading the column
          return new Task(rs.getLong(1), rs.getLong(2), repeatMs, rs.getString(4), rs.getString(5), rs.getString(6));
        }).list();
  }

  public List<Task> pending() {
    return due(Long.MAX_VALUE);
  }

  /** True when a pending task with this id existed. */
  public boolean cancel(long id) {
    return db.sql("UPDATE tasks SET status='cancelled' WHERE id=? AND status='pending'").params(id).update() > 0;
  }

  /**
   * One-shot tasks are marked done. Repeating ones move to their next slot on the original grid (no drift from the
   * 5-second tick), and slots missed while Anditu was down are skipped, not fired in a burst.
   */
  public void advance(Task t, long now) {
    if (t.repeatMs() == null || t.repeatMs() <= 0) {
      db.sql("UPDATE tasks SET status='done' WHERE id=?").params(t.id()).update();
      return;
    }
    long next = t.runAt() + t.repeatMs() * ((now - t.runAt()) / t.repeatMs() + 1);
    db.sql("UPDATE tasks SET run_at=? WHERE id=?").params(next, t.id()).update();
  }
}
