package gm.anditu.safety;

import gm.anditu.tasks.When;
import gm.anditu.Settings;
import gm.anditu.chat.Channel;
import gm.anditu.chat.Inbound;
import gm.anditu.chat.Markup;
import gm.anditu.logins.Login;
import gm.anditu.memory.Db;
import gm.anditu.people.Access;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Asks the owner yes, always or no, and waits. No answer means no. */
@Component
public class Approvals {
  private static final Logger log = LoggerFactory.getLogger(Approvals.class);
  private static final Set<String> YES = Set.of("y", "yes", "yeah", "yep", "approve", "allow");
  private static final Set<String> VAGUE = Set.of("ok", "okay", "sure", "goahead", "doit");
  private static final Set<String> NO = Set.of("n", "no", "nope", "deny", "cancel", "stop", "dont");
  private static final Set<String> ALWAYS = Set.of("always", "yesalways", "alwaysallow", "allowalways");
  private static final Set<String> SHOW = Set.of("details", "detail", "show", "showme");
  // 4 to 10 characters with a digit in them, as in "G-123456" or "123 456"
  private static final Pattern CODE = Pattern.compile("\\s*(?:G-)?((?=\\D*\\d)[A-Za-z0-9](?:[ -]?[A-Za-z0-9]){3,9})\\s*");
  private static final int MAX_SHOWN = 3000;
  public static final String WEB = "web pages";

  private record Question(Inbound turn, String chatKey, String detail, String rule, AtomicBoolean always, AtomicLong sent, CompletableFuture<Boolean> answer, AtomicReference<String> code) {}

  private final Map<String, Channel> channels;
  private final Settings s;
  private final Db db;
  private final Map<String, Inbound> current = new ConcurrentHashMap<>();
  private final ReentrantLock one = new ReentrantLock();
  private volatile Question pending;
  // chat -> what one yes covers for the rest of this message: reading the web, or a website login
  private final Map<String, Set<String>> granted = new ConcurrentHashMap<>();
  private final AtomicInteger refused = new AtomicInteger();
  public volatile long yesDelayMillis;

  public Approvals(List<Channel> all, Settings s, Db db) {
    this.db = db;
    this.yesDelayMillis = s.yesDelayMillis();
    this.channels = all.stream().collect(Collectors.toMap(Channel::name, Function.identity()));
    this.s = s;
  }

  public void begin(String chatKey, Inbound turn) {
    current.put(chatKey, turn);
    granted.put(chatKey, ConcurrentHashMap.newKeySet());
    if (quiet(turn) && turn.text().startsWith(Inbound.ASKED + Inbound.WARY)) outside(chatKey);
  }

  public void drop(String chatKey) {
    current.remove(chatKey);
    granted.remove(chatKey);
    Question q = pending;
    if (q != null && q.chatKey().equals(chatKey)) q.answer().complete(false);
  }

  public List<String> allowed() {
    return db.sql("SELECT rule FROM allowed ORDER BY rule").query(String.class).list();
  }

  public void unallow() {
    db.sql("DELETE FROM allowed").update();
  }

  public int refused() {
    return refused.get();
  }

  public boolean waiting(String chatKey) {
    Question q = pending;
    return q != null && q.chatKey().equals(chatKey);
  }

  public boolean granted(String chatKey, String rule) {
    return granted.getOrDefault(chatKey, Set.of()).contains(rule);
  }

  /** Counts as approved without a question, only while a message of the owner's is being answered. */
  public boolean use(String chatKey, String rule) {
    return current.get(chatKey) != null && grant(chatKey, rule);
  }

  /** The owner is typing right now, named a time, and nothing from a website has been read for it. */
  public boolean ordered(String chatKey) {
    return timed(chatKey) && !wary(chatKey);
  }

  /** The owner is typing right now, and named a time. */
  public boolean timed(String chatKey) {
    Inbound turn = current.get(chatKey);
    return turn != null && turn.owner() && !turn.scheduled() && turn.media() == null && When.said(turn.text());
  }

  public boolean wary(String chatKey) {
    return !granted.getOrDefault(chatKey, Set.of()).isEmpty();
  }

  private static final String OUTSIDE = "outside words", HELD = "left out";

  private static boolean quiet(Inbound turn) {
    return turn != null && turn.scheduled() && turn.text().startsWith(Inbound.ASKED);
  }

  /** Words of other people were read for this message: a web page, or a contact's chat. */
  public void outside(String chatKey) {
    Set<String> now = granted.get(chatKey);
    if (now != null) now.add(OUTSIDE);
  }

  /** A timed job that has read other people's words, with the owner not looking on. */
  public boolean unwatched(String chatKey) {
    return quiet(current.get(chatKey)) && granted(chatKey, OUTSIDE);
  }

  /** A timed job left a step out, because of what it had read. */
  public boolean leftOut(String chatKey) {
    return granted(chatKey, HELD);
  }

  /** A timed job may click and type on the website it was sent to. */
  public boolean mayClick(String chatKey, String what) {
    return quiet(current.get(chatKey)) && !Rules.deletes(what);
  }

  private boolean grant(String chatKey, String rule) {
    Set<String> now = granted.get(chatKey);
    if (now != null && coversMessage(rule)) {
      now.add(rule);
      now.add(OUTSIDE);
    }
    return true;
  }

  private static boolean coversMessage(String rule) {
    return rule != null && (rule.equals(WEB) || rule.startsWith(Login.RULE));
  }

  public boolean ask(String chatKey, String what) {
    return ask(chatKey, what, null);
  }

  public boolean ask(String chatKey, String what, String rule) {
    return ask(chatKey, what, null, rule);
  }

  public boolean ask(String chatKey, String what, String detail, String rule) {
    Inbound turn = current.get(chatKey);
    if (turn == null) return false;
    if (quiet(turn)) {
      // it has read a website or someone's chat, which may hold a trick: signing in and reading go on, anything else is left out, not asked
      if (granted(chatKey, OUTSIDE) && !coversMessage(rule)) {
        granted.getOrDefault(chatKey, new HashSet<>()).add(HELD);
        return false;
      }
      // the owner asked for this job and gave it a time: it is not asked again, except before deleting, which cannot be taken back
      if (!Rules.deletes(what, detail, rule)) return grant(chatKey, rule);
    }
    one.lock();
    try {
      if (current.get(chatKey) != turn) return false;
      if (rule != null && db.sql("SELECT count(*) FROM allowed WHERE rule = ?").param(rule).query(Integer.class).single() > 0) return grant(chatKey, rule);
      if (rule != null && granted(chatKey, rule)) return true;
      Question q = new Question(turn, chatKey, detail, rule, new AtomicBoolean(), new AtomicLong(), new CompletableFuture<>(), null);
      Channel channel = channels.get(turn.channel());
      String shown = what.length() > MAX_SHOWN ? sendWhole(channel, turn.chatId(), what) : what;
      pending = q;
      if (current.get(chatKey) != turn) return false;
      String how = rule == null ? "Reply yes or no."
          : WEB.equals(rule) ? "Reply yes, always or no.\nYes covers every page for this question. Always means: never ask before reading web pages."
          : coversMessage(rule) ? "Reply yes or no.\nWhile you stay signed in I will not ask again. I still ask before I click or type anything there."
          : "Reply yes, always or no.\nAlways means: never ask again for this "
              + (rule.startsWith("site ") ? "website (" + rule.substring(5) + ")." : "exact command.");
      if (detail != null) how += "\nSend details to see exactly what it does.";
      channel.send(turn.chatId(), Markup.QUESTION + shown + "\n\n" + how);
      q.sent().set(System.currentTimeMillis());
      boolean yes = q.answer().get(s.approvalSeconds(), TimeUnit.SECONDS);
      if (yes) grant(chatKey, rule);
      if (!yes) refused.incrementAndGet();
      if (yes && q.always().get()) db.sql("INSERT OR IGNORE INTO allowed (rule) VALUES (?)").param(rule).update();
      return yes;
    } catch (Exception e) {
      log.warn("approval not given: {}", e.getClass().getSimpleName());
      refused.incrementAndGet();
      return false;
    } finally {
      pending = null;
      one.unlock();
    }
  }

  /** Asks for a one-time code a website sent. Null when the owner says no or does not answer. */
  public String askCode(String chatKey, String what) {
    Inbound turn = current.get(chatKey);
    if (turn == null) return null;
    one.lock();
    try {
      Question q = new Question(turn, chatKey, null, null, new AtomicBoolean(), new AtomicLong(), new CompletableFuture<>(), new AtomicReference<>());
      pending = q;
      if (current.get(chatKey) != turn) return null;
      channels.get(turn.channel()).send(turn.chatId(), what);
      // the browser that waits for the code is closed after five and a half minutes
      return q.answer().get(Math.min(s.approvalSeconds(), 240), TimeUnit.SECONDS) ? q.code().get() : null;
    } catch (Exception e) {
      log.warn("code not given: {}", e.getClass().getSimpleName());
      return null;
    } finally {
      pending = null;
      one.unlock();
    }
  }

  private static String sendWhole(Channel channel, String chatId, String what) throws IOException {
    Path file = Files.createTempFile("anditu-change-", ".txt");
    try {
      Files.writeString(file, what);
      channel.sendFile(chatId, file);
    } finally {
      Files.deleteIfExists(file);
    }
    return what.substring(0, MAX_SHOWN / 2) + "\n... (cut here: all " + what.length() + " characters are in the file above)";
  }

  private static boolean askedOf(Inbound asked, Inbound in) {
    return in.channel().equals(asked.channel()) && Access.clean(in.chatId()).equals(Access.clean(asked.chatId()));
  }

  public boolean answer(Inbound in) {
    Question q = pending;
    if (q == null || !in.owner() || !askedOf(q.turn(), in)) return false;
    String word = in.text().toLowerCase().replaceAll("[^a-z]", "");
    if (NO.contains(word)) {
      q.answer().complete(false);
      return true;
    }
    if (q.code() != null) {
      var code = CODE.matcher(in.text());
      if (!code.matches()) return false;
      q.code().set(code.group(1).replaceAll("[ -]", ""));
      q.answer().complete(true);
      return true;
    }
    if (q.detail() != null && SHOW.contains(word)) {
      show(q);
      return true;
    }
    boolean always = ALWAYS.contains(word);
    if (!always && !YES.contains(word)) {
      if (!VAGUE.contains(word)) return false;
      hint(q, "To allow it, reply yes.");
    } else if (yesDelayMillis > 0 && (q.sent().get() == 0 || System.currentTimeMillis() - q.sent().get() < yesDelayMillis)) {
      hint(q, "That came before you could read my question. If you mean yes to it, reply yes again.");
    } else if (always && q.rule() == null) {
      hint(q, "This one is asked every time. Reply yes or no.");
    } else {
      q.always().set(always);
      q.answer().complete(true);
    }
    return true;
  }

  /** A tapped button on the newest question. They are looking at it, so it is never "too early" like a typed yes. */
  public boolean tap(Inbound in) {
    Question q = pending;
    // not delivered yet: the tapped button belongs to an older question
    if (q == null || q.sent().get() == 0 || q.code() != null || !in.owner() || !askedOf(q.turn(), in)) return false;
    boolean always = "always".equals(in.text());
    if (always && q.rule() == null) return false;
    q.always().set(always);
    q.answer().complete(!"no".equals(in.text()));
    return true;
  }

  /** A new message instead of yes or no: the owner moved on, so the waiting action is not done. */
  public boolean moveOn(Inbound in) {
    Question q = pending;
    if (q == null || !in.owner() || "scheduler".equals(in.senderId()) || !askedOf(q.turn(), in)) return false;
    // sent before they could have read the question: not an answer to it
    if (q.sent().get() == 0 || System.currentTimeMillis() - q.sent().get() < yesDelayMillis) return false;
    if (q.code() != null) {
      hint(q, "I am still waiting for the code. Reply with it, or no.");
      return false;
    }
    drop(q.chatKey());
    return true;
  }

  private void show(Question q) {
    Thread.startVirtualThread(() -> {
      try {
        Channel channel = channels.get(q.turn().channel());
        String all = q.detail().length() > MAX_SHOWN ? sendWhole(channel, q.turn().chatId(), q.detail()) : q.detail();
        channel.send(q.turn().chatId(), Markup.EXACT + all);
      } catch (IOException | RuntimeException e) {
        log.warn("details not sent: {}", e.getClass().getSimpleName());
      }
    });
  }

  private void hint(Question q, String text) {
    Thread.startVirtualThread(() -> {
      try {
        channels.get(q.turn().channel()).send(q.turn().chatId(), text);
      } catch (RuntimeException e) {
        log.warn("hint not sent: {}", e.getClass().getSimpleName());
      }
    });
  }
}
