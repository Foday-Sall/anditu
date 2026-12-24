package gm.anditu;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** GOWA posts every message here, signed with HMAC-SHA256. Answer fast: validate, enqueue, "ok". */
@RestController
class WhatsappHook {
  private final Settings s;
  private final Access access;
  private final Agent agent;

  private final Contacts contacts;

  WhatsappHook(Settings s, Access access, Agent agent, Contacts contacts) {
    this.contacts = contacts;
    this.s = s;
    this.access = access;
    this.agent = agent;
  }

  @PostMapping("/webhook/whatsapp")
  String hook(@RequestBody byte[] body, @RequestHeader(value = "X-Hub-Signature-256", required = false) String sig) throws IOException {
    if (!validSignature(body, sig)) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    JsonNode d = Web.JSON.readTree(body);
    JsonNode p = d.path("payload");
    String chat = p.path("chat_id").asText("");
    String text = words(p);
    Media.Item item = attachment(p);
    String from = p.path("from").asText(chat);
    if (!"message".equals(d.path("event").asText()) || text.isEmpty() && item == null) return "ok";
    // groups, status posts and channels are never answered
    if (chat.endsWith("@g.us") || chat.endsWith("@broadcast") || chat.endsWith("@newsletter")) return "ok";
    // the owner may link their own number and talk to Anditu in "Message yourself"; anything else they send is theirs
    boolean toSelf = Access.clean(chat).equals(Access.clean(from));
    boolean sentByAnditu = "api".equals(p.path("source").asText(d.path("source").asText()));
    if (p.path("is_from_me").asBoolean() && (!toSelf || sentByAnditu)) return "ok";
    String id = p.path("id").asText("");
    access.admit("whatsapp", from, p.path("from_name").asText(from), text)
        .ifPresentOrElse(in -> agent.submit(in.with(item), id.isEmpty() ? null : "whatsapp:msg:" + id),
            // telling the owner is slow, and GOWA sends the message again after 10 seconds without an answer
            () -> Thread.startVirtualThread(() -> contacts.unlisted(from, p.path("from_name").asText("Someone"), text.isEmpty() ? "[" + item.kind() + "]" : text)));
    return "ok";
  }

  /** The text, or a contact card or location written out as text. */
  private static String words(JsonNode p) {
    String body = p.path("body").asText("").strip();
    JsonNode card = p.path("contact"), place = p.path("location");
    if (card.isObject()) return ("[contact card: " + card.path("display_name").asText() + " " + card.path("phone_number").asText() + "] " + body).strip();
    if (place.isObject()) return ("[location: " + place.path("name").asText() + " " + place.path("latitude").asText() + "," + place.path("longitude").asText() + "] " + body).strip();
    return body;
  }

  /** GOWA sends a path string, or {path, caption}. The caption is already in "body". */
  private static Media.Item attachment(JsonNode p) {
    for (String type : new String[] {"image", "audio", "document", "video", "video_note"}) {
      JsonNode f = p.path(type);
      String path = f.isTextual() ? f.asText() : f.path("path").asText("");
      if (path.isEmpty()) continue;
      String kind = type.equals("image") ? "photo" : type.equals("audio") ? "voice note" : type.equals("document") ? "file" : type.replace('_', ' ');
      return new Media.Item(kind, path, path.substring(path.lastIndexOf('/') + 1), p.path("forwarded").asBoolean());
    }
    return null;
  }

  /** Fails closed: with no secret configured nothing is accepted. */
  private boolean validSignature(byte[] body, String sig) {
    if (s.webhookSecret().isBlank() || sig == null) return false;
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(s.webhookSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      String expected = HexFormat.of().formatHex(mac.doFinal(body));
      String got = sig.startsWith("sha256=") ? sig.substring(7) : sig;
      return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), got.getBytes(StandardCharsets.UTF_8));
    } catch (GeneralSecurityException e) {
      return false;
    }
  }
}
