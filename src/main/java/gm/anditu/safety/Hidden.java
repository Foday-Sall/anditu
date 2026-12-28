package gm.anditu.safety;

import gm.anditu.logins.Logins;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Every saved secret that may never leave in a message: API keys and website passwords. */
@Component
public class Hidden {
  private final Vault vault;
  private final Logins logins;

  public Hidden(Vault vault, Logins logins) {
    this.vault = vault;
    this.logins = logins;
  }

  public List<String> values() {
    List<String> all = new ArrayList<>(vault.values());
    all.addAll(logins.passwords());
    return all;
  }

  public boolean isIn(Path file) {
    List<String> saved = values();
    if (saved.isEmpty()) return false;
    try {
      String content = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
      return saved.stream().anyMatch(v -> content.contains(new String(v.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1)));
    } catch (IOException e) {
      return true;
    }
  }
}
