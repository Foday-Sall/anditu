package gm.anditu.memory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The database tables. */
@Component
public class Db {
  private static final String SCHEMA = """
      CREATE TABLE IF NOT EXISTS messages (id INTEGER PRIMARY KEY AUTOINCREMENT, ts TEXT NOT NULL DEFAULT (datetime('now')), channel TEXT NOT NULL, chat_id TEXT NOT NULL, sender TEXT NOT NULL, role TEXT NOT NULL, direction TEXT NOT NULL, text TEXT NOT NULL);
      CREATE VIRTUAL TABLE IF NOT EXISTS messages_fts USING fts5(text, content='messages', content_rowid='id', tokenize='unicode61');
      CREATE TRIGGER IF NOT EXISTS messages_to_fts AFTER INSERT ON messages BEGIN INSERT INTO messages_fts(rowid, text) VALUES (new.id, new.text); END;
      CREATE INDEX IF NOT EXISTS idx_messages_role ON messages(role, id);
      CREATE INDEX IF NOT EXISTS idx_messages_number ON messages((CASE WHEN instr(chat_id,'@')>0 THEN substr(chat_id,1,instr(chat_id,'@')-1) ELSE chat_id END), id);
      CREATE INDEX IF NOT EXISTS idx_messages_ts ON messages(ts);
      CREATE TABLE IF NOT EXISTS facts (key TEXT PRIMARY KEY, value TEXT NOT NULL, updated TEXT NOT NULL DEFAULT (datetime('now')));
      CREATE TABLE IF NOT EXISTS sessions (chat_key TEXT PRIMARY KEY, session_id TEXT NOT NULL);
      CREATE TABLE IF NOT EXISTS tasks (id INTEGER PRIMARY KEY AUTOINCREMENT, run_at INTEGER NOT NULL, repeat_ms INTEGER, channel TEXT NOT NULL, chat_id TEXT NOT NULL, prompt TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'pending');
      CREATE INDEX IF NOT EXISTS idx_tasks_due ON tasks(status, run_at);
      CREATE TABLE IF NOT EXISTS queue (id INTEGER PRIMARY KEY AUTOINCREMENT, dedupe TEXT NOT NULL UNIQUE, status TEXT NOT NULL DEFAULT 'pending', payload TEXT NOT NULL, created INTEGER NOT NULL DEFAULT (strftime('%s','now')));
      CREATE TABLE IF NOT EXISTS outbox (id INTEGER PRIMARY KEY AUTOINCREMENT, channel TEXT NOT NULL, chat_id TEXT NOT NULL, text TEXT NOT NULL, tries INTEGER NOT NULL DEFAULT 0, next_at INTEGER NOT NULL);
      CREATE TABLE IF NOT EXISTS allowed (rule TEXT PRIMARY KEY);
      CREATE TABLE IF NOT EXISTS vault (name TEXT PRIMARY KEY, value TEXT NOT NULL);
      CREATE TABLE IF NOT EXISTS logins (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE COLLATE NOCASE, url TEXT NOT NULL, email TEXT NOT NULL, password TEXT NOT NULL, landed TEXT NOT NULL DEFAULT '');
      CREATE INDEX IF NOT EXISTS idx_queue_pending ON queue(id) WHERE status='pending';
      """;

  private final JdbcClient jdbc;

  public Db(JdbcClient jdbc) {
    this.jdbc = jdbc;
    lock();
    // split at ";" + newline only, so the trigger stays whole
    for (String ddl : SCHEMA.split(";\\s*\\n")) if (!ddl.isBlank()) jdbc.sql(ddl).update();
    // added later, so a database made before has to get it
    if (jdbc.sql("SELECT count(*) FROM pragma_table_info('tasks') WHERE name = 'quiet'").query(Integer.class).single() == 0) {
      jdbc.sql("ALTER TABLE tasks ADD COLUMN quiet INTEGER NOT NULL DEFAULT 0").update();
    }
    if (jdbc.sql("SELECT count(*) FROM pragma_table_info('tasks') WHERE name = 'tries'").query(Integer.class).single() == 0) {
      jdbc.sql("ALTER TABLE tasks ADD COLUMN tries INTEGER NOT NULL DEFAULT 0").update();
      jdbc.sql("ALTER TABLE tasks ADD COLUMN problem TEXT NOT NULL DEFAULT ''").update();
    }
    // people saved with 00 in front of the country code never matched their own messages
    jdbc.sql("UPDATE OR IGNORE facts SET key=replace(key, ':whatsapp:00', ':whatsapp:') WHERE key LIKE '%:whatsapp:00%'").update();
    jdbc.sql("DELETE FROM facts WHERE key LIKE '%:whatsapp:00%'").update();
  }

  // SQLite makes its files readable for every user on the server; these hold private chats
  private void lock() {
    String file = jdbc.sql("SELECT file FROM pragma_database_list WHERE name = 'main'").query(String.class).single();
    for (String end : new String[] {"", "-wal", "-shm"}) {
      Path p = Path.of(file + end);
      try {
        if (Files.exists(p)) Files.setPosixFilePermissions(p, PosixFilePermissions.fromString("rw-------"));
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }

  public JdbcClient.StatementSpec sql(String sql) {
    return jdbc.sql(sql);
  }
}
