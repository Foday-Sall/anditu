package gm.anditu;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Long polling: no public HTTPS address needed. Telegram redelivers unconfirmed updates, the queue dedupes them. */
@Component
class TelegramPoller {
  private static final Logger log = LoggerFactory.getLogger(TelegramPoller.class);
  private final Settings s;
  private final Telegram telegram;
  private final Access access;
  private final Agent agent;

  TelegramPoller(Settings s, Telegram telegram, Access access, Agent agent) {
    this.s = s;
    this.telegram = telegram;
    this.access = access;
    this.agent = agent;
  }

  @EventListener(ApplicationReadyEvent.class)
  void start() {
    if (!s.telegramToken().isBlank()) Thread.startVirtualThread(this::loop);
  }

  private void loop() {
    long offset = 0;
    while (true) {
      try {
        JsonNode r = Web.JSON.readTree(Web.get(telegram.api("getUpdates") + "?timeout=50&offset=" + offset, 70));
        for (JsonNode update : r.path("result")) {
          offset = update.path("update_id").asLong() + 1;
          handle(update);
        }
      } catch (Exception e) {
        // class name only: the message of a network error can carry the URL, which holds the bot token
        log.warn("telegram poll failed: {}", e.getClass().getSimpleName());
        try {
          Thread.sleep(5000);
        } catch (InterruptedException ie) {
          return;
        }
      }
    }
  }

  private void handle(JsonNode update) {
    JsonNode m = update.path("message");
    String text = m.path("text").asText("").strip();
    if (text.isEmpty() || !"private".equals(m.path("chat").path("type").asText())) return;
    String chatId = m.path("chat").path("id").asText();
    access.admit("telegram", chatId, m.path("from").path("first_name").asText(chatId), text)
        .ifPresent(in -> agent.submit(in, "telegram:upd:" + update.path("update_id").asLong()));
  }
}
