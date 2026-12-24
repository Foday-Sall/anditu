package gm.anditu;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Creates the schema once, then hands out the JDBC client. One file holds all memory, queue and tasks. */
@Component
public class Db {
  private static final String SCHEMA = """
      CREATE TABLE IF NOT EXISTS messages (id INTEGER PRIMARY KEY AUTOINCREMENT, ts TEXT NOT NULL DEFAULT (datetime('now')), channel TEXT NOT NULL, chat_id TEXT NOT NULL, sender TEXT NOT NULL, role TEXT NOT NULL, direction TEXT NOT NULL, text TEXT NOT NULL);
      CREATE VIRTUAL TABLE IF NOT EXISTS messages_fts USING fts5(text, content='messages', content_rowid='id', tokenize='unicode61');
      CREATE TRIGGER IF NOT EXISTS messages_to_fts AFTER INSERT ON messages BEGIN INSERT INTO messages_fts(rowid, text) VALUES (new.id, new.text); END;
      CREATE INDEX IF NOT EXISTS idx_messages_role ON messages(role, id);
      CREATE INDEX IF NOT EXISTS idx_messages_ts ON messages(ts);
      CREATE TABLE IF NOT EXISTS facts (key TEXT PRIMARY KEY, value TEXT NOT NULL, updated TEXT NOT NULL DEFAULT (datetime('now')));
      CREATE TABLE IF NOT EXISTS sessions (chat_key TEXT PRIMARY KEY, session_id TEXT NOT NULL);
      CREATE TABLE IF NOT EXISTS tasks (id INTEGER PRIMARY KEY AUTOINCREMENT, run_at INTEGER NOT NULL, repeat_ms INTEGER, channel TEXT NOT NULL, chat_id TEXT NOT NULL, prompt TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'pending');
      CREATE INDEX IF NOT EXISTS idx_tasks_due ON tasks(status, run_at);
      CREATE TABLE IF NOT EXISTS queue (id INTEGER PRIMARY KEY AUTOINCREMENT, dedupe TEXT NOT NULL UNIQUE, status TEXT NOT NULL DEFAULT 'pending', payload TEXT NOT NULL, created INTEGER NOT NULL DEFAULT (strftime('%s','now')));
      CREATE INDEX IF NOT EXISTS idx_queue_pending ON queue(id) WHERE status='pending';
      """;

  private final JdbcClient jdbc;

  public Db(JdbcClient jdbc) {
    this.jdbc = jdbc;
    // split at ";" + newline only: the trigger keeps its inner ";" because its body sits on one line
    for (String ddl : SCHEMA.split(";\\s*\\n")) if (!ddl.isBlank()) jdbc.sql(ddl).update();
  }

  JdbcClient.StatementSpec sql(String sql) {
    return jdbc.sql(sql);
  }
}
