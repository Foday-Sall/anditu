package gm.anditu;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Turns a photo, voice note or file into words for Claude: files are saved for its Read tool, voice is transcribed. */
@Component
class Media {
  /** ref is a Telegram file_id or a GOWA "statics/..." path. */
  record Item(String kind, String ref, String fileName, boolean forwarded) {}

  // Telegram bots cannot download anything bigger
  private static final long MAX_BYTES = 20L * 1024 * 1024;
  private static final Logger log = LoggerFactory.getLogger(Media.class);
  private final Settings s;
  private final Telegram telegram;
  private final Path folder;

  Media(Settings s, Telegram telegram) throws IOException {
    this.s = s;
    this.telegram = telegram;
    folder = Files.createDirectories(Path.of(s.dataDir(), "work", "media").toAbsolutePath());
  }

  String describe(Inbound in) {
    Item item = in.media();
    String caption = in.text().isBlank() ? "" : "\n" + in.text();
    // guests get a Claude with no tools, so their files are never downloaded
    if (!in.owner()) return "[sent a " + item.kind() + "]" + caption;
    String label = (item.forwarded() ? "forwarded " : "") + item.kind();
    try {
      Path file = download(in.channel(), item);
      if (!item.kind().equals("voice note")) return "[" + label + " saved at " + file + ", open it with Read]" + caption;
      if (s.transcribe().isBlank()) return "[" + label + " saved at " + file + ", it cannot be heard: transcription is not set up]" + caption;
      return "[" + label + ", transcribed] " + transcribe(file) + caption;
    } catch (IOException | RuntimeException e) {
      // class name only: a Telegram URL holds the bot token
      log.warn("media failed: {}", e.getClass().getSimpleName());
      return "[" + label + " could not be read, tell the owner]" + caption;
    }
  }

  private Path download(String channel, Item item) throws IOException {
    String name = item.fileName().replaceAll("[^A-Za-z0-9._-]|\\.\\.", "_");
    Path file = folder.resolve(UUID.randomUUID().toString().substring(0, 8) + "-" + name.substring(Math.max(0, name.length() - 60)));
    if ("telegram".equals(channel)) {
      var info = Web.JSON.readTree(Web.get(telegram.api("getFile") + "?file_id=" + item.ref(), 20));
      String path = info.path("result").path("file_path").asText();
      Web.download(telegram.api("").replace("/bot", "/file/bot") + path, file, MAX_BYTES);
    } else {
      // only GOWA's own media folder: anything else would make this fetch arbitrary addresses
      if (!item.ref().startsWith("statics/") || item.ref().contains("..")) throw new IllegalArgumentException("bad path");
      String login = Base64.getEncoder().encodeToString((s.gowaUser() + ":" + s.gowaPass()).getBytes(StandardCharsets.UTF_8));
      Web.download(s.gowaUrl() + address("/" + item.ref()), file, MAX_BYTES, "Authorization", "Basic " + login);
    }
    return file;
  }

  /** File names can hold spaces, accents, ? or #, which an address cannot. */
  static String address(String path) {
    try {
      return new URI(null, null, path, null).toASCIIString();
    } catch (URISyntaxException e) {
      throw new IllegalArgumentException(e);
    }
  }

  private String transcribe(Path file) throws IOException {
    Path out = Files.createTempFile(folder, "heard", ".txt");
    var pb = new ProcessBuilder(s.transcribe(), file.toString()).redirectOutput(out.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
    pb.environment().keySet().removeIf(k -> k.startsWith("ANDITU_") || k.endsWith("_TOKEN") || k.endsWith("_KEY"));
    Process p = pb.start();
    try {
      if (!p.waitFor(180, TimeUnit.SECONDS) || p.exitValue() != 0) throw new IllegalStateException("transcribe failed");
      return Files.readString(out).strip();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    } finally {
      p.destroyForcibly();
      Files.deleteIfExists(out);
    }
  }

  @Scheduled(fixedDelay = 86_400_000)
  void prune() {
    long cutoff = System.currentTimeMillis() - 7 * 86_400_000L;
    try (var files = Files.list(folder)) {
      files.map(Path::toFile).filter(f -> f.lastModified() < cutoff).forEach(java.io.File::delete);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
