package gm.anditu.tasks;

import gm.anditu.memory.Db;
import java.util.List;
import org.springframework.stereotype.Component;

/** Scheduled tasks. */
@Component
public class Tasks {
  public record Task(long id, long runAt, Long repeatMs, String channel, String chatId, String prompt, boolean quiet) {}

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
    return db.sql("SELECT id, run_at, repeat_ms, channel, chat_id, prompt, quiet FROM tasks WHERE status='pending' AND run_at<=? ORDER BY run_at")
        .params(now).query((rs, i) -> {
          long repeat = rs.getLong(3);
          Long repeatMs = rs.wasNull() ? null : repeat;
          return new Task(rs.getLong(1), rs.getLong(2), repeatMs, rs.getString(4), rs.getString(5), rs.getString(6), rs.getInt(7) == 1);
        }).list();
  }

  public boolean full() {
    return db.sql("SELECT count(*) FROM tasks WHERE status='pending'").query(Integer.class).single() >= MOST;
  }

  public List<Task> pending() {
    return due(Long.MAX_VALUE);
  }

  public boolean cancel(long id) {
    return db.sql("UPDATE tasks SET status='cancelled' WHERE id=? AND status='pending'").params(id).update() > 0;
  }

  public void advance(Task t, long now) {
    if (t.repeatMs() == null || t.repeatMs() <= 0) {
      db.sql("UPDATE tasks SET status='done' WHERE id=?").params(t.id()).update();
      return;
    }
    long next = t.runAt() + t.repeatMs() * ((now - t.runAt()) / t.repeatMs() + 1);
    db.sql("UPDATE tasks SET run_at=? WHERE id=?").params(next, t.id()).update();
  }
}
