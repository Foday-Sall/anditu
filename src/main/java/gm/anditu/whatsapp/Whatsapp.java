package gm.anditu.whatsapp;

import gm.anditu.Settings;
import gm.anditu.chat.Channel;
import gm.anditu.chat.Markup;
import gm.anditu.util.Web;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Sends to WhatsApp through GOWA. */
@Component
public class Whatsapp implements Channel {
  private final Settings s;

  public Whatsapp(Settings s) {
    this.s = s;
  }

  public String name() {
    return "whatsapp";
  }

  public void send(String chatId, String text) {
    for (String part : Channel.chunk(Markup.whatsapp(text), 3500)) {
      Web.post(s.gowaUrl() + "/send/message", Web.JSON.createObjectNode().put("phone", chatId).put("message", part).toString(),
          "Authorization", auth(), "X-Device-Id", s.gowaDevice());
    }
  }

  @Override
  public String post(String chatId, String text) {
    String reply = Web.post(s.gowaUrl() + "/send/message", Web.JSON.createObjectNode().put("phone", chatId).put("message", Markup.whatsapp(text)).toString(),
        "Authorization", auth(), "X-Device-Id", s.gowaDevice());
    try {
      String id = Web.JSON.readTree(reply).findPath("message_id").asText("");
      return id.isEmpty() ? null : id;
    } catch (IOException e) {
      return null;
    }
  }

  @Override
  public void edit(String chatId, String messageId, String text) {
    Web.post(s.gowaUrl() + "/message/" + URLEncoder.encode(messageId, StandardCharsets.UTF_8) + "/update",
        Web.JSON.createObjectNode().put("phone", chatId).put("message", Markup.whatsapp(text)).toString(),
        "Authorization", auth(), "X-Device-Id", s.gowaDevice());
  }

  public void typing(String chatId, boolean on) {
    Web.post(s.gowaUrl() + "/send/chat-presence", Web.JSON.createObjectNode().put("phone", chatId).put("action", on ? "start" : "stop").toString(),
        "Authorization", auth(), "X-Device-Id", s.gowaDevice());
  }

  public void read(String chatId, String messageId) {
    Web.post(s.gowaUrl() + "/message/" + URLEncoder.encode(messageId, StandardCharsets.UTF_8) + "/read",
        Web.JSON.createObjectNode().put("phone", chatId).toString(), "Authorization", auth(), "X-Device-Id", s.gowaDevice());
  }

  public void sendFile(String chatId, Path file) {
    try {
      Web.upload(s.gowaUrl() + "/send/file", Map.of("phone", chatId), "file", file,
          "Authorization", auth(), "X-Device-Id", s.gowaDevice());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public String pairCode(String phone) {
    try {
      Web.post(s.gowaUrl() + "/devices", Web.JSON.createObjectNode().put("device_id", s.gowaDevice()).toString(), "Authorization", auth());
    } catch (RuntimeException alreadyThere) {
    }
    String reply = Web.post(s.gowaUrl() + "/devices/" + s.gowaDevice() + "/login/code",
        Web.JSON.createObjectNode().put("phone", phone).toString(), "Authorization", auth());
    try {
      String code = Web.JSON.readTree(reply).findPath("pair_code").asText("");
      if (code.isEmpty()) throw new IllegalStateException("no pairing code");
      return code;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Signs the number out of the bridge. */
  public void unlink() {
    Web.post(s.gowaUrl() + "/devices/" + s.gowaDevice() + "/logout", "{}", "Authorization", auth());
  }

  public boolean linked() {
    try {
      String reply = Web.get(s.gowaUrl() + "/devices/" + s.gowaDevice() + "/status", 5, "Authorization", auth());
      return Web.JSON.readTree(reply).findPath("is_logged_in").asBoolean();
    } catch (IOException | RuntimeException e) {
      return false;
    }
  }

  private String auth() {
    return "Basic " + Base64.getEncoder().encodeToString((s.gowaUser() + ":" + s.gowaPass()).getBytes(StandardCharsets.UTF_8));
  }
}
