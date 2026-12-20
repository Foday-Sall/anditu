package gm.anditu;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Shared secret between the daemon and the Claude hook/memory calls. Created once, kept in the data folder. */
@Component
public class Secret {
  private final String value;

  public Secret(Settings s) throws IOException {
    Path file = Path.of(s.dataDir(), "internal-secret");
    if (!Files.exists(file)) {
      byte[] b = new byte[32];
      new SecureRandom().nextBytes(b);
      try {
        // owner-only from the moment it exists, never world-readable even briefly
        Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
      } catch (UnsupportedOperationException nonPosix) {
        Files.createFile(file);
      }
      Files.writeString(file, HexFormat.of().formatHex(b));
    }
    value = Files.readString(file).strip();
  }

  String value() {
    return value;
  }

  void check(String got) {
    if (got == null || !MessageDigest.isEqual(got.getBytes(StandardCharsets.UTF_8), value.getBytes(StandardCharsets.UTF_8))) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
  }
}
