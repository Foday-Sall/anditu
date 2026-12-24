package gm.anditu;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import org.springframework.stereotype.Component;

/** WhatsApp through GOWA (go-whatsapp-web-multidevice). Pairing uses a code, see scripts/pair.sh. */
@Component
class Whatsapp implements Channel {
  private final Settings s;

  Whatsapp(Settings s) {
    this.s = s;
  }

  public String name() {
    return "whatsapp";
  }

  public void send(String chatId, String text) {
    for (String part : Channel.chunk(text, 3500)) {
      Web.post(s.gowaUrl() + "/send/message", Web.JSON.createObjectNode().put("phone", chatId).put("message", part).toString(),
          "Authorization", auth(), "X-Device-Id", s.gowaDevice());
    }
  }

  public void sendFile(String chatId, Path file) {
    try {
      Web.upload(s.gowaUrl() + "/send/file", Map.of("phone", chatId), "file", file,
          "Authorization", auth(), "X-Device-Id", s.gowaDevice());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private String auth() {
    return "Basic " + Base64.getEncoder().encodeToString((s.gowaUser() + ":" + s.gowaPass()).getBytes(StandardCharsets.UTF_8));
  }
}
