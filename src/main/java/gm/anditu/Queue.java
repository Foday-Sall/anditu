package gm.anditu;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Durable inbox: a message is written here before work starts, so a crash or restart loses nothing. */
@Component
public class Queue {
  public record Row(long id, String payload) {}

  private final Db db;

  public Queue(Db db) {
    this.db = db;
  }

  /** Returns the new row id, or -1 when this dedupe key was already seen (webhook retries). */
  public long add(String dedupe, String payload) {
    String key = dedupe == null ? UUID.randomUUID().toString() : dedupe;
    int added = db.sql("INSERT OR IGNORE INTO queue(dedupe,payload) VALUES (?,?)").params(key, payload).update();
    if (added == 0) return -1;
    return db.sql("SELECT id FROM queue WHERE dedupe=?").params(key).query(Long.class).single();
  }

  public void done(long id) {
    db.sql("UPDATE queue SET status='done' WHERE id=?").params(id).update();
  }

  public List<Row> pending() {
    return db.sql("SELECT id, payload FROM queue WHERE status='pending' ORDER BY id")
        .query((rs, i) -> new Row(rs.getLong(1), rs.getString(2))).list();
  }

  /** Keep a week of done rows so late webhook retries still dedupe. */
  public void prune() {
    db.sql("DELETE FROM queue WHERE status='done' AND created < strftime('%s','now') - 604800").update();
  }
}
