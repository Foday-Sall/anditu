package gm.anditu.people;

import gm.anditu.Settings;
import gm.anditu.chat.Channel;
import gm.anditu.chat.Inbound;
import gm.anditu.chat.Outbox;
import gm.anditu.memory.Memory;
import gm.anditu.memory.Store;
import gm.anditu.safety.Guard;
import gm.anditu.safety.Secret;
import gm.anditu.safety.Hidden;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Everything that reaches other people: sending, stop, strangers. */
@Component
public class Contacts {
  private static final long STRANGER_GAP = 6 * 3_600_000L;
  private final Memory memory;
  private final Store store;
  private final Access access;
  private final Secret secret;
  private final Settings s;
  private final Hidden saved;
  private final Outbox outbox;
  public static final String NOT_LISTED = "this number is not on the People list. The owner adds it on the dashboard under People first";
  private final Map<String, Channel> channels;
  private final Map<String, Long> told = new ConcurrentHashMap<>();

  public Contacts(Memory memory, Store store, Access access, Secret secret, Settings s, List<Channel> all, Hidden saved, Outbox outbox) {
    this.outbox = outbox;
    this.saved = saved;
    this.s = s;
    this.memory = memory;
    this.store = store;
    this.access = access;
    this.secret = secret;
    this.channels = all.stream().collect(Collectors.toMap(Channel::name, Function.identity()));
  }

  public boolean paused() {
    return "1".equals(store.get("paused"));
  }

  public void pause(boolean on) {
    store.set("paused", on ? "1" : "");
  }

  /** Only you and the people on your list are ever messaged, whoever asks. */
  public boolean canReach(String to) {
    String id = Access.clean(to);
    return access.isListed("whatsapp", id) || access.isOwner("whatsapp", id);
  }

  public void send(String channel, String to, String text) {
    String id = Access.clean(to), safe = checked(channel, id, text);
    channels.get(channel).send(id, safe);
    memory.log(channel, id, "anditu", "sent", "out", safe);
  }

  /** What may be sent, without keys. Throws when this message may not go out at all. */
  private String checked(String channel, String id, String text) {
    if (!"whatsapp".equals(channel) || !Access.isFullNumber(id)) throw new IllegalArgumentException("contacts are on WhatsApp only, use the number with its country code");
    if (!canReach(id)) throw new IllegalStateException(NOT_LISTED);
    if (paused()) throw new IllegalStateException("sending is paused, the owner can say start");
    List<String> hidden = new ArrayList<>(saved.values());
    hidden.add(secret.value());
    return Guard.redact(text, hidden);
  }

  public void sendScheduled(String to, String text) {
    String id = Access.clean(to), safe;
    try {
      safe = checked("whatsapp", id, text);
    } catch (RuntimeException e) {
      tellOwner("Could not send your scheduled message to +" + to + ": " + e.getMessage());
      return;
    }
    try {
      channels.get("whatsapp").send(id, safe);
      tellOwner("Sent your scheduled message to +" + to + ".");
    } catch (RuntimeException e) {
      outbox.add("whatsapp", id, safe);
      tellOwner("WhatsApp did not take your scheduled message to +" + to + ". I will keep trying for about two hours.");
    }
    memory.log("whatsapp", id, "anditu", "sent", "out", safe);
  }

  public void welcome(String to) {
    try {
      send("whatsapp", to, "You're added. You can chat with me now.");
    } catch (RuntimeException e) {
      LoggerFactory.getLogger(Contacts.class).warn("welcome not sent: {}", e.getClass().getSimpleName());
    }
  }

  public void unlisted(String rawId, String name, String text) {
    String id = Access.clean(rawId);
    if (id.isEmpty()) return;
    String clean = Guard.redact(text, saved.values());
    String said = clean.length() > 200 ? clean.substring(0, 200) + "..." : clean;
    memory.log("whatsapp", id, "not on your list: " + name, "stranger", "in", said);
    if (due(id, STRANGER_GAP)) tellOwner(shortName(name) + (rawId.endsWith("@lid") ? " (number hidden by WhatsApp)" : " (+" + id + ")") + " is not on your list and wrote:\n\"" + Memory.oneLine(said) + "\"\nI did not answer.");
  }

  public boolean overLimit(Inbound in) {
    if (memory.repliesLastHour(in.channel(), in.chatId()) < s.guestPerHour()) return false;
    if (due("limit:" + in.chatKey(), 3_600_000L)) tellOwner(shortName(in.name()) + " got " + s.guestPerHour() + " answers in an hour, so I am not answering them for now.");
    return true;
  }

  /** People choose their own WhatsApp name: on one line and short, it cannot look like a message from Anditu. */
  public static String shortName(String name) {
    String line = Memory.oneLine(name.replaceAll("\\p{Cf}", ""));
    return line.length() > 40 ? line.substring(0, 40) + "..." : line;
  }

  private boolean due(String key, long gap) {
    long now = System.currentTimeMillis();
    if (told.size() > 30) told.values().removeIf(at -> now - at > gap);
    if (told.size() > 30) return false;
    Long before = told.get(key);
    if (before != null && now - before < gap) return false;
    told.put(key, now);
    return true;
  }

  public boolean tellOwner(String text) {
    for (String app : new String[] {"whatsapp", "telegram"}) {
      String chat = access.ownerChat(app);
      if (chat == null) continue;
      try {
        channels.get(app).send(chat, text);
        return true;
      } catch (RuntimeException e) {
        LoggerFactory.getLogger(Contacts.class).warn("could not tell the owner on {}", app);
      }
    }
    return false;
  }
}
