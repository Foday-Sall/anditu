package gm.anditu;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** One message from a person. Owner messages share ONE Claude session across channels. */
public record Inbound(String channel, String chatId, String senderId, String name, boolean owner, String text,
    Media.Item media) {

  public Inbound(String channel, String chatId, String senderId, String name, boolean owner, String text) {
    this(channel, chatId, senderId, name, owner, text, null);
  }

  Inbound with(Media.Item item) {
    return new Inbound(channel, chatId, senderId, name, owner, text, item);
  }

  public String chatKey() {
    return owner ? "owner" : channel + ":" + chatId;
  }

  ObjectNode toJson() {
    ObjectNode json = Web.JSON.createObjectNode().put("channel", channel).put("chatId", chatId)
        .put("senderId", senderId).put("name", name).put("owner", owner).put("text", text);
    if (media != null) json.set("media", Web.JSON.valueToTree(media));
    return json;
  }

  static Inbound from(JsonNode j) {
    return new Inbound(j.path("channel").asText(), j.path("chatId").asText(), j.path("senderId").asText(),
        j.path("name").asText(), j.path("owner").asBoolean(), j.path("text").asText(), item(j.path("media")));
  }

  private static Media.Item item(JsonNode m) {
    if (!m.isObject()) return null;
    return new Media.Item(m.path("kind").asText(), m.path("ref").asText(), m.path("fileName").asText(), m.path("forwarded").asBoolean());
  }
}
