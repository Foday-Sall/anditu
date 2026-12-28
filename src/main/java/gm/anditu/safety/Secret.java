package gm.anditu.safety;

import gm.anditu.Settings;
import gm.anditu.util.OwnerFile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** The password between Anditu and Claude. */
@Component
public class Secret {
  private final String value;

  public Secret(Settings s) throws IOException {
    Path file = Path.of(s.dataDir(), "internal-secret");
    String saved = Files.exists(file) ? Files.readString(file).strip() : "";
    // an empty or cut off file would let an empty password in. A new one is safe: Claude gets it at each start
    if (!saved.matches("[0-9a-f]{64}")) {
      byte[] b = new byte[32];
      new SecureRandom().nextBytes(b);
      saved = HexFormat.of().formatHex(b);
      OwnerFile.write(file, saved.getBytes(StandardCharsets.UTF_8));
    }
    value = saved;
  }

  public String value() {
    return value;
  }

  public void check(String got) {
    if (got == null || !MessageDigest.isEqual(got.getBytes(StandardCharsets.UTF_8), value.getBytes(StandardCharsets.UTF_8))) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
  }
}
