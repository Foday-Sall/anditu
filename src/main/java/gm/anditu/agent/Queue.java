package gm.anditu.agent;

import gm.anditu.memory.Db;
import java.util.List;
import java.util.UUID;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Saves each message before work starts, so a restart loses none. */
@Component
public class Queue {
  public record Row(long id, String payload, boolean started) {}

  private final Db db;

  public Queue(Db db) {
    this.db = db;
  }

  public long add(String dedupe, String payload) {
    String key = dedupe == null ? UUID.randomUUID().toString() : dedupe;
    return db.sql("INSERT OR IGNORE INTO queue(dedupe,payload) VALUES (?,?) RETURNING id").params(key, payload)
        .query(Long.class).optional().orElse(-1L);
  }

  public void started(long id) {
    db.sql("UPDATE queue SET status='started' WHERE id=? AND status='pending'").params(id).update();
  }

  public void done(long id) {
    db.sql("UPDATE queue SET status='done' WHERE id=?").params(id).update();
  }

  public List<Row> pending() {
    return db.sql("SELECT id, payload, status='started' FROM queue WHERE status IN ('pending','started') ORDER BY id")
        .query((rs, i) -> new Row(rs.getLong(1), rs.getString(2), rs.getBoolean(3))).list();
  }

  @Scheduled(fixedDelay = 21_600_000)
  public void prune() {
    db.sql("DELETE FROM queue WHERE status='done' AND created < strftime('%s','now') - 604800").update();
  }
}
