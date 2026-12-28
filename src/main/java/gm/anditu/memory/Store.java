package gm.anditu.memory;

import gm.anditu.Settings;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.LinkedHashSet;
import java.util.Properties;
import java.util.Set;
import org.springframework.stereotype.Component;

/** What the dashboard saves. */
@Component
public class Store {
  private final Path file;
  private final Properties values = new Properties();

  public Store(Settings s) throws IOException {
    file = Files.createDirectories(Path.of(s.dataDir(), "dashboard")).resolve(".env");
    if (!Files.exists(file)) return;
    try (var in = Files.newBufferedReader(file)) {
      values.load(in);
    }
  }

  public synchronized String get(String key) {
    return values.getProperty(key, "");
  }

  public synchronized Set<String> list(String key) {
    Set<String> out = new LinkedHashSet<>();
    for (String item : get(key).split(",")) if (!item.isBlank()) out.add(item);
    return out;
  }

  public synchronized void set(String key, String value) {
    values.setProperty(key, value);
    try {
      Path temp = file.resolveSibling("saving.env");
      Files.deleteIfExists(temp);
      Files.createFile(temp, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
      try (var out = Files.newBufferedWriter(temp)) {
        values.store(out, null);
      }
      Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public synchronized void add(String key, String item) {
    Set<String> items = list(key);
    items.add(item);
    set(key, String.join(",", items));
  }

  public synchronized void remove(String key, String item) {
    Set<String> items = list(key);
    items.remove(item);
    set(key, String.join(",", items));
  }
}
