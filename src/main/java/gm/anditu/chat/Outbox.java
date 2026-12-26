package gm.anditu.chat;

import gm.anditu.memory.Db;
import java.util.List;
import org.springframework.stereotype.Component;

/** Sends again what an app did not take. */
@Component
public class Outbox {
  public record Row(long id, String channel, String chatId, String text, int tries) {}

  public static final int MAX_TRIES = 8;
  private static final long FIRST_GAP = 30_000;
  private final Db db;

  public Outbox(Db db) {
    this.db = db;
  }

  public void add(String channel, String chatId, String text) {
    db.sql("INSERT INTO outbox(channel,chat_id,text,next_at) VALUES (?,?,?,?)")
        .params(channel, chatId, text, System.currentTimeMillis() + FIRST_GAP).update();
  }

  public List<Row> due(long now) {
    return db.sql("SELECT id, channel, chat_id, text, tries FROM outbox WHERE next_at<=? ORDER BY id LIMIT 50").params(now)
        .query((rs, i) -> new Row(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getInt(5))).list();
  }

  public void done(long id) {
    db.sql("DELETE FROM outbox WHERE id=?").params(id).update();
  }

  public boolean failed(Row r, long now) {
    int tries = r.tries() + 1;
    if (tries >= MAX_TRIES) {
      done(r.id());
      return false;
    }
    db.sql("UPDATE outbox SET tries=?, next_at=? WHERE id=?").params(tries, now + (FIRST_GAP << tries), r.id()).update();
    return true;
  }
}
