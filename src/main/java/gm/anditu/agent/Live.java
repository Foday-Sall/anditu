package gm.anditu.agent;

import gm.anditu.util.Web;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/** One running Claude process. */
public final class Live {
  public volatile String sessionId;
  public volatile long lastUsed = System.currentTimeMillis();
  public volatile boolean busy;
  public volatile boolean outdated;
  private volatile boolean cancelled;
  private volatile BiConsumer<String, JsonNode> onTool = (name, input) -> {};
  private final Process process;
  private final BufferedWriter in;
  private final BlockingQueue<Optional<JsonNode>> results = new LinkedBlockingQueue<>();

  public Live(Process process, String sessionId) {
    this.process = process;
    this.sessionId = sessionId;
    this.in = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
    Thread.startVirtualThread(this::readEvents);
  }

  public boolean alive() {
    return process.isAlive();
  }

  public Live claim() {
    busy = true;
    lastUsed = System.currentTimeMillis();
    return this;
  }

  public Claude.Result turn(String prompt, byte[] picture, int seconds, BiConsumer<String, JsonNode> onTool) {
    this.onTool = onTool;
    var msg = Web.JSON.createObjectNode().put("type", "user");
    var message = msg.putObject("message").put("role", "user");
    if (picture == null) {
      message.put("content", prompt);
    } else {
      var parts = message.putArray("content");
      parts.addObject().put("type", "text").put("text", prompt);
      parts.addObject().put("type", "image").putObject("source").put("type", "base64").put("media_type", "image/jpeg")
          .put("data", Base64.getEncoder().encodeToString(picture));
    }
    // a late result from a background job must not be taken for this answer
    results.removeIf(Optional::isPresent);
    try {
      in.write(msg.toString());
      in.write('\n');
      in.flush();
      Optional<JsonNode> event = results.poll(seconds, TimeUnit.SECONDS);
      if (event == null) {
        kill();
        return new Claude.Result("", "claude timed out after " + seconds + "s and was stopped, try again");
      }
      if (event.isEmpty()) return died();
      JsonNode j = event.get();
      sessionId = j.path("session_id").asText(sessionId);
      String error = j.path("is_error").asBoolean() ? "claude turn failed: " + j.path("result").asText(j.path("subtype").asText("error")) : null;
      return new Claude.Result(j.path("result").asText("").strip(), error);
    } catch (IOException e) {
      return died();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    } finally {
      lastUsed = System.currentTimeMillis();
      busy = false;
    }
  }

  private Claude.Result died() {
    return cancelled ? new Claude.Result("Stopped that job.", null) : null;
  }

  public boolean cancel() {
    if (!busy) return false;
    cancelled = true;
    outdated = true;
    kill();
    return true;
  }

  public void kill() {
    process.descendants().forEach(ProcessHandle::destroyForcibly);
    process.destroyForcibly();
  }

  private void readEvents() {
    try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
      String line;
      while ((line = r.readLine()) != null) {
        try {
          JsonNode j = Web.JSON.readTree(line);
          if ("result".equals(j.path("type").asText())) results.offer(Optional.of(j));
          if ("assistant".equals(j.path("type").asText())) {
            for (JsonNode part : j.path("message").path("content")) {
              if ("tool_use".equals(part.path("type").asText())) onTool.accept(part.path("name").asText(), part.path("input"));
            }
          }
        } catch (IOException notJson) {
        }
      }
    } catch (IOException ignored) {
    }
    results.offer(Optional.empty());
  }
}
