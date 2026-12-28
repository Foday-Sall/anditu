package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;

import gm.anditu.agent.Claude;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Many people write at once: few Claude programs run, everyone is answered, and the owner never waits. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WaitingLineTest {
  private static final Path DIR = OwnerToolsTest.tempDir();

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("anditu.data-dir", DIR::toString);
    r.add("anditu.brain-dir", () -> DIR.resolve("brain").toString());
    r.add("anditu.claude-bin", () -> Path.of("src/test/resources/fake-claude.sh").toAbsolutePath().toString());
    r.add("anditu.turn-seconds", () -> "20");
    r.add("anditu.job-seconds", () -> "20");
    r.add("anditu.max-live", () -> "3");
  }

  @Autowired Claude claude;

  @Test
  void contactsWaitTheirTurnAndTheOwnerDoesNot() throws Exception {
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      List<CompletableFuture<Claude.Result>> contacts = new ArrayList<>();
      for (int i = 0; i < 6; i++) {
        String chat = "whatsapp:220000010" + i;
        contacts.add(CompletableFuture.supplyAsync(() -> claude.run(chat, false, "STEPS"), pool)); // about 4 seconds each
      }
      Thread.sleep(1000);
      long asked = System.nanoTime();
      assertThat(claude.run("owner", true, "hi").text()).isEqualTo("echo: hi");
      assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - asked)).isLessThan(3000);

      int most = 0;
      var all = CompletableFuture.allOf(contacts.toArray(CompletableFuture[]::new));
      while (!all.isDone()) {
        most = Math.max(most, claude.running());
        Thread.sleep(50);
      }
      assertThat(most).isBetween(1, 3);
      for (var c : contacts) assertThat(c.join().text()).isEqualTo("echo: STEPS");
    }
  }
}
