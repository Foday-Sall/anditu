package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;

import com.sun.net.httpserver.HttpServer;
import gm.anditu.agent.Agent;
import gm.anditu.chat.Inbound;
import gm.anditu.chat.Media;
import gm.anditu.memory.Memory;
import gm.anditu.people.Access;
import gm.anditu.whatsapp.Whatsapp;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** A listed contact's photo is shown to their Claude, small, and nothing of it stays on the server. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ContactPhotoTest {
  private static final Path DIR = AppTest.tempDir();
  private static final String FRIEND = "2207100002";
  private static final HttpServer GOWA = gowa();

  private static HttpServer gowa() {
    try {
      var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      server.createContext("/", x -> {
        var out = new ByteArrayOutputStream();
        String path = x.getRequestURI().getPath();
        if (path.contains("junk")) out.write("not a picture".getBytes());
        else if (path.contains("huge")) ImageIO.write(new BufferedImage(8000, 6000, BufferedImage.TYPE_BYTE_BINARY), "png", out);
        else ImageIO.write(new BufferedImage(4000, 3000, BufferedImage.TYPE_INT_RGB), "jpg", out);
        x.sendResponseHeaders(200, out.size());
        x.getResponseBody().write(out.toByteArray());
        x.close();
      });
      server.start();
      return server;
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("anditu.data-dir", DIR::toString);
    r.add("anditu.brain-dir", () -> DIR.resolve("brain").toString());
    r.add("anditu.claude-bin", () -> Path.of("src/test/resources/fake-claude.sh").toAbsolutePath().toString());
    r.add("anditu.gowa-url", () -> "http://127.0.0.1:" + GOWA.getAddress().getPort());
  }

  @Autowired Agent agent;
  @Autowired Media media;
  @Autowired Memory memory;
  @MockitoSpyBean Whatsapp whatsapp;

  private static Inbound photo(String file) {
    return new Inbound("whatsapp", FRIEND, FRIEND, "Buyer", false, "is this the rice?").with(new Media.Item("photo", "statics/media/" + file, file, false));
  }

  @Test
  void theirPhotoReachesClaudeSmallAndIsNotKept() throws Exception {
    List<String> sent = new CopyOnWriteArrayList<>();
    doNothing().when(whatsapp).typing(any(), anyBoolean());
    doAnswer(i -> sent.add(i.getArgument(1))).when(whatsapp).send(any(), any());
    memory.setFact(Access.noteKey("whatsapp", FRIEND), "be nice");

    agent.submit(photo("rice.jpg"), "photo-1");
    for (int i = 0; i < 150 && sent.isEmpty(); i++) Thread.sleep(100);
    assertThat(sent).hasSize(1).first().asString().contains("saw a photo", "is this the rice?");
    String line = Files.readString(DIR.resolve("work/picture.log"));
    String data = line.replaceFirst("(?s).*\"data\":\"([^\"]+)\".*", "$1");
    var seen = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(data)));
    assertThat(Math.max(seen.getWidth(), seen.getHeight())).isBetween(700, 1568);
    try (var files = Files.list(DIR.resolve("work/media"))) {
      assertThat(files.toList()).isEmpty();
    }
  }

  @Test
  void whatIsNotAPictureOrIsHugeIsNotShown() {
    assertThat(media.picture(photo("junk.jpg"))).isNull();
    assertThat(media.picture(photo("huge.png"))).isNull();
    assertThat(media.picture(new Inbound("whatsapp", FRIEND, FRIEND, "Buyer", false, "").with(new Media.Item("file", "statics/media/a.pdf", "a.pdf", false)))).isNull();
  }
}
