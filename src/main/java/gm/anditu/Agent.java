package gm.anditu;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** The pipeline: durable queue, one turn at a time per chat in arrival order, memory log, schedule markers, guard, reply. */
@Component
public class Agent {
  private static final Logger log = LoggerFactory.getLogger(Agent.class);
  private static final Pattern SCHEDULE = Pattern.compile("(?m)^SCHEDULE:\\s*(.+?)\\s*(?:@(\\w+)\\s*)?::\\s*(.+)$");
  private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("EEE HH:mm");
  private static final Executor VIRTUAL = Executors.newVirtualThreadPerTaskExecutor();

  private final Memory memory;
  private final Claude claude;
  private final Approvals approvals;
  private final Tasks tasks;
  private final Queue queue;
  private final Secret secret;
  private final Access access;
  private final Settings s;
  private final Media media;
  private final Map<String, Channel> channels;
  private final Telegram telegram;
  private final Contacts contacts;
  private final Map<String, CompletableFuture<?>> tails = new ConcurrentHashMap<>();

  public Agent(Memory memory, Claude claude, Approvals approvals, Tasks tasks, Queue queue, Secret secret, Access access,
      Settings s, List<Channel> channels, Media media, Telegram telegram,
      Contacts contacts) {
    this.contacts = contacts;
    this.media = media;
    this.memory = memory;
    this.claude = claude;
    this.approvals = approvals;
    this.tasks = tasks;
    this.queue = queue;
    this.secret = secret;
    this.access = access;
    this.s = s;
    this.channels = channels.stream().collect(Collectors.toMap(Channel::name, Function.identity()));
    this.telegram = telegram;
  }

  /** Entry for chat channels: answer a waiting yes/no, else save to the queue and work in the background. */
  public void submit(Inbound in, String dedupe) {
    if (stopOrStart(in)) return;
    if (in.media() == null && approvals.answer(in)) return;
    long id = queue.add(dedupe, in.toJson().toString());
    if (id >= 0) inOrder(in.chatKey(), () -> deliver(id, in));
  }

  /** "stop" from the owner pauses everything that reaches other people, even mid-question; "start" resumes. */
  private boolean stopOrStart(Inbound in) {
    if (!in.owner() || in.media() != null || "scheduler".equals(in.senderId())) return false;
    String word = in.text().strip().toLowerCase().replaceAll("^/|[.!]+$", "");
    boolean stop = "stop".equals(word);
    if (!stop && !("start".equals(word) && contacts.paused())) return false;
    contacts.pause(stop);
    approvals.answer(in);
    // in the background: WhatsApp can be slow, and the webhook must answer within 10 seconds or it is sent again
    VIRTUAL.execute(() -> send(in.channel(), in.chatId(), stop ? "Stopped. I will not message or answer anyone else until you say start." : "Started again."));
    return true;
  }

  /** Runs one message and waits for the reply (used by the local /internal/say endpoint). */
  public String ask(Inbound in) {
    if (approvals.answer(in)) return "ok";
    return inOrder(in.chatKey(), () -> turn(in)).join().text();
  }

  /** Messages that were saved but not answered before a crash or restart are picked up again, in order. */
  @EventListener(ApplicationReadyEvent.class)
  void recover() {
    for (Queue.Row row : queue.pending()) {
      try {
        Inbound in = Inbound.from(Web.JSON.readTree(row.payload()));
        inOrder(in.chatKey(), () -> deliver(row.id(), in));
      } catch (IOException e) {
        queue.done(row.id());
      }
    }
  }

  /** Each chat's work is chained: one turn at a time, in arrival order, and a failed turn never blocks the next. */
  @SuppressWarnings("unchecked")
  private <T> CompletableFuture<T> inOrder(String chatKey, Supplier<T> work) {
    return (CompletableFuture<T>) tails.compute(chatKey, (k, tail) ->
        (tail == null ? CompletableFuture.completedFuture(null) : tail).handleAsync((r, e) -> work.get(), VIRTUAL));
  }

  private Void deliver(long id, Inbound in) {
    try {
      if (in.owner() && !access.isOwner(in.channel(), in.chatId())) return null;
      if (!mayAnswer(in)) {
        // not answered, but kept so the owner can still find it
        memory.log(in.channel(), in.chatId(), in.name(), "guest", "in", in.text());
        return null;
      }
      if (!in.owner()) typing(in, true);
      Reply reply = turn(in);
      if (!in.owner()) pause(reply.text());
      if (mayAnswer(in)) send(in, reply); // they may have been removed, or stop said, while Claude was thinking
    } catch (RuntimeException e) {
      log.error("turn failed: {}", e.toString());
      if (in.owner()) send(in.channel(), in.chatId(), "Anditu hit an error (" + e.getClass().getSimpleName() + "). Please try again.");
    } finally {
      if (!in.owner()) typing(in, false);
      queue.done(id);
    }
    return null;
  }

  private void typing(Inbound in, boolean on) {
    try {
      channels.get(in.channel()).typing(in.chatId(), on);
    } catch (RuntimeException e) {
      log.debug("typing not shown: {}", e.getClass().getSimpleName());
    }
  }

  /** About as long as a quick typist needs, so a reply does not land the instant the question did. */
  private void pause(String text) {
    try {
      Thread.sleep(Math.min(8000, 40L * text.length()));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private boolean mayAnswer(Inbound in) {
    return in.owner() || access.isListed(in.channel(), in.chatId()) && !contacts.paused();
  }

  private Reply turn(Inbound in) {
    if (in.owner() && "/new".equalsIgnoreCase(in.text().strip())) {
      claude.reset(in.chatKey());
      return plain(in, "Fresh session started. Long-term memory (messages and facts) is kept.");
    }
    String news = in.owner() && !"scheduler".equals(in.senderId()) ? memory.contactNews() : "";
    String said = in.media() == null ? in.text() : media.describe(in);
    memory.log(in.channel(), in.chatId(), in.name(), in.owner() ? "owner" : "guest", "in", said);
    approvals.begin(in.chatKey(), in);
    // with two admins Claude needs to know which one is speaking
    String who = in.owner() && access.ownerIds().size() < 2 ? "" : " from " + in.name();
    String tag = "[" + in.channel() + " " + STAMP.format(Instant.now().atZone(ZoneId.of(s.tz()))) + who + "] ";
    Claude.Result r = claude.run(in.chatKey(), in.owner(), news + tag + said);
    // a contact never sees an error: they get nothing and the owner is told
    if (r.error() != null && !in.owner()) {
      contacts.tellOwner("I could not answer " + in.name() + ": " + r.error());
      return plain(in, "");
    }
    String raw = r.error() != null ? "Error: " + r.error() : r.text();
    Reply reply = in.owner() ? Reply.parse(schedule(raw, in), in.channel(), claude.workDir())
        : plain(in, Reply.strip(SCHEDULE.matcher(raw).replaceAll("")));
    String text = Guard.redact(reply.text(), hidden());
    String to = chatOn(reply.channel(), in);
    if (in.owner() || !text.isBlank()) memory.log(to == null ? in.channel() : reply.channel(), to == null ? in.chatId() : to, "anditu", in.owner() ? "agent" : "reply", "out", text);
    if (in.owner() && text.isBlank() && reply.files().isEmpty() && reply.refused().isEmpty()) text = "(no reply)";
    return new Reply(text, reply.channel(), reply.files(), reply.refused());
  }

  // worked out each time: owners and the bot token can change on the dashboard
  private List<String> hidden() {
    return Stream.concat(access.ownerIds().stream(), Stream.of(secret.value(), telegram.token())).toList();
  }

  private static Reply plain(Inbound in, String text) {
    return new Reply(text, in.channel(), List.of(), List.of());
  }

  /** The chat to use on a channel: the same one, or the owner's chat on the other app. */
  private String chatOn(String channel, Inbound in) {
    return channel.equals(in.channel()) ? in.chatId() : access.ownerChat(channel);
  }

  /** Turns SCHEDULE lines into tasks. The answer goes to the channel named in the line, else where it was asked. */
  private String schedule(String text, Inbound in) {
    Matcher m = SCHEDULE.matcher(text);
    StringBuilder notes = new StringBuilder();
    ZoneId zone = ZoneId.of(s.tz());
    while (m.find()) {
      String channel = m.group(2) == null ? in.channel() : m.group(2).toLowerCase();
      String chatId = channel.equals(in.channel()) ? in.chatId() : access.ownerChat(channel);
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

  private void send(Inbound in, Reply reply) {
    String channel = reply.channel();
    String chatId = chatOn(channel, in);
    String text = reply.text();
    if (chatId == null) {
      channel = in.channel();
      chatId = in.chatId();
      text += "\n(I don't have your " + reply.channel() + " id, so I answered here)";
    } else if (!channel.equals(in.channel())) {
      send(in.channel(), in.chatId(), "Sent to " + channel + ".");
    }
    if (!text.isBlank()) send(channel, chatId, text);
    for (Path file : reply.files()) {
      try {
        channels.get(channel).sendFile(chatId, file);
      } catch (RuntimeException e) {
        log.error("file to {} failed: {}", channel, e.getClass().getSimpleName());
        send(channel, chatId, "Could not send " + file.getFileName() + ".");
      }
    }
    for (String name : reply.refused()) send(channel, chatId, "Could not send " + name + " (missing, over 20MB or private).");
  }

  private void send(String channel, String chatId, String text) {
    try {
      channels.get(channel).send(chatId, text);
    } catch (RuntimeException e) {
      log.error("send to {} failed: {}", channel, e.getMessage());
    }
  }
}
