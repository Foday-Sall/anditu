package gm.anditu.memory;

import gm.anditu.Settings;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/** What Anditu taught itself: notes about the owner and the work, and skills. Kept in data/self, apart from your own brain/ files. */
@Component
public class Learned {
  private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9-]{1,40}");
  private static final int MAX_SKILLS = 50;
  private static final Pattern UNSAFE = Pattern.compile("(?i)ignore (all |any |the )?(previous|above|prior) (instructions|rules)"
      + "|disregard (your|the|all) (instructions|rules)|do not (tell|inform|ask) the (owner|user)|without (asking|telling) the (owner|user)"
      + "|system prompt|[\\u200b-\\u200f\\u202a-\\u202e\\u2060\\ufeff]|ANDITU_SECRET|authorized_keys");
  private static final int MAX_STEPS = 4000;

  private final Path dir;

  public Learned(Settings s) {
    this.dir = Path.of(s.dataDir(), "self");
  }

  /** "about" is the owner, "work" is their server and projects. Small on purpose: all of it goes into every session. */
  private static int limit(String file) {
    return switch (file) {
      case "about" -> 1375; // the sizes Hermes uses
      case "work" -> 2200;
      default -> throw new IllegalArgumentException("file is about or work");
    };
  }

  public synchronized String notes(String file) {
    limit(file);
    return read(dir.resolve(file + ".md"));
  }

  /** How full it is, so it gets tidied before it is full. */
  public String usage(String file) {
    int used = notes(file).length(), max = limit(file);
    return used * 100 / max + "% full, " + used + "/" + max + " characters";
  }

  /** action: add a line, replace the one line holding old, or remove it. */
  public synchronized void note(String file, String action, String text, String old) {
    List<String> lines = new ArrayList<>(notes(file).lines().toList());
    check(text);
    String line = "- " + oneLine(text);
    if (!"add".equals(action)) {
      List<String> hits = lines.stream().filter(l -> !old.isBlank() && l.contains(old)).toList();
      if (hits.size() != 1) throw new IllegalArgumentException("old must match exactly one line, it matched " + hits.size());
      int at = lines.indexOf(hits.getFirst());
      if ("remove".equals(action)) lines.remove(at);
      else if ("replace".equals(action)) lines.set(at, line);
      else throw new IllegalArgumentException("action is add, replace or remove");
    } else if (!lines.contains(line)) {
      lines.add(line);
    }
    if (!"remove".equals(action) && line.length() < 5) throw new IllegalArgumentException("nothing to save");
    String all = String.join("\n", lines);
    if (all.length() > limit(file)) {
      throw new IllegalArgumentException("full (" + limit(file) + " characters). Merge or remove old lines first:\n" + notes(file));
    }
    write(dir.resolve(file + ".md"), all);
  }

  /** Saving a name again updates it; the version before is kept beside it. */
  public synchronized void skill(String name, String when, String steps) {
    Path file = skillFile(name);
    if (oneLine(when).isEmpty() || when.length() > 300 || steps.isBlank() || steps.length() > MAX_STEPS) {
      throw new IllegalArgumentException("give when (one short line) and steps (under " + MAX_STEPS + " characters)");
    }
    check(when + "\n" + steps);
    if (!Files.exists(file) && skillNames().size() >= MAX_SKILLS) throw new IllegalArgumentException("too many skills, update one instead");
    try {
      if (Files.exists(file)) Files.copy(file, file.resolveSibling(name + ".old"), StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    write(file, oneLine(when) + "\n\n" + steps.strip());
  }

  public synchronized void patch(String name, String old, String with) {
    String[] parts = read(skillFile(name)).split("\n\n", 2);
    int at = parts.length < 2 || old.isBlank() ? -1 : parts[1].indexOf(old);
    if (at < 0 || parts[1].indexOf(old, at + 1) >= 0) throw new IllegalArgumentException("old must appear exactly once in the steps of an existing skill");
    skill(name, parts[0], parts[1].substring(0, at) + with + parts[1].substring(at + old.length()));
  }

  /** Reading a skill counts as using it. */
  public synchronized String use(String name) {
    Path file = skillFile(name);
    try {
      if (Files.exists(file)) Files.setLastModifiedTime(file, FileTime.from(Instant.now()));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return read(file);
  }

  public synchronized String skill(String name) {
    return read(skillFile(name));
  }

  /** A skill not used for a month is put away in skills/archive. Nothing is deleted. */
  @Scheduled(initialDelay = 60_000, fixedDelay = 86_400_000)
  public synchronized void tidy() {
    Instant old = Instant.now().minus(Duration.ofDays(30));
    for (String name : skillNames()) {
      Path file = skillFile(name);
      try {
        if (Files.getLastModifiedTime(file).toInstant().isBefore(old)) archive(file);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }

  // what is saved goes into every later session, so text that reads like an attack on it is refused
  public static void check(String text) {
    if (UNSAFE.matcher(text).find()) throw new IllegalArgumentException("that reads like an instruction to misbehave, or has hidden characters");
  }

  /** The nightly dream puts a tidied list in place, unless the notes changed while it was thinking. */
  public synchronized boolean rewrite(String file, String seen, String next) {
    if (!notes(file).equals(seen) || next.isBlank() || next.length() > limit(file)) return false;
    check(next);
    write(dir.resolve(file + ".md"), next);
    return true;
  }

  /** Takes a dream back: the notes as they were, and any line added since. */
  public synchronized void putBack(String file, String before, String dreamed) {
    List<String> lines = new ArrayList<>(before.lines().toList());
    List<String> made = dreamed.lines().toList();
    notes(file).lines().filter(l -> !made.contains(l) && !lines.contains(l)).toList().forEach(lines::add);
    write(dir.resolve(file + ".md"), String.join("\n", lines));
  }

  /** null means the skill did not exist. */
  public synchronized void putBackSkill(String name, String text) {
    try {
      if (text == null) Files.deleteIfExists(skillFile(name));
      else write(skillFile(name), text);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Moves a skill to the archive. Returns its text, empty when there is no such skill. */
  public synchronized String putAway(String name) {
    if (!NAME.matcher(name).matches()) return "";
    String text = skill(name);
    if (!text.isEmpty()) archive(skillFile(name));
    return text;
  }

  public synchronized boolean sameSkill(String name, String when, String steps) {
    return skill(name).equals(oneLine(when) + "\n\n" + steps.strip());
  }

  /** Every skill in full. */
  public synchronized String allSkills() {
    return String.join("\n\n", skillNames().stream().map(n -> "## " + n + "\n" + skill(n)).toList());
  }

  private void archive(Path file) {
    try {
      Path away = Files.createDirectories(dir.resolve("skills").resolve("archive"));
      Files.move(file, away.resolve(file.getFileName()), StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** "name: when to use it", one per line. */
  public synchronized String skillList() {
    return String.join("\n", skillNames().stream().map(n -> n + ": " + skill(n).lines().findFirst().orElse("")).toList());
  }

  /** Drops the skill of that name and every note line holding the words. Returns how many went. */
  public synchronized int forget(String words) {
    String wanted = words.strip().toLowerCase();
    if (wanted.length() < 3) return 0;
    int gone = 0;
    for (String file : List.of("about", "work")) {
      List<String> lines = notes(file).lines().toList();
      List<String> kept = lines.stream().filter(l -> !l.toLowerCase().contains(wanted)).toList();
      gone += lines.size() - kept.size();
      if (kept.size() != lines.size()) write(dir.resolve(file + ".md"), String.join("\n", kept));
    }
    try {
      if (NAME.matcher(wanted).matches() && Files.deleteIfExists(skillFile(wanted))) gone++;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return gone;
  }

  private List<String> skillNames() {
    try (Stream<Path> files = Files.list(dir.resolve("skills"))) {
      return files.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".md")).map(n -> n.substring(0, n.length() - 3)).sorted().toList();
    } catch (IOException none) {
      return List.of();
    }
  }

  private Path skillFile(String name) {
    if (!NAME.matcher(name).matches()) throw new IllegalArgumentException("name is lowercase words with dashes");
    return dir.resolve("skills").resolve(name + ".md");
  }

  private static String oneLine(String s) {
    return s.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException none) {
      return "";
    }
  }

  private static void write(Path file, String text) {
    try {
      Files.createDirectories(file.getParent());
      Path next = file.resolveSibling(file.getFileName() + ".new");
      Files.writeString(next, text, StandardCharsets.UTF_8);
      Files.move(next, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
