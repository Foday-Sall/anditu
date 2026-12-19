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
          Long repeatMs = rs.wasNull() ? null : repeat; // must be asked right after reading the column
          return new Task(rs.getLong(1), rs.getLong(2), repeatMs, rs.getString(4), rs.getString(5), rs.getString(6));
        }).list();
  }

  /** Repeating tasks move to their next slot, one-shot tasks are marked done. */
  public void advance(Task t, long now) {
    if (t.repeatMs() == null) db.sql("UPDATE tasks SET status='done' WHERE id=?").params(t.id()).update();
    else db.sql("UPDATE tasks SET run_at=? WHERE id=?").params(now + t.repeatMs(), t.id()).update();
  }
}
