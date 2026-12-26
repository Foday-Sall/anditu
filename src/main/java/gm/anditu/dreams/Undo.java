package gm.anditu.dreams;

import gm.anditu.Settings;
import gm.anditu.memory.Learned;
import gm.anditu.memory.Memory;
import gm.anditu.util.Web;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/** Remembers what each dream changed, so the owner can take it back. The last 14 are kept, in data/dreams. */
@Component
public class Undo {
  private static final int KEEP = 14;

  /** One round of a dream: how things were before it. A null value means it did not exist. */
  static final class Changes {
    final com.fasterxml.jackson.databind.node.ObjectNode node = Web.JSON.createObjectNode();

    void notes(String file, String before, String after) {
      node.withObject("/notes").putObject(file).put("before", before).put("after", after);
    }

    void fact(String key, String before) {
      node.withObject("/facts").put(key, before);
    }

    void skill(String name, String before) {
      node.withObject("/skills").put(name, before);
    }

    void ids(String what, List<Long> ids) {
      ids.forEach(node.withArray("/" + what)::add);
    }
  }

  private final Path dir;
  private final Learned learned;
  private final Memory memory;
  private final Diary diary;

  public Undo(Settings s, Learned learned, Memory memory, Diary diary) {
    this.dir = Path.of(s.dataDir(), "dreams").toAbsolutePath();
    this.learned = learned;
    this.memory = memory;
    this.diary = diary;
  }

  void save(String dream, List<Changes> rounds) {
    try {
      Files.createDirectories(dir);
      ArrayNode all = Web.JSON.createArrayNode();
      rounds.forEach(r -> all.add(r.node));
      Path file = dir.resolve(dream + ".json");
      if (!Files.exists(file)) Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
      Files.writeString(file, all.toString());
      List<Path> old = files();
      for (Path p : old.subList(0, Math.max(0, old.size() - KEEP))) Files.delete(p);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Takes back the newest dream. False when there is none. */
  synchronized boolean last() {
    try {
      List<Path> all = files();
      if (all.isEmpty()) return false;
      JsonNode rounds = Web.JSON.readTree(all.getLast().toFile());
      for (int i = rounds.size() - 1; i >= 0; i--) back(rounds.get(i));
      Files.delete(all.getLast());
      return true;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private void back(JsonNode r) {
    r.path("notes").fields().forEachRemaining(e -> learned.putBack(e.getKey(), e.getValue().path("before").asText(), e.getValue().path("after").asText()));
    r.path("facts").fields().forEachRemaining(e -> {
      if (e.getValue().isNull()) memory.dropFact(e.getKey());
      else memory.setFact(e.getKey(), e.getValue().asText());
    });
    r.path("skills").fields().forEachRemaining(e -> learned.putBackSkill(e.getKey(), e.getValue().isNull() ? null : e.getValue().asText()));
    diary.remove(ids(r.path("diary")));
    diary.unhide(ids(r.path("junk")));
  }

  private static List<Long> ids(JsonNode list) {
    List<Long> out = new ArrayList<>();
    list.forEach(n -> out.add(n.asLong()));
    return out;
  }

  private List<Path> files() throws IOException {
    if (!Files.isDirectory(dir)) return List.of();
    try (Stream<Path> all = Files.list(dir)) {
      return all.filter(p -> p.toString().endsWith(".json")).sorted().toList();
    }
  }
}
