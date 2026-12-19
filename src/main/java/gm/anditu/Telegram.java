package gm.anditu;

import org.springframework.stereotype.Component;

@Component
class Telegram implements Channel {
  private final Settings s;

  Telegram(Settings s) {
    this.s = s;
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

  String api(String method) {
    return "https://api.telegram.org/bot" + s.telegramToken() + "/" + method;
  }
}
