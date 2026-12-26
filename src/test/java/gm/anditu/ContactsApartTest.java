package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;

import gm.anditu.agent.Agent;
import gm.anditu.agent.Claude;
import gm.anditu.chat.Inbound;
import gm.anditu.memory.Memory;
import gm.anditu.people.Access;
import gm.anditu.safety.OwnerEmail;
import gm.anditu.safety.Vault;
import gm.anditu.whatsapp.Whatsapp;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** A hundred people text at the same moment: each has a session alone, and none is given anything of the owner or of the others. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ContactsApartTest {
  static final Path DIR = AppTest.tempDir();
  static final int PEOPLE = 100, MOST = 6;

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("anditu.data-dir", DIR::toString);
    r.add("anditu.brain-dir", () -> DIR.resolve("brain").toString());
    r.add("anditu.claude-bin", () -> Path.of("src/test/resources/fake-claude.sh").toAbsolutePath().toString());
    r.add("anditu.max-live", () -> String.valueOf(MOST));
    r.add("anditu.owner-whatsapp", () -> "2200000001");
  }

  @Autowired Agent agent;
  @Autowired Claude claude;
  @Autowired Memory memory;
  @Autowired Vault vault;
  @MockitoSpyBean Whatsapp whatsapp;

  @Test
  void everyoneIsAnsweredAloneAndInTurn() throws Exception {
    Files.createDirectories(DIR.resolve("brain"));
    Files.writeString(DIR.resolve("brain/USER.md"), "CANARY-about-owner");
    Files.writeString(DIR.resolve("brain/MEMORY.md"), "CANARY-brain-memory");
    memory.setFact("plan", "CANARY-fact");
    vault.put("CANARY_KEY_NAME", "canary-key-value-123");
    memory.log("whatsapp", "2200000001", "Boss", "owner", "in", "CANARY-admin-chat");

    Map<String, String> answers = new ConcurrentHashMap<>();
    doNothing().when(whatsapp).typing(any(), anyBoolean());
    doAnswer(i -> answers.merge(i.getArgument(0), i.getArgument(1), (a, b) -> a + "\n" + b)).when(whatsapp).send(any(), any());
    for (int n = 0; n < PEOPLE; n++) memory.setFact(Access.noteKey("whatsapp", number(n)), "PROMPT-FOR-" + number(n));
    for (int n = 0; n < PEOPLE; n++) agent.submit(new Inbound("whatsapp", number(n), number(n), "P" + n, false, "hello from " + number(n)), null);

    int busiest = 0;
    for (long end = System.currentTimeMillis() + 60_000; answers.size() < PEOPLE && System.currentTimeMillis() < end; Thread.sleep(20)) {
      busiest = Math.max(busiest, claude.running());
    }
    assertThat(answers).hasSize(PEOPLE);
    assertThat(busiest).isBetween(1, MOST);
    answers.forEach((who, said) -> assertThat(said).contains("hello from " + who).satisfies(s -> assertThat(s.split("hello from")).hasSize(2)));

    List<String> ids = Files.readAllLines(DIR.resolve("work/starts.log"));
    assertThat(ids).hasSize(PEOPLE).doesNotHaveDuplicates().allMatch(l -> l.startsWith("--session-id "));
    List<Path> given;
    try (var files = Files.list(DIR.resolve("work"))) {
      given = files.filter(f -> f.getFileName().toString().startsWith("contact-")).toList();
    }
    assertThat(given).hasSize(PEOPLE);
    for (Path f : given) {
      String all = Files.readString(f);
      assertThat(all).doesNotContain("CANARY", "canary", "2200000001", "ANDITU_SECRET", "ANDITU_URL", "GH_TOKEN");
      assertThat(all).contains("--tools= ", "CLAUDE_CODE_DISABLE_AUTO_MEMORY=1", "CLAUDE_CODE_DISABLE_CLAUDE_MDS=1", "CLAUDE_CODE_DISABLE_ENVIRONMENT_INFO=1");
      assertThat(all.split("PROMPT-FOR-")).as("only their own prompt").hasSize(2);
    }
  }

  @Test
  void theOwnersEmailNeverReachesAContact() throws IOException {
    Path file = Files.createTempFile("account", ".json");
    Files.writeString(file, "{\"oauthAccount\":{\"emailAddress\":\"bossman@mail.example.com\"}}");
    OwnerEmail email = new OwnerEmail(file);
    for (String s : List.of("bossman@mail.example.com", "BossMan@Mail.Example.com", "b o s s m a n at mail dot example dot com", "b-o-s-s-m-a-n", "bossman (at) mail.example.com")) {
      assertThat(email.hide("It is " + s + " ok?")).as(s).isEqualTo("It is [private] ok?");
    }
    assertThat(email.hide("I met the boss at the mall")).isEqualTo("I met the boss at the mall");
    assertThat(new OwnerEmail(Path.of("/no/such/file")).hide("same")).isEqualTo("same");
  }

  private static String number(int n) {
    return "22071" + (10_000 + n);
  }
}
