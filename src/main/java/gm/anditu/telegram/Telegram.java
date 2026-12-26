package gm.anditu.telegram;

import gm.anditu.Settings;
import gm.anditu.chat.Channel;
import gm.anditu.chat.Markup;
import gm.anditu.memory.Store;
import gm.anditu.util.Web;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** Sends to Telegram. */
@Component
public class Telegram implements Channel {
  private final Settings s;

  private final Store store;

  public Telegram(Settings s, Store store) {
    this.s = s;
    this.store = store;
  }

  // why the bot is not answering, in plain words, for the dashboard. Empty while all is well
  private volatile String problem = "";
  // the newest yes or no question in each chat: only its buttons count
  private final Map<String, Long> asked = new ConcurrentHashMap<>();

  public String name() {
    return "telegram";
  }

  public void send(String chatId, String text) {
    var parts = Channel.chunk(text, 3500);
    for (int i = 0; i < parts.size(); i++) {
      String part = parts.get(i);
      if (Markup.exact(text)) {
        // buttons go under the last part only
        if (text.startsWith(Markup.QUESTION) && i == parts.size() - 1) ask(chatId, part, text.contains("always or no"));
        else post(chatId, part, null);
        continue;
      }
      try {
        post(chatId, Markup.telegram(part), "HTML");
      } catch (IllegalStateException e) {
        if (!String.valueOf(e.getMessage()).contains(" 400")) throw e;
        post(chatId, part, null);
      }
    }
  }

  private void post(String chatId, String text, String mode) {
    var body = Web.JSON.createObjectNode().put("chat_id", chatId).put("text", text);
    if (mode != null) body.put("parse_mode", mode);
    Web.post(api("sendMessage"), body.toString());
  }

  private void ask(String chatId, String text, boolean always) {
    var body = Web.JSON.createObjectNode().put("chat_id", chatId).put("text", text);
    var row = body.putObject("reply_markup").putArray("inline_keyboard").addArray();
    row.addObject().put("text", "Yes").put("callback_data", "yes");
    if (always) row.addObject().put("text", "Always").put("callback_data", "always");
    row.addObject().put("text", "No").put("callback_data", "no");
    String reply = Web.post(api("sendMessage"), body.toString());
    try {
      asked.put(chatId, Web.JSON.readTree(reply).path("result").path("message_id").asLong());
    } catch (IOException e) {
      asked.remove(chatId);
    }
  }

  /** A tapped button counts once, and only on the newest question. */
  public boolean takeAnswer(String chatId, long messageId) {
    return messageId > 0 && asked.remove(chatId, messageId);
  }

  public void closeButtons(String tapId, String chatId, long messageId, String note) {
    try {
      Web.post(api("answerCallbackQuery"), Web.JSON.createObjectNode().put("callback_query_id", tapId).put("text", note).toString());
      var body = Web.JSON.createObjectNode().put("chat_id", chatId).put("message_id", messageId);
      body.putObject("reply_markup").putArray("inline_keyboard");
      Web.post(api("editMessageReplyMarkup"), body.toString());
    } catch (RuntimeException e) {
      // the answer still counts if Telegram will not tidy the buttons away
    }
  }

  /** Removes a webhook left by another program, which would swallow every message, and fills the "/" menu. */
  public void prepare() {
    Web.post(api("deleteWebhook"), "{}");
    var body = Web.JSON.createObjectNode();
    var list = body.putArray("commands");
    for (String[] c : new String[][] {{"new", "Start a fresh chat"}, {"cancel", "Stop the current job"}, {"model", "Show or change the model"},
        {"link", "Get your dashboard link"}, {"learned", "What I have learned"}, {"dream", "Tidy my memory now"}, {"allowed", "What you always allow"}}) {
      list.addObject().put("command", c[0]).put("description", c[1]);
    }
    Web.post(api("setMyCommands"), body.toString());
  }

  public String problem() {
    return token().isBlank() ? "" : problem;
  }

  void problem(String why) {
    problem = why;
  }

  @Override
  public String post(String chatId, String text) {
    String reply = Web.post(api("sendMessage"), Web.JSON.createObjectNode().put("chat_id", chatId).put("text", text).toString());
    try {
      String id = Web.JSON.readTree(reply).path("result").path("message_id").asText("");
      return id.isEmpty() ? null : id;
    } catch (IOException e) {
      return null;
    }
  }

  @Override
  public void edit(String chatId, String messageId, String text) {
    Web.post(api("editMessageText"), Web.JSON.createObjectNode().put("chat_id", chatId).put("message_id", Long.parseLong(messageId)).put("text", text).toString());
  }

  @Override
  public void typing(String chatId, boolean on) {
    if (!on || token().isEmpty()) return;
    Web.post(api("sendChatAction"), Web.JSON.createObjectNode().put("chat_id", chatId).put("action", "typing").toString());
  }

  public void sendFile(String chatId, Path file) {
    try {
      Web.upload(api("sendDocument"), Map.of("chat_id", chatId), "document", file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** False when the token is in the .env file, where the dashboard cannot remove it. */
  public boolean removable() {
    return s.telegramToken().isBlank();
  }

  public String token() {
    String saved = store.get("telegram.token");
    return saved.isEmpty() ? s.telegramToken() : saved;
  }

  public String api(String method) {
    return "https://api.telegram.org/bot" + token() + "/" + method;
  }
}
