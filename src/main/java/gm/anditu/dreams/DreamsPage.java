package gm.anditu.dreams;

import gm.anditu.agent.Models;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The dashboard card for dreams. */
@RestController
@RequestMapping("/admin/api/dreams")
public class DreamsPage {
  private final Night night;

  public DreamsPage(Night night) {
    this.night = night;
  }

  @GetMapping
  public Map<String, Object> show() {
    return Map.of("on", night.on(), "hour", night.hour(), "model", night.model(), "models", Models.ALL, "asleep", night.asleep(),
        "last", night.last(), "diary", night.diary());
  }

  @PostMapping
  public void save(@RequestBody JsonNode body) {
    night.save(body.path("on").asBoolean(), body.path("hour").asInt(-1), body.path("model").asText());
  }

  @PostMapping("/now")
  public void now() {
    if (!night.start(false)) throw new IllegalArgumentException("It is already dreaming.");
  }

  @PostMapping("/undo")
  public void undo() {
    if (!night.takeBack()) throw new IllegalArgumentException("There is no dream to take back.");
  }
}
