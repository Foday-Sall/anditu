package gm.anditu.telegram;

import gm.anditu.agent.Agent;
import gm.anditu.chat.Inbound;
import gm.anditu.chat.Media;
import gm.anditu.people.Access;
import gm.anditu.safety.Approvals;
import gm.anditu.util.Web;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Receives from Telegram. */
@Component
public class TelegramPoller {
  private static final Logger log = LoggerFactory.getLogger(TelegramPoller.class);
  private final Telegram telegram;
  private final Access access;
  private final Agent agent;

  private final Approvals approvals;

  public TelegramPoller(Telegram telegram, Access access, Agent agent, Approvals approvals) {
    this.approvals = approvals;
    this.telegram = telegram;
    this.access = access;
    this.agent = agent;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void start() {
    Thread.startVirtualThread(this::loop);
  }

  private void loop() {
    long offset = 0;
    int failed = 0;
    String token = "";
    while (true) {
      try {
        if (telegram.token().isBlank()) {
          token = ""; // set up again when a bot is saved, even the same one
          Thread.sleep(3000);
          continue;
        }
        if (!token.equals(telegram.token())) {
          token = telegram.token();
          offset = 0;
          telegram.problem("");
          try {
            telegram.prepare();
          } catch (RuntimeException e) {
            log.warn("telegram setup failed: {}", e.getClass().getSimpleName());
          }
        }
        JsonNode r = Web.JSON.readTree(Web.get(telegram.api("getUpdates") + "?timeout=50&allowed_updates=%5B%22message%22%2C%22callback_query%22%5D&offset=" + offset, 70));
        telegram.problem("");
        // disconnected or changed while waiting: these belong to the old bot
        if (!token.equals(telegram.token())) continue;
        for (JsonNode update : r.path("result")) {
          try {
            handle(update);
          } catch (RuntimeException e) {
            // asked for again, and never counted twice; one that fails three times is passed over
            if (++failed < 3) throw e;
            log.error("telegram message skipped: {}", e.getClass().getSimpleName());
          }
          failed = 0;
          offset = update.path("update_id").asLong() + 1;
        }
      } catch (InterruptedException e) {
        return;
      } catch (Exception e) {
        // class name only: a Telegram address holds the bot token
        log.warn("telegram poll failed: {}", e.getClass().getSimpleName());
        telegram.problem(why(String.valueOf(e.getMessage())));
        try {
          Thread.sleep(5000);
        } catch (InterruptedException ie) {
          return;
        }
      }
    }
  }

  static String why(String error) {
    if (error.contains(" 401") || error.contains(" 404")) return "Telegram refused the bot token. Paste a new one from @BotFather.";
    if (error.contains(" 409")) return "Another program is using this bot. Stop it, or make a new bot in @BotFather.";
    return "Anditu cannot reach Telegram right now.";
  }

  void handle(JsonNode update) {
    if (update.has("callback_query")) {
      tapped(update);
      return;
    }
    JsonNode m = update.path("message");
    String text = m.path("text").asText(m.path("caption").asText("")).strip();
    Media.Item item = attachment(m);
    if (text.isEmpty() && item == null || !"private".equals(m.path("chat").path("type").asText())) return;
    String chatId = m.path("chat").path("id").asText();
    access.admit("telegram", chatId, m.path("from").path("first_name").asText(chatId), text)
        .ifPresent(in -> agent.submit(in.with(item), "telegram:upd:" + update.path("update_id").asLong()));
  }

  // a Yes, Always or No button: the same as typing the word
  private void tapped(JsonNode update) {
    JsonNode q = update.path("callback_query"), m = q.path("message");
    String chatId = m.path("chat").path("id").asText(), answer = q.path("data").asText();
    long messageId = m.path("message_id").asLong();
    if (!"private".equals(m.path("chat").path("type").asText()) || !chatId.equals(q.path("from").path("id").asText())
        || !access.owners("telegram").contains(chatId) || !answer.matches("yes|always|no")) return;
    boolean current = telegram.takeAnswer(chatId, messageId)
        && approvals.tap(new Inbound("telegram", chatId, Access.clean(chatId), q.path("from").path("first_name").asText(chatId), true, answer));
    telegram.closeButtons(q.path("id").asText(), chatId, messageId, current ? "Got it" : "That question is over.");
  }

  private static Media.Item attachment(JsonNode m) {
    boolean forwarded = m.has("forward_origin");
    JsonNode photo = m.path("photo");
    if (!photo.isEmpty()) return new Media.Item("photo", photo.get(photo.size() - 1).path("file_id").asText(), "photo.jpg", forwarded);
    for (String type : new String[] {"voice", "audio", "document", "video", "video_note"}) {
      JsonNode f = m.path(type);
      if (f.isMissingNode()) continue;
      String kind = type.equals("voice") ? "voice note" : type.equals("document") ? "file" : type.replace('_', ' ');
      String fallback = type.equals("voice") ? "voice.ogg" : type.startsWith("video") ? "video.mp4" : "file";
      return new Media.Item(kind, f.path("file_id").asText(), f.path("file_name").asText(fallback), forwarded);
    }
    return null;
  }
}
