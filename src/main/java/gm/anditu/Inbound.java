package gm.anditu;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** One message from a person. Owner messages share ONE Claude session across channels. */
public record Inbound(String channel, String chatId, String senderId, String name, boolean owner, String text) {

  public String chatKey() {
    return owner ? "owner" : channel + ":" + chatId;
  }

  ObjectNode toJson() {
    return Web.JSON.createObjectNode().put("channel", channel).put("chatId", chatId)
        .put("senderId", senderId).put("name", name).put("owner", owner).put("text", text);
  }

  static Inbound from(JsonNode j) {
    return new Inbound(j.path("channel").asText(), j.path("chatId").asText(), j.path("senderId").asText(),
        j.path("name").asText(), j.path("owner").asBoolean(), j.path("text").asText());
  }
}
