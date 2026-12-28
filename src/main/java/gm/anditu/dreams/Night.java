package gm.anditu.dreams;

import gm.anditu.Settings;
import gm.anditu.agent.Claude;
import gm.anditu.agent.Models;
import gm.anditu.memory.Store;
import gm.anditu.people.Contacts;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** When Anditu dreams, what the owner may change about it, and the news in the morning. */
@Component
public class Night {
  private static final int WINDOW = 4; // hours after the chosen one in which it may still start
  private static final int MORNING = 8;
  private static final int QUIET = 30; // minutes without a message from the owner

  private final Dreamer dreamer;
  private final Diary diary;
  private final Undo undo;
  private final Store store;
  private final Claude claude;
  private final Contacts contacts;
  private final ZoneId zone;
  private final AtomicBoolean asleep = new AtomicBoolean();

  public Night(Dreamer dreamer, Diary diary, Undo undo, Store store, Claude claude, Contacts contacts, Settings s) {
    this.dreamer = dreamer;
    this.diary = diary;
    this.undo = undo;
    this.store = store;
    this.claude = claude;
    this.contacts = contacts;
    this.zone = ZoneId.of(s.tz());
  }

  @Scheduled(initialDelay = 120_000, fixedDelay = 300_000)
  public void look() {
    look(LocalDateTime.now(zone));
  }

  void look(LocalDateTime now) {
    String news = store.get("dream.news");
    // told in the morning: a phone should not ring at 3
    if (!news.isEmpty() && now.getHour() >= MORNING && contacts.tellOwner(news)) store.set("dream.news", "");
    String today = now.toLocalDate().toString();
    boolean time = Math.floorMod(now.getHour() - hour(), 24) < WINDOW;
    if (!on() || !time || today.equals(store.get("dream.day")) || diary.quietMinutes() < QUIET || !dreamer.anything()) return;
    store.set("dream.day", today); // once a night, whatever comes of it
    start(true);
  }

  /** False when it is already dreaming. */
  boolean start(boolean tellLater) {
    if (!asleep.compareAndSet(false, true)) return false;
    Thread.startVirtualThread(() -> {
      String news;
      try {
        Dreamer.Result result = dreamer.dream(model());
        news = tell(result);
        if (!result.quiet()) claude.wake();
      } catch (RuntimeException e) {
        LoggerFactory.getLogger(Night.class).warn("dream failed: {}", e.getClass().getSimpleName());
        news = "My dream was cut off, so part of my memory is not tidied yet. I will try again next night.";
      } finally {
        asleep.set(false);
      }
      store.set("dream.last", LocalDateTime.now(zone).withNano(0).toString().replace('T', ' ').substring(0, 16));
      if (news.isEmpty() && tellLater) return;
      if (news.isEmpty()) news = "Nothing new to dream about.";
      if (tellLater) store.set("dream.news", news);
      else contacts.tellOwner(news);
    });
    return true;
  }

  private static String tell(Dreamer.Result r) {
    if (!r.problem().isEmpty() && r.quiet()) return "I could not dream: " + r.problem() + ". I will try again next night.";
    if (r.quiet()) return "";
    String lessons = r.lessons().stream().limit(5).map(l -> "- " + (l.length() > 120 ? l.substring(0, 120) + "..." : l)).collect(Collectors.joining("\n"));
    return "**I slept on it.**\n"
        + "- " + r.kept() + " things written in my diary\n"
        + "- " + r.dropped() + " old or repeated notes cleared\n"
        + "- " + r.hidden() + " small talk messages taken out of search"
        + (lessons.isEmpty() ? "" : "\n\n**What I learned**\n" + lessons)
        + "\n\nSend /dream diary to read it, or /dream undo to take it back.";
  }

  /** The answer to /dream and the words after it. */
  public String command(String words) {
    String[] w = words.strip().toLowerCase().split("\\s+");
    switch (w[0]) {
      case "now", "":
        return start(false) ? "Dreaming now with " + model() + ". I will tell you when I wake up." : "I am already dreaming.";
      case "on", "off":
        store.set("dream.on", w[0]);
        return "on".equals(w[0]) ? "Dreams are on, every night around " + hour() + ":00." : "Dreams are off.";
      case "undo":
        if (asleep()) return "I am dreaming right now. Try again when I wake up.";
        return takeBack() ? "Taken back. My memory is as it was before the last dream." : "There is no dream to take back.";
      case "diary":
        var lines = diary.latest(true, 15).reversed();
        return lines.isEmpty() ? "My diary is empty. It fills up while I dream." : lines.stream().map(l -> "- " + l.day() + ": " + l.text()).collect(Collectors.joining("\n"));
      default:
        if (!Models.ALL.containsKey(w[0])) {
          return "Dreams are " + (on() ? "on" : "off") + ", around " + hour() + ":00, with " + model() + ".\n\n"
              + "/dream: dream now\n/dream diary: read the diary\n/dream undo: take back the last one\n/dream on or off\n/dream opus, sonnet or haiku";
        }
        store.set("dream.model", w[0]);
        return "I will dream with " + w[0] + ".";
    }
  }

  boolean takeBack() {
    if (!asleep.compareAndSet(false, true)) return false;
    try {
      boolean done = undo.last();
      if (done) claude.wake();
      return done;
    } finally {
      asleep.set(false);
    }
  }

  void save(boolean on, int hour, String model) {
    if (hour < 0 || hour > 23 || !Models.ALL.containsKey(model)) throw new IllegalArgumentException("Choose a time and a model.");
    store.set("dream.on", on ? "on" : "off");
    store.set("dream.hour", String.valueOf(hour));
    store.set("dream.model", model);
  }

  boolean on() {
    return !"off".equals(store.get("dream.on"));
  }

  int hour() {
    String hour = store.get("dream.hour");
    return hour.isEmpty() ? 3 : Integer.parseInt(hour);
  }

  String model() {
    String model = store.get("dream.model");
    return model.isEmpty() ? "opus" : model;
  }

  boolean asleep() {
    return asleep.get();
  }

  String last() {
    return store.get("dream.last");
  }

  List<Diary.Line> diary() {
    return diary.latest(true, 6);
  }
}
