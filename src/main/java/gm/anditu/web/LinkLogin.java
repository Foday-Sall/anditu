package gm.anditu.web;

import gm.anditu.people.Contacts;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** The second lock on the dashboard link: a code sent to the owner's bot. */
@Component
public class LinkLogin {
  private static final long CODE_MILLIS = 300_000, RESEND_MILLIS = 60_000, SESSION_MILLIS = 12 * 3_600_000L;
  private static final int TRIES = 5;

  private final Contacts contacts;
  private final SecureRandom random = new SecureRandom();
  private final Map<String, Long> sessions = new ConcurrentHashMap<>();
  private String code = "";
  private long sentAt;
  private int tries;

  public LinkLogin(Contacts contacts) {
    this.contacts = contacts;
  }

  /** Sends a code, unless one went out a moment ago. False when no bot took it. */
  public synchronized boolean send() {
    long now = System.currentTimeMillis();
    if (now - sentAt < RESEND_MILLIS) return true;
    String fresh = "%06d".formatted(random.nextInt(1_000_000));
    if (!contacts.tellOwner("Your dashboard code: " + fresh + "\nIt works for 5 minutes. Did you not ask for it? Then someone has your password: change it.")) return false;
    code = fresh;
    sentAt = now;
    tries = 0;
    return true;
  }

  /** A signed-in token for the right code, used once. */
  public synchronized Optional<String> accept(String given) {
    if (code.isEmpty() || System.currentTimeMillis() - sentAt > CODE_MILLIS) return Optional.empty();
    if (!MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), code.getBytes(StandardCharsets.UTF_8))) {
      if (++tries >= TRIES) code = "";
      return Optional.empty();
    }
    code = "";
    sentAt = 0;
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    String token = HexFormat.of().formatHex(bytes);
    sessions.values().removeIf(until -> until < System.currentTimeMillis());
    sessions.put(token, System.currentTimeMillis() + SESSION_MILLIS);
    return Optional.of(token);
  }

  public boolean signedIn(String token) {
    Long until = sessions.get(token);
    return until != null && until > System.currentTimeMillis();
  }

  public synchronized void forgetAll() {
    sessions.clear();
    code = "";
  }
}
