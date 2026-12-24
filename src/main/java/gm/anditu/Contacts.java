package gm.anditu;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Everything that reaches other people goes through here: STOP, the daily limit and news about strangers. */
@Component
class Contacts {
  private static final long STRANGER_GAP = 6 * 3_600_000L;
  private final Memory memory;
  private final Store store;
  private final Access access;
  private final Secret secret;
  private final Map<String, Channel> channels;
  private final int dailyLimit;
  private final Map<String, Long> told = new ConcurrentHashMap<>();

  Contacts(Memory memory, Store store, Access access, Secret secret, List<Channel> all,
      @Value("${anditu.daily-limit:50}") int dailyLimit) {
    this.memory = memory;
    this.store = store;
    this.access = access;
    this.secret = secret;
    this.channels = all.stream().collect(Collectors.toMap(Channel::name, Function.identity()));
    this.dailyLimit = dailyLimit;
  }

  boolean paused() {
    return "1".equals(store.get("paused"));
  }

  void pause(boolean on) {
    store.set("paused", on ? "1" : "");
  }

  boolean underLimit() {
    return memory.sentToContacts() < dailyLimit;
  }

  /** The gate already got the owner's yes for this message, now or when it was scheduled. */
  void send(String channel, String to, String text) {
    String id = Access.clean(to);
    if (!"whatsapp".equals(channel) || id.isEmpty()) throw new IllegalArgumentException("contacts are on WhatsApp only, with their number");
    if (paused()) throw new IllegalStateException("sending is paused, the owner can say start");
    if (!underLimit()) throw new IllegalStateException("the daily limit of " + dailyLimit + " messages is reached");
    String safe = Guard.redact(text, List.of(secret.value()));
    channels.get(channel).send(id, safe);
    memory.log(channel, id, "anditu", "sent", "out", safe);
  }

  void sendScheduled(String to, String text) {
    try {
      send("whatsapp", to, text);
      tellOwner("Sent your scheduled message to +" + to + ".");
    } catch (RuntimeException e) {
      tellOwner("Could not send your scheduled message to +" + to + ": " + e.getMessage());
    }
  }

  /** Someone not on the list is never answered; the owner hears of it, at most once in 6 hours per number. */
  void unlisted(String rawId, String name, String text) {
    String id = Access.clean(rawId);
    if (id.isEmpty()) return;
    String said = text.length() > 200 ? text.substring(0, 200) + "..." : text;
    memory.log("whatsapp", id, "not on your list: " + name, "stranger", "in", said);
    if (due(id, STRANGER_GAP)) tellOwner(name + " (+" + id + ") is not on your list and wrote:\n\"" + said + "\"\nI did not answer.");
  }

  void limitReached() {
    if (due("limit", STRANGER_GAP)) tellOwner("Daily limit of " + dailyLimit + " messages reached. I stopped replying to contacts.");
  }

  private boolean due(String key, long gap) {
    long now = System.currentTimeMillis();
    // a flood of new numbers must not flood the owner
    if (told.size() > 30) told.values().removeIf(at -> now - at > gap);
    if (told.size() > 30) return false;
    Long before = told.get(key);
    if (before != null && now - before < gap) return false;
    told.put(key, now);
    return true;
  }

  private void tellOwner(String text) {
    for (String app : new String[] {"whatsapp", "telegram"}) {
      String chat = access.ownerChat(app);
      if (chat == null) continue;
      try {
        channels.get(app).send(chat, text);
        return;
      } catch (RuntimeException e) {
        LoggerFactory.getLogger(Contacts.class).warn("could not tell the owner on {}", app);
      }
    }
  }
}
