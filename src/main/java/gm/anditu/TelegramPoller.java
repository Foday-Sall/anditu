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
    if (s.telegramOn()) Thread.startVirtualThread(this::loop);
  }

  private void loop() {
    long offset = 0;
    String token = "";
    while (true) {
      try {
        // no token yet: wait for the dashboard to save one. A new bot numbers its updates from its own start
        if (telegram.token().isBlank()) {
          Thread.sleep(3000);
          continue;
        }
        if (!token.equals(telegram.token())) {
          token = telegram.token();
          offset = 0;
        }
        JsonNode r = Web.JSON.readTree(Web.get(telegram.api("getUpdates") + "?timeout=50&offset=" + offset, 70));
        for (JsonNode update : r.path("result")) {
          offset = update.path("update_id").asLong() + 1;
          handle(update);
        }
      } catch (InterruptedException e) {
        return;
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
    String text = m.path("text").asText(m.path("caption").asText("")).strip();
    Media.Item item = attachment(m);
    if (text.isEmpty() && item == null || !"private".equals(m.path("chat").path("type").asText())) return;
    String chatId = m.path("chat").path("id").asText();
    access.admit("telegram", chatId, m.path("from").path("first_name").asText(chatId), text)
        .ifPresent(in -> agent.submit(in.with(item), "telegram:upd:" + update.path("update_id").asLong()));
  }

  private static Media.Item attachment(JsonNode m) {
    boolean forwarded = m.has("forward_origin");
    // Telegram lists a photo in several sizes, smallest first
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
