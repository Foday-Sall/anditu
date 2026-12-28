package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import gm.anditu.agent.Agent;
import gm.anditu.chat.Inbound;
import gm.anditu.memory.Store;
import gm.anditu.tasks.Scheduler;
import gm.anditu.tasks.Tasks;
import gm.anditu.telegram.Telegram;
import gm.anditu.whatsapp.Watch;
import gm.anditu.whatsapp.Whatsapp;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** Reminders and timed jobs when Claude cannot answer or is busy, and the news that WhatsApp is disconnected. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LateJobsTest {
  private static final Path DIR = AppTest.tempDir();

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) throws Exception {
    Path claude = DIR.resolve("claude.sh");
    Files.writeString(claude, """
        #!/bin/sh
        while read -r l; do
          case "$l" in *SLOW*) sleep 6 ;; esac
          case "$l" in *ACTS*) echo '{"type":"assistant","message":{"content":[{"type":"tool_use","name":"Bash","input":{}}]}}' ;; esac
          echo '{"type":"result","is_error":true,"result":"You have hit your limit","session_id":"s"}'
        done
        """);
    claude.toFile().setExecutable(true);
    r.add("anditu.data-dir", DIR::toString);
    r.add("anditu.brain-dir", () -> DIR.resolve("brain").toString());
    r.add("anditu.claude-bin", claude::toString);
    r.add("anditu.owner-telegram", () -> "555");
    r.add("anditu.telegram-token", () -> "");
  }

  @Autowired Agent agent;
  @Autowired Tasks tasks;
  @Autowired Scheduler scheduler;
  @Autowired Watch watch;
  @Autowired Store store;
  @MockitoSpyBean Telegram telegram;
  @MockitoSpyBean Whatsapp whatsapp;
  private final List<String> sent = new CopyOnWriteArrayList<>();

  @BeforeEach
  void quiet() {
    doAnswer(i -> sent.add(i.getArgument(1))).when(telegram).send(eq("555"), any());
    doReturn("1").when(telegram).post(any(), any());
    doNothing().when(telegram).edit(any(), any(), any());
    doNothing().when(telegram).typing(any(), anyBoolean());
  }

  private String after(String prompt, Long repeat) throws Exception {
    sent.clear();
    tasks.add(System.currentTimeMillis() - 1, repeat, "telegram", "555", prompt, true);
    scheduler.tick();
    for (int i = 0; i < 80 && sent.isEmpty(); i++) Thread.sleep(100);
    return String.join("\n", sent);
  }

  private long waiting(String prompt) {
    return tasks.pending().stream().filter(t -> t.prompt().equals(prompt)).count();
  }

  @Test
  void aReminderStillComesWhenTheLimitIsUsedUp() throws Exception {
    assertThat(after("remind the owner to take medicine", null)).isEqualTo("**Reminder:** take medicine");
    assertThat(waiting("remind the owner to take medicine")).isZero();
  }

  @Test
  void aJobIsTriedAgainThreeTimesInAll() throws Exception {
    assertThat(after("fetch my timetable", null)).contains("Claude limit is used up", "fetch my timetable", "try again");
    for (int i = 0; i < 2; i++) {
      var t = tasks.pending().stream().filter(x -> x.prompt().equals("fetch my timetable")).findFirst().orElseThrow();
      assertThat(t.runAt()).isGreaterThan(System.currentTimeMillis() + 1_500_000);
      sent.clear();
      agent.submit(Inbound.job("telegram", "555", Inbound.ASKED + t.prompt(), t.id()), null);
      for (int k = 0; k < 80 && sent.isEmpty(); k++) Thread.sleep(100);
    }
    assertThat(sent.getLast()).contains("stopped trying");
    assertThat(waiting("fetch my timetable")).isZero();
    assertThat(tasks.failures(System.currentTimeMillis())).anyMatch(t -> t.prompt().equals("fetch my timetable") && t.failed());
  }

  @Test
  void aHalfDoneJobIsNeverRunTwice() throws Exception {
    assertThat(after("ACTS then stop", null)).contains("half done");
    assertThat(waiting("ACTS then stop")).isZero();
    assertThat(after("ACTS daily", 86_400_000L)).contains("half done");
    assertThat(waiting("ACTS daily")).isEqualTo(1);
  }

  @Test
  void aReminderDoesNotWaitBehindALongJob() throws Exception {
    agent.submit(new Inbound("telegram", "555", "555", "Boss", true, "SLOW work"), null);
    Thread.sleep(300);
    long start = System.currentTimeMillis();
    assertThat(after("remind the owner to pray", null)).isEqualTo("**Reminder:** pray");
    assertThat(System.currentTimeMillis() - start).isLessThan(4000);
  }

  @Test
  void onlyPlainWordsAreAReminder() {
    assertThat(Tasks.reminder("remind me about the meeting")).hasValue("the meeting");
    assertThat(Tasks.reminder("Reminder: drink water")).hasValue("drink water");
    assertThat(Tasks.reminder("remind the owner of the weather, search it first")).isEmpty();
    assertThat(Tasks.reminder("build a website")).isEmpty();
  }

  @Test
  void aLostWhatsappIsToldOnceAndAgainWhenItIsBack() {
    doReturn("x").when(telegram).token();
    doReturn(true).when(whatsapp).linked();
    watch.look();
    sent.clear();
    doReturn(false).when(whatsapp).linked();
    for (int i = 0; i < 6; i++) watch.look();
    assertThat(sent).hasSize(1).first().asString().contains("disconnected");
    doReturn(true).when(whatsapp).linked();
    for (int i = 0; i < 3; i++) watch.look();
    assertThat(sent).hasSize(2).last().asString().contains("connected again");
    store.set(Watch.KEY, "");
    doReturn(false).when(whatsapp).linked();
    for (int i = 0; i < 6; i++) watch.look();
    assertThat(sent).hasSize(2);
  }
}
