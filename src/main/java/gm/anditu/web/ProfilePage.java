package gm.anditu.web;

import gm.anditu.agent.Claude;
import gm.anditu.agent.Models;
import gm.anditu.people.Identity;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The dashboard card for the owner's name, who replies to contacts, and the models. */
@RestController
@RequestMapping("/admin/api/profile")
public class ProfilePage {
  private final Identity identity;
  private final Models models;
  private final Claude claude;

  public ProfilePage(Identity identity, Models models, Claude claude) {
    this.identity = identity;
    this.models = models;
    this.claude = claude;
  }

  @GetMapping
  public Map<String, Object> show() {
    return Map.of("name", identity.name(), "mode", identity.mode(), "intro", identity.intro(), "rules", identity.rules(),
        "mine", models.forChat(true), "theirs", models.forChat(false), "models", Models.ALL);
  }

  @PostMapping
  public void save(@RequestBody JsonNode body) {
    identity.save(body.path("name").asText(), body.path("mode").asText(), body.path("intro").asText(), body.path("rules").asText());
    models.choose(true, body.path("mine").asText());
    models.choose(false, body.path("theirs").asText());
    claude.restartIdle();
  }
}
