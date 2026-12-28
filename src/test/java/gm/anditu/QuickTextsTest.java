package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;

import gm.anditu.agent.Agent;
import gm.anditu.chat.Inbound;
import gm.anditu.memory.Memory;
import gm.anditu.people.Access;
import gm.anditu.safety.Rules;
import gm.anditu.tasks.Scheduler;
import gm.anditu.tasks.Tasks;
import gm.anditu.whatsapp.Whatsapp;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** Short texts in a row, a bridge that is down for a while, and commands too long to read at a glance. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class QuickTextsTest {
  private static final Path DIR = AppTest.tempDir();
  private static final String FRIEND = "2207100001";

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("anditu.data-dir", DIR::toString);
    r.add("anditu.brain-dir", () -> DIR.resolve("brain").toString());
    r.add("anditu.claude-bin", () -> Path.of("src/test/resources/fake-claude.sh").toAbsolutePath().toString());
    r.add("anditu.owner-whatsapp", () -> "2200000001");
  }

  @Autowired Agent agent;
  @Autowired Memory memory;
  @Autowired Tasks tasks;
  @Autowired Scheduler scheduler;
  @MockitoSpyBean Whatsapp whatsapp;

  @Test
  void textsInARowGetOneAnswerAndAScheduledMessageIsTriedAgain() throws Exception {
    List<String> sent = new CopyOnWriteArrayList<>();
    boolean[] down = {false};
    doNothing().when(whatsapp).typing(any(), anyBoolean());
    doAnswer(i -> {
      if (down[0] && FRIEND.equals(i.getArgument(0))) throw new IllegalStateException("down");
      return sent.add(i.getArgument(0) + "|" + i.getArgument(1));
    }).when(whatsapp).send(any(), any());
    memory.setFact(Access.noteKey("whatsapp", FRIEND), "be nice");

    for (String t : List.of("hi", "are you there", "I need", "2 bags of rice")) agent.submit(new Inbound("whatsapp", FRIEND, FRIEND, "Buyer", false, t), null);
    for (int i = 0; i < 100 && sent.isEmpty(); i++) Thread.sleep(100);
    Thread.sleep(500);
    assertThat(sent).hasSize(1).first().asString().contains("hi", "are you there", "I need", "2 bags of rice");

    sent.clear();
    down[0] = true;
    tasks.add(System.currentTimeMillis() - 1000, null, "send", FRIEND, "Happy birthday");
    scheduler.tick();
    assertThat(sent).hasSize(1).first().asString().contains("keep trying");
    down[0] = false;
    agent.resend(System.currentTimeMillis() + 60_000);
    assertThat(sent).contains(FRIEND + "|Happy birthday");
  }

  @Test
  void aLongCommandIsCheckedToItsEndAndShownWordForWord() {
    String bad = "sqlite3 data/anditu.db .dump";
    for (int pad : new int[] {0, 500, 1990, 2100, 2990, 9000, 19_000}) {
      assertThat(Rules.violation("echo " + "x".repeat(pad) + "; " + bad)).as("after %d letters", pad).isPresent();
    }
    assertThat(Rules.violation("systemctl stop" + " ".repeat(5000) + "anditu")).isPresent();
    assertThat(Rules.violation("echo " + "x".repeat(9000))).isEmpty();
    assertThat(Rules.isRisky("echo " + "x".repeat(2100))).isTrue();
    assertThat(Rules.violation("echo " + "x".repeat(21_000)).orElse("")).contains("too long");
    long start = System.nanoTime();
    Rules.violation("systemctl stop ".repeat(1300));
    assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(3000);
  }
}
