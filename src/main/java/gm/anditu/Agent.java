package gm.anditu;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** The pipeline: durable queue, one turn at a time per chat, memory log, schedule markers, guard, reply. */
@Component
public class Agent {
  private static final Logger log = LoggerFactory.getLogger(Agent.class);
  private static final Pattern SCHEDULE = Pattern.compile("(?m)^SCHEDULE:\\s*(.+?)\\s*(?:@(\\w+)\\s*)?::\\s*(.+)$");
  private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("EEE HH:mm");

  private final Memory memory;
  private final Claude claude;
  private final Approvals approvals;
  private final Tasks tasks;
  private final Queue queue;
  private final Secret secret;
  private final Access access;
  private final Settings s;
  private final Map<String, Channel> channels;
  private final Map<String, ReentrantLock> locks = new ConcurrentHashMap<>();

  public Agent(Memory memory, Claude claude, Approvals approvals, Tasks tasks, Queue queue, Secret secret, Access access,
      Settings s, List<Channel> channels) {
    this.memory = memory;
    this.claude = claude;
    this.approvals = approvals;
    this.tasks = tasks;
    this.queue = queue;
    this.secret = secret;
    this.access = access;
    this.s = s;
    this.channels = channels.stream().collect(Collectors.toMap(Channel::name, Function.identity()));
  }

  /** Entry for chat channels: answer a waiting yes/no, else save to the queue and work in the background. */
  public void submit(Inbound in, String dedupe) {
    if (approvals.answer(in)) return;
    long id = queue.add(dedupe, in.toJson().toString());
    if (id < 0) return;
    Thread.startVirtualThread(() -> deliver(id, in));
  }

  /** Runs one message and waits for the reply (used by the local /internal/say endpoint). */
  public String ask(Inbound in) {
    ReentrantLock lock = locks.computeIfAbsent(in.chatKey(), k -> new ReentrantLock(true)); // fair: first come, first served
    lock.lock();
    try {
      return turn(in);
    } finally {
      lock.unlock();
    }
  }

  /** Messages that were saved but not answered before a crash or restart are picked up again. */
  @EventListener(ApplicationReadyEvent.class)
  void recover() {
    queue.prune();
    for (Queue.Row row : queue.pending()) {
      try {
        Inbound in = Inbound.from(Web.JSON.readTree(row.payload()));
        Thread.startVirtualThread(() -> deliver(row.id(), in));
      } catch (IOException e) {
        queue.done(row.id());
      }
    }
  }

  private void deliver(long id, Inbound in) {
    try {
      send(in.channel(), in.chatId(), ask(in));
    } catch (RuntimeException e) {
      log.error("turn failed: {}", e.toString());
    } finally {
      queue.done(id);
    }
  }

  private String turn(Inbound in) {
    memory.log(in.channel(), in.chatId(), in.name(), in.owner() ? "owner" : "guest", "in", in.text());
    approvals.begin(in.chatKey(), in);
    String who = in.owner() ? "" : " from " + in.name();
    String tag = "[" + in.channel() + " " + STAMP.format(Instant.now().atZone(ZoneId.of(s.tz()))) + who + "] ";
    Claude.Result r = claude.run(in.chatKey(), in.owner(), tag + in.text());
    String text = r.error() != null ? "Error: " + r.error() : r.text();
    text = in.owner() ? schedule(text, in) : SCHEDULE.matcher(text).replaceAll("").strip();
    List<String> hidden = new java.util.ArrayList<>(access.ownerIds());
    hidden.add(secret.value());
    text = Guard.redact(text, hidden);
    memory.log(in.channel(), in.chatId(), "anditu", "agent", "out", text);
    return text.isBlank() ? "(no reply)" : text;
  }

  /** Turns SCHEDULE lines into tasks. The answer goes to the channel named in the line, else where it was asked. */
  private String schedule(String text, Inbound in) {
    Matcher m = SCHEDULE.matcher(text);
    StringBuilder notes = new StringBuilder();
    ZoneId zone = ZoneId.of(s.tz());
    while (m.find()) {
      String channel = m.group(2) == null ? in.channel() : m.group(2).toLowerCase();
      String chatId = channel.equals(in.channel()) ? in.chatId() : ownerChat(channel);
      var when = When.parse(m.group(1), zone, System.currentTimeMillis());
      if (when.isEmpty() || chatId == null || !channels.containsKey(channel)) {
        notes.append("\n(could not schedule: ").append(m.group(1)).append(')');
        continue;
      }
      tasks.add(when.get().at(), when.get().repeatMs(), channel, chatId, m.group(3).strip());
      notes.append("\nScheduled ").append(when.get().label()).append(" -> ").append(channel);
    }
    return SCHEDULE.matcher(text).replaceAll("").strip() + notes;
  }

  private String ownerChat(String channel) {
    List<String> ids = "whatsapp".equals(channel) ? s.ownerWhatsapp() : "telegram".equals(channel) ? s.ownerTelegram() : List.of();
    return ids.isEmpty() ? null : ids.get(0);
  }

  private void send(String channel, String chatId, String text) {
    try {
      channels.get(channel).send(chatId, text);
    } catch (RuntimeException e) {
      log.error("send to {} failed: {}", channel, e.getMessage());
    }
  }
}
