package gm.anditu.logins;

import gm.anditu.Settings;
import gm.anditu.memory.Db;
import gm.anditu.websites.Scrapling;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** The saved website logins. Emails and passwords are sealed; names and addresses are not. */
@Component
public class Logins {
  // shown to Claude and to the owner in questions, so only plain characters
  private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} ._-]{0,39}");

  public record Secrets(String email, String password) {}

  private final Db db;
  private final Seal seal;
  private final Path sessions;

  public Logins(Db db, Seal seal, Settings s) throws IOException {
    this.db = db;
    this.seal = seal;
    this.sessions = Path.of(s.dataDir(), "sign-ins").toAbsolutePath();
    Files.createDirectories(sessions);
    Files.setPosixFilePermissions(sessions, PosixFilePermissions.fromString("rwx------"));
  }

  public List<Login> all() {
    return db.sql("SELECT id, name, url, landed FROM logins ORDER BY name").query(Login.class).list();
  }

  public Optional<Login> find(String name) {
    return db.sql("SELECT id, name, url, landed FROM logins WHERE name = ?").param(name.strip()).query(Login.class).optional();
  }

  public Optional<Login> byFile(String file) {
    return all().stream().filter(l -> l.file().equals(file)).findFirst();
  }

  public void put(String name, String address, String email, String password) {
    if (!NAME.matcher(name).matches()) throw new IllegalArgumentException("Use a short name with letters and numbers, like My school.");
    String url = address(address);
    if (email.isEmpty() || email.length() > 200) throw new IllegalArgumentException("Type the email or username you sign in with.");
    if (password.isEmpty() || password.length() > 500) throw new IllegalArgumentException("Type the password for this website.");
    find(name).ifPresent(this::forget);
    db.sql("INSERT INTO logins (name, url, email, password) VALUES (?, ?, ?, ?)").param(name).param(url)
        .param(seal.close(email, url)).param(seal.close(password, url)).update();
  }

  public void remove(String name) {
    find(name).ifPresent(this::forget);
  }

  // with everything that hangs on it: the signed-in session, and an "always" that may not pass to a new address
  private void forget(Login l) {
    db.sql("DELETE FROM logins WHERE id = ?").param(l.id()).update();
    db.sql("DELETE FROM allowed WHERE rule = ?").param(l.rule()).update();
    try {
      Files.deleteIfExists(sessions.resolve(l.file()));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public Secrets secrets(Login l) {
    return db.sql("SELECT email, password FROM logins WHERE id = ?").param(l.id())
        .query((row, n) -> new Secrets(seal.open(row.getString(1), l.url()), seal.open(row.getString(2), l.url()))).single();
  }

  public void landed(Login l, String host) {
    db.sql("UPDATE logins SET landed = ? WHERE id = ?").param(host).param(l.id()).update();
  }

  /** A sign-in that worked is kept until the login is changed or removed, so the owner is not asked again. */
  public boolean signedIn(Login l) {
    return Files.exists(sessions.resolve(l.file()));
  }

  public Path sessions() {
    return sessions;
  }

  /** f***@gmail.com, so the owner can tell two accounts apart. */
  public String hint(Login l) {
    try {
      String email = secrets(l).email();
      int at = email.indexOf('@');
      return email.charAt(0) + "***" + (at > 0 ? email.substring(at) : "");
    } catch (IllegalStateException e) {
      return "Save it again";
    }
  }

  /** The passwords to blank out of messages. A plain word or a phone number is left out: blanking those would eat normal chat. */
  public List<String> passwords() {
    List<String> found = new ArrayList<>();
    for (Login l : all()) {
      try {
        String p = secrets(l).password();
        if (p.length() > 6 && p.chars().anyMatch(Character::isLetter) && !p.chars().allMatch(Character::isLetter)) found.add(p);
      } catch (IllegalStateException e) {
        // one that no longer opens must not stop every message
      }
    }
    return found;
  }

  private static String address(String typed) {
    String url = typed.contains("://") ? typed : "https://" + typed;
    try {
      URI u = URI.create(url);
      String host = u.getHost();
      boolean fine = "https".equalsIgnoreCase(u.getScheme()) && host != null && u.getUserInfo() == null && u.getPort() == -1 && url.length() <= 500
          && host.contains(".") && !host.matches("[0-9.]+") && !Scrapling.isLocalName(url);
      if (fine) return url;
    } catch (IllegalArgumentException e) {
      // said below
    }
    throw new IllegalArgumentException("Paste the address of the sign-in page, like https://school.gm/login.");
  }
}
