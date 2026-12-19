package gm.anditu;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Shared memory. Every message from every channel lands in one table (tagged with channel and time),
 * so the agent sees WhatsApp and Telegram as one conversation. FTS5 gives fast search over all of it.
 */
@Component
public class Memory {
  public record Hit(String ts, String channel, String sender, String direction, String text) {}

  private final Db db;

  public Memory(Db db) {
    this.db = db;
  }

  public void log(String channel, String chatId, String sender, String role, String direction, String text) {
    Long id = db.sql("INSERT INTO messages(channel,chat_id,sender,role,direction,text) VALUES (?,?,?,?,?,?) RETURNING id")
        .params(channel, chatId, sender, role, direction, text).query(Long.class).single();
    db.sql("INSERT INTO messages_fts(rowid,text) VALUES (?,?)").params(id, text).update();
  }

  /** Every word must match (AND). Words are quoted so FTS5 syntax in user text cannot break the query. */
  public List<Hit> search(String q, int limit) {
    String match = Arrays.stream(q.split("[^\\p{L}\\p{N}]+")).filter(w -> !w.isBlank())
        .map(w -> "\"" + w + "\"").collect(Collectors.joining(" "));
    if (match.isEmpty()) return List.of();
    return db.sql("""
        SELECT m.ts, m.channel, m.sender, m.direction, snippet(messages_fts, 0, '[', ']', '...', 16)
        FROM messages_fts JOIN messages m ON m.id = messages_fts.rowid
        WHERE messages_fts MATCH ? ORDER BY rank LIMIT ?""")
        .params(match, limit).query((rs, i) -> hit(rs)).list();
  }

  public List<Hit> recent(int n) {
    List<Hit> rows = new ArrayList<>(db.sql("SELECT ts, channel, sender, direction, text FROM messages ORDER BY id DESC LIMIT ?")
        .params(n).query((rs, i) -> hit(rs)).list());
    Collections.reverse(rows);
    return rows;
  }

  public void setFact(String key, String value) {
    db.sql("INSERT INTO facts(key,value) VALUES (?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value, updated=datetime('now')")
        .params(key, value).update();
  }

  public Map<String, String> facts() {
    Map<String, String> out = new LinkedHashMap<>();
    db.sql("SELECT key, value FROM facts ORDER BY key").query((rs, i) -> out.put(rs.getString(1), rs.getString(2))).list();
    return out;
  }

  public Optional<String> sessionId(String chatKey) {
    return db.sql("SELECT session_id FROM sessions WHERE chat_key=?").params(chatKey).query(String.class).optional();
  }

  public void saveSession(String chatKey, String sessionId) {
    db.sql("INSERT INTO sessions(chat_key,session_id) VALUES (?,?) ON CONFLICT(chat_key) DO UPDATE SET session_id=excluded.session_id")
        .params(chatKey, sessionId).update();
  }

  public void dropSession(String chatKey) {
    db.sql("DELETE FROM sessions WHERE chat_key=?").params(chatKey).update();
  }

  private static Hit hit(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new Hit(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5));
  }
}
