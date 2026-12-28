package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;

import gm.anditu.agent.Claude;
import gm.anditu.chat.Channel;
import gm.anditu.chat.Inbound;
import gm.anditu.chat.Media;
import gm.anditu.memory.Store;
import gm.anditu.telegram.Telegram;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MediaTest {
  @TempDir Path dir;

  private Media media(String gowa, String transcribe) throws IOException {
    var s = new Settings(dir.toString(), "brain", "claude", "sonnet", 40, 600, 1800, 1800, 3, 120, 2000L, 30, "UTC", gowa, "admin", "pw",
        "claude", "", "", transcribe, "", "cloudflared", "", List.of(), List.of(), List.of());
    try {
      return new Media(s, new Telegram(s, new Store(s)));
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  private static Inbound message(boolean owner, String kind, String ref) {
    return new Inbound("whatsapp", "1", "1", "A", owner, "look", new Media.Item(kind, ref, "../../a b.ogg", false));
  }

  @Test
  void savesPhotosTranscribesVoiceAndSurvivesTheQueue() throws Exception {
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/statics/", x -> {
      x.sendResponseHeaders(200, 5);
      x.getResponseBody().write("bytes".getBytes());
      x.close();
    });
    server.start();
    try {
      String url = "http://127.0.0.1:" + server.getAddress().getPort();
      Path script = Files.writeString(dir.resolve("t.sh"), "#!/bin/sh\necho hello there\n");
      Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwx------"));
      Media media = media(url, script.toString());

      String photo = media.describe(message(true, "photo", "statics/media/x.jpg"));
      assertThat(photo).contains("open it with Read").contains("look").doesNotContain("..");
      assertThat(media.describe(message(true, "voice note", "statics/media/x.ogg"))).contains("hello there");
      assertThat(media(url, "").describe(message(true, "voice note", "statics/media/x.ogg"))).contains("not set up");
      assertThat(media.describe(message(true, "file", "http://evil.example/x"))).contains("could not be read");
      assertThat(media.describe(message(false, "photo", "statics/media/x.jpg"))).isEqualTo("[sent a photo]\nlook");
      Inbound in = message(true, "photo", "statics/media/x.jpg");
      assertThat(Inbound.from(in.toJson())).isEqualTo(in);
    } finally {
      server.stop(0);
    }
  }

  @Test
  void anyFileNameMakesAValidAddress() {
    assertThat(Media.address("/statics/media/1-ab-my file é #1?.pdf")).isEqualTo("/statics/media/1-ab-my%20file%20%C3%A9%20%231%3F.pdf");
  }

  @Test
  void anEmojiIsNeverCutInHalf() {
    assertThat(Channel.chunk("abc\uD83D\uDE00def", 4).getFirst()).isEqualTo("abc");
  }

  /** A rule without "//" only covers the work folder, and Anditu's own secrets are outside it. */
  @Test
  void secretsAreHiddenOnTheWholeDisk() {
    assertThat(Claude.DENIED).contains("Read(//**/.env)", "Read(//**/internal-secret)", "Edit(//**/.env)");
  }
}
