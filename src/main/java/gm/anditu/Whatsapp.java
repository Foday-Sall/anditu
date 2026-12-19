package gm.anditu;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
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
    String auth = "Basic " + Base64.getEncoder().encodeToString((s.gowaUser() + ":" + s.gowaPass()).getBytes(StandardCharsets.UTF_8));
    for (String part : Channel.chunk(text, 3500)) {
      Web.post(s.gowaUrl() + "/send/message", Web.JSON.createObjectNode().put("phone", chatId).put("message", part).toString(),
          "Authorization", auth, "X-Device-Id", s.gowaDevice());
    }
  }
}
