package gm.anditu.chat;

import gm.anditu.util.Web;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** One message from a person. */
public record Inbound(String channel, String chatId, String senderId, String name, boolean owner, String text,
    Media.Item media, long task) {

  /** How a job starts when the owner themselves gave it a time: it runs without asking yes or no. */
  public static final String ASKED = "[scheduled task you asked for] ";

  /** The job was planned right after reading a website or a chat, so it starts as careful as if it had read them itself. */
  public static final String WARY = "(planned after reading a website or a chat) ";

  /** What a timed job is about, without the marks put in front of it. */
  public String job() {
    return bare(text.startsWith(ASKED) ? text.substring(ASKED.length()) : text.startsWith("[scheduled task] ") ? text.substring(17) : text);
  }

  public static String bare(String prompt) {
    return prompt.startsWith(WARY) ? prompt.substring(WARY.length()) : prompt;
  }

  public Inbound(String channel, String chatId, String senderId, String name, boolean owner, String text, Media.Item media) {
    this(channel, chatId, senderId, name, owner, text, media, 0);
  }

  /** A scheduled job, with its number in the list of tasks. */
  public static Inbound job(String channel, String chatId, String text, long task) {
    return new Inbound(channel, chatId, "scheduler", "scheduler", true, text, null, task);
  }

  public boolean scheduled() {
    return "scheduler".equals(senderId);
  }

  public Inbound(String channel, String chatId, String senderId, String name, boolean owner, String text) {
    this(channel, chatId, senderId, name, owner, text, null);
  }

  public Inbound with(Media.Item item) {
    return new Inbound(channel, chatId, senderId, name, owner, text, item);
  }

  public String chatKey() {
    return owner ? "owner" : channel + ":" + chatId;
  }

  public ObjectNode toJson() {
    ObjectNode json = Web.JSON.createObjectNode().put("channel", channel).put("chatId", chatId)
        .put("senderId", senderId).put("name", name).put("owner", owner).put("text", text);
    if (task > 0) json.put("task", task);
    if (media != null) json.set("media", Web.JSON.valueToTree(media));
    return json;
  }

  public static Inbound from(JsonNode j) {
    return new Inbound(j.path("channel").asText(), j.path("chatId").asText(), j.path("senderId").asText(),
        j.path("name").asText(), j.path("owner").asBoolean(), j.path("text").asText(), item(j.path("media")), j.path("task").asLong());
  }

  private static Media.Item item(JsonNode m) {
    if (!m.isObject()) return null;
    return new Media.Item(m.path("kind").asText(), m.path("ref").asText(), m.path("fileName").asText(), m.path("forwarded").asBoolean());
  }
}
