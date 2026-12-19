package gm.anditu;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** The yes/no gate: asks the owner on the channel of the current turn and waits. No answer in time means no. */
@Component
public class Approvals {
  private static final Logger log = LoggerFactory.getLogger(Approvals.class);
  private final Map<String, Channel> channels;
  private final Settings s;
  private final Map<String, Inbound> current = new ConcurrentHashMap<>();
  private final ReentrantLock one = new ReentrantLock(); // one question at a time, so a yes is never ambiguous
  private volatile CompletableFuture<Boolean> pending;

  public Approvals(List<Channel> all, Settings s) {
    this.channels = all.stream().collect(Collectors.toMap(Channel::name, Function.identity()));
    this.s = s;
  }

  /** Remembers where to ask for this chat's running turn. */
  public void begin(String chatKey, Inbound turn) {
    current.put(chatKey, turn);
  }

  public boolean ask(String chatKey, String what) {
    Inbound turn = current.get(chatKey);
    if (turn == null) return false;
    one.lock();
    try {
      CompletableFuture<Boolean> answer = new CompletableFuture<>();
      pending = answer;
      channels.get(turn.channel()).send(turn.chatId(), "Allow this?\n" + what + "\n\nReply yes or no.");
      return answer.get(s.approvalSeconds(), TimeUnit.SECONDS);
    } catch (Exception e) {
      log.warn("approval not given: {}", e.getClass().getSimpleName());
      return false;
    } finally {
      pending = null;
      one.unlock();
    }
  }

  /** True when this message was an answer to a waiting question, so it must not start a new turn. */
  public boolean answer(Inbound in) {
    CompletableFuture<Boolean> waiting = pending;
    if (waiting == null || !in.owner()) return false;
    String t = in.text().strip().toLowerCase();
    boolean yes = t.matches("y|yes|ok|approve");
    if (!yes && !t.matches("n|no|deny|cancel")) return false;
    waiting.complete(yes);
    return true;
  }
}
