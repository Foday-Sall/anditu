package gm.anditu.logins;

import gm.anditu.agent.Claude;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Website logins on the dashboard. A saved password never comes back out. */
@RestController
@RequestMapping("/admin/api/logins")
public class LoginsPage {
  private final Logins logins;
  private final Claude claude;

  public LoginsPage(Logins logins, Claude claude) {
    this.logins = logins;
    this.claude = claude;
  }

  @GetMapping
  public List<Map<String, String>> all() {
    return logins.all().stream().map(l -> Map.of("name", l.name(), "host", l.host(), "url", l.url(), "email", logins.hint(l))).toList();
  }

  @PostMapping
  public void save(@RequestBody JsonNode body) {
    logins.put(body.path("name").asText().strip(), body.path("url").asText().strip(), body.path("email").asText().strip(), body.path("password").asText());
    claude.restartIdle();
  }

  @PostMapping("/remove")
  public void remove(@RequestBody JsonNode body) {
    logins.remove(body.path("name").asText());
    claude.restartIdle();
  }
}
