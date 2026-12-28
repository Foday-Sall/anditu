package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import gm.anditu.agent.Agent;
import gm.anditu.agent.Queue;
import gm.anditu.chat.Inbound;
import gm.anditu.memory.Memory;
import gm.anditu.people.Access;
import gm.anditu.tasks.Scheduler;
import gm.anditu.tasks.Tasks;
import gm.anditu.telegram.Telegram;
import gm.anditu.whatsapp.Whatsapp;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** Scheduling, replying on the right channel, search and crash recovery, with the real network channels stubbed. */
@SpringBootTest
class ScenarioTest {
  static final Path DIR = tempDir();

  static Path tempDir() {
    try {
      return Files.createTempDirectory("anditu-scenario");
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("anditu.data-dir", DIR::toString);
    r.add("anditu.brain-dir", () -> DIR.resolve("brain").toString());
    r.add("anditu.claude-bin", () -> Path.of("src/test/resources/fake-claude.sh").toAbsolutePath().toString());
    r.add("anditu.turn-seconds", () -> "5");
    r.add("anditu.job-seconds", () -> "5");
    r.add("anditu.owner-whatsapp", () -> "2200000001");
    r.add("anditu.owner-telegram", () -> "555");
    r.add("anditu.guests", () -> "whatsapp:+220 000-0009"); // written loosely on purpose: it must still match
  }

  @Autowired Agent agent;
  @Autowired Tasks tasks;
  @Autowired Memory memory;
  @Autowired Queue queue;
  @Autowired Access access;
  @Autowired Scheduler scheduler;
  @MockitoSpyBean Whatsapp whatsapp;
  @MockitoSpyBean Telegram telegram;

  private static Inbound owner(String channel, String chatId, String text) {
    return new Inbound(channel, chatId, chatId, "Boss", true, text);
  }

  private Optional<Tasks.Task> task(String prompt) {
    return tasks.due(Long.MAX_VALUE).stream().filter(t -> t.prompt().equals(prompt)).findFirst();
  }

  @Test
  void reminderAnswersOnTheChannelItWasAskedOn() {
    String reply = agent.ask(owner("whatsapp", "2200000001", "DO: +5m :: drink water"));
    assertThat(reply).contains("OK, I will do it at ").doesNotContain("SCHEDULE:");
    Tasks.Task t = task("drink water").orElseThrow();
    assertThat(t.channel()).isEqualTo("whatsapp");
    assertThat(t.chatId()).isEqualTo("2200000001");
  }

  @Test
  void reminderCanBeSentToAnotherChannelOnRequest() {
    agent.ask(owner("whatsapp", "2200000001", "DO: +5m @telegram :: call mum"));
    Tasks.Task t = task("call mum").orElseThrow();
    assertThat(t.channel()).isEqualTo("telegram");
    assertThat(t.chatId()).isEqualTo("555");
  }

  @Test
  void aTimeItCannotReadIsReportedNotSilentlyDropped() {
    assertThat(agent.ask(owner("telegram", "555", "DO: whenever :: vague job"))).contains("could not schedule");
    assertThat(task("vague job")).isEmpty();
  }

  @Test
  void aGuestCannotScheduleAnything() {
    Inbound guest = new Inbound("whatsapp", "2200000009", "2200000009", "Friend", false, "DO: +5m :: sneaky job");
    assertThat(agent.ask(guest)).doesNotContain("SCHEDULE");
    assertThat(task("sneaky job")).isEmpty();
  }

  @Test
  void aDueTaskFiresAndAnswersOnItsOwnChannel() {
    doNothing().when(telegram).send(any(), any());
    doNothing().when(whatsapp).send(any(), any());
    tasks.add(System.currentTimeMillis() - 1000, null, "telegram", "555", "stretch now");
    scheduler.tick();
    verify(telegram, timeout(5000)).send(eq("555"), contains("stretch now"));
    verify(whatsapp, never()).send(any(), contains("stretch now"));
    assertThat(task("stretch now")).isEmpty(); // a one-shot task is finished after it fires
  }

  @Test
  void aRepeatingTaskMovesToItsNextSlot() {
    doNothing().when(telegram).send(any(), any());
    long runAt = System.currentTimeMillis() - 1000;
    tasks.add(runAt, 600_000L, "telegram", "555", "daily vitamins");
    scheduler.tick();
    verify(telegram, timeout(5000)).send(eq("555"), contains("daily vitamins"));
    assertThat(task("daily vitamins").orElseThrow().runAt()).isEqualTo(runAt + 600_000L); // same grid: no drift
    long missed = System.currentTimeMillis() - 2_500_000; // four 10-minute slots missed while Anditu was down
    tasks.add(missed, 600_000L, "telegram", "555", "stand up");
    scheduler.tick();
    assertThat(task("stand up").orElseThrow().runAt()).isEqualTo(missed + 3_000_000L); // runs once, then the next future slot
  }

  @Test
  void messagesSavedBeforeACrashAreAnsweredAfterRestart() {
    doNothing().when(telegram).send(any(), any());
    queue.add("recover:grape", owner("telegram", "555", "recovered grape").toJson().toString());
    agent.recover();
    verify(telegram, timeout(5000)).send(eq("555"), contains("grape"));
    for (int i = 0; i < 50 && queue.pending().stream().anyMatch(r -> r.payload().contains("grape")); i++) sleep(100);
    assertThat(queue.pending().stream().anyMatch(r -> r.payload().contains("grape"))).isFalse();
  }

  @Test
  void searchPrefersAllWordsThenAnyWordAndMatchesPrefixes() {
    memory.log("telegram", "555", "Boss", "owner", "in", "banana smoothie recipe");
    memory.log("telegram", "555", "Boss", "owner", "in", "banana bread");
    assertThat(memory.search("banana smoothie", 5)).hasSize(1); // a row has every word, so no fallback
    assertThat(memory.search("smoothie zebra", 5)).hasSize(1); // no row has both: any word counts
    assertThat(memory.search("smoo", 5)).hasSize(1); // words match as prefixes
    assertThat(memory.search("\"OR (* NEAR AND", 5)).isNotNull(); // FTS syntax in user text must not throw
    assertThat(memory.search("   ", 5)).isEmpty();
  }

  @Test
  void theSameNumberInAnyWhatsappFormIsTheOwner() {
    for (String raw : List.of("2200000001", "+2200000001", "2200000001@s.whatsapp.net", "2200000001:12@s.whatsapp.net")) {
      assertThat(access.admit("whatsapp", raw, "Boss", "hi")).hasValueSatisfying(in -> assertThat(in.owner()).isTrue());
    }
    assertThat(access.admit("whatsapp", "2200000009", "Friend", "hi")).hasValueSatisfying(in -> assertThat(in.owner()).isFalse());
    assertThat(access.admit("whatsapp", "2209999999", "Stranger", "hi")).isEmpty();
  }

  @Test
  void ownerChatsShareOneSessionButGuestsGetTheirOwn() {
    assertThat(owner("whatsapp", "2200000001", "x").chatKey()).isEqualTo(owner("telegram", "555", "x").chatKey());
    assertThat(new Inbound("whatsapp", "2200000009", "2200000009", "F", false, "x").chatKey()).isEqualTo("whatsapp:2200000009");
  }

  @Test
  void ownerPhoneNumberNeverLeavesInAReply() {
    assertThat(agent.ask(owner("telegram", "555", "my number is 2200000001 ok"))).doesNotContain("2200000001");
  }

  private static void sleep(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
