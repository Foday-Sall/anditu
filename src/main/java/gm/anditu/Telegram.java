package gm.anditu;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
class Telegram implements Channel {
  private final Settings s;

  private final Store store;

  Telegram(Settings s, Store store) {
    this.s = s;
    this.store = store;
  }

  public String name() {
    return "telegram";
  }

  public void send(String chatId, String text) {
    // shortcut: plain text only, no Markdown conversion; add it when replies need formatting
    for (String part : Channel.chunk(text, 4000)) {
      Web.post(api("sendMessage"), Web.JSON.createObjectNode().put("chat_id", chatId).put("text", part).toString());
    }
  }

  public void sendFile(String chatId, Path file) {
    try {
      Web.upload(api("sendDocument"), Map.of("chat_id", chatId), "document", file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The dashboard's token wins over the one in .env. */
  String token() {
    String saved = store.get("telegram.token");
    return saved.isEmpty() ? s.telegramToken() : saved;
  }

  String api(String method) {
    return "https://api.telegram.org/bot" + token() + "/" + method;
  }
}
