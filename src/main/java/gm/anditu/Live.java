package gm.anditu;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** One running `claude` process: writes user turns to stdin, collects result events from stdout. */
final class Live {
  volatile String sessionId;
  volatile long lastUsed = System.currentTimeMillis();
  volatile boolean busy;
  volatile boolean outdated;
  private final Process process;
  private final BufferedWriter in;
  private final BlockingQueue<Optional<JsonNode>> results = new LinkedBlockingQueue<>();

  Live(Process process, String sessionId) {
    this.process = process;
    this.sessionId = sessionId;
    this.in = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
    Thread.startVirtualThread(this::readEvents);
  }

  boolean alive() {
    return process.isAlive();
  }

  /** Taken by a turn: the idle reaper and the process cap leave it alone until the turn ends. */
  Live claim() {
    busy = true;
    lastUsed = System.currentTimeMillis();
    return this;
  }

  /** null means the process died before answering. */
  Claude.Result turn(String prompt, int seconds) {
    var msg = Web.JSON.createObjectNode().put("type", "user");
    msg.putObject("message").put("role", "user").put("content", prompt);
    // claude can finish a background job between turns; that late result must not be taken for this answer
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
      if (event.isEmpty()) return null;
      JsonNode j = event.get();
      sessionId = j.path("session_id").asText(sessionId);
      // "result" says why in plain words, like "Credit balance is too low"
      String error = j.path("is_error").asBoolean() ? "claude turn failed: " + j.path("result").asText(j.path("subtype").asText("error")) : null;
      return new Claude.Result(j.path("result").asText("").strip(), error);
    } catch (IOException e) {
      return null;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    } finally {
      lastUsed = System.currentTimeMillis();
      busy = false;
    }
  }

  /** Kills the whole tree: claude's own tool processes would otherwise outlive it. */
  void kill() {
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
        } catch (IOException notJson) {
          // banner lines on stdout are skipped
        }
      }
    } catch (IOException ignored) {
      // stream closed
    }
    results.offer(Optional.empty()); // wakes a waiting turn: the process is gone
  }
}
