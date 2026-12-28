package gm.anditu.memory;

import gm.anditu.Settings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** A copy of the database every day, in data/backups. The last seven are kept. */
@Component
public class Backup {
  private static final int KEEP = 7;
  private final Db db;
  private final Path dir;

  public Backup(Db db, Settings s) {
    this.db = db;
    this.dir = Path.of(s.dataDir(), "backups").toAbsolutePath();
  }

  @Scheduled(initialDelay = 300_000, fixedDelay = 21_600_000)
  public void run() {
    // the name starts with anditu.db, which Claude may not read
    Path today = dir.resolve("anditu.db." + LocalDate.now());
    if (Files.exists(today)) return;
    try {
      Files.createDirectories(dir);
      Path half = dir.resolve("anditu.db.new");
      Files.deleteIfExists(half);
      Files.createFile(half, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
      db.sql("VACUUM INTO ?").param(half.toString()).update();
      Files.move(half, today, StandardCopyOption.ATOMIC_MOVE);
      for (Path old : old()) Files.deleteIfExists(old);
    } catch (IOException | RuntimeException e) {
      LoggerFactory.getLogger(Backup.class).warn("no backup today: {}", e.getClass().getSimpleName());
    }
  }

  private List<Path> old() throws IOException {
    try (Stream<Path> files = Files.list(dir)) {
      List<Path> all = files.filter(f -> f.getFileName().toString().matches("anditu\\.db\\.\\d{4}-\\d{2}-\\d{2}")).sorted().toList();
      return all.subList(0, Math.max(0, all.size() - KEEP));
    }
  }
}
