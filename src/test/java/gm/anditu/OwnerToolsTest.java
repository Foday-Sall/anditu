package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import gm.anditu.agent.Agent;
import gm.anditu.agent.Claude;
import gm.anditu.chat.Inbound;
import gm.anditu.memory.Memory;
import gm.anditu.people.Access;
import gm.anditu.tasks.Tasks;
import gm.anditu.telegram.Telegram;
import gm.anditu.whatsapp.Whatsapp;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.util.LinkedMultiValueMap;

/** The owner's tools (search, tasks, messaging contacts, /new), turn order, crash recovery and the process cap. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OwnerToolsTest {
  static final Path DIR = tempDir();

  static Path tempDir() {
    try {
      return Files.createTempDirectory("anditu-tools");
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
    r.add("anditu.max-live", () -> "2");
    r.add("anditu.owner-telegram", () -> "555");
    r.add("anditu.guests", () -> "whatsapp:2200000777,whatsapp:2200000666");
  }

  @Autowired TestRestTemplate rest;
  @Autowired Agent agent;
  @Autowired Memory memory;
  @Autowired Tasks tasks;
  @Autowired Claude claude;
  @Autowired Access access;
  @MockitoSpyBean Telegram telegram;
  @MockitoSpyBean Whatsapp whatsapp;
  final List<String> sent = new CopyOnWriteArrayList<>();

  @BeforeEach
  void captureTelegram() {
    sent.clear();
    doAnswer(inv -> sent.add(inv.getArgument(0) + "|" + inv.getArgument(1))).when(telegram).send(any(), any());
    doAnswer(inv -> sent.add(inv.getArgument(0) + "|" + inv.getArgument(1))).when(whatsapp).send(any(), any());
  }

  private static Inbound owner(String text) {
    return new Inbound("telegram", "555", "555", "Boss", true, text);
  }

  private HttpHeaders secretHeader() throws IOException {
    HttpHeaders h = new HttpHeaders();
    h.set("X-Secret", Files.readString(DIR.resolve("internal-secret")).strip());
    return h;
  }

  private String post(String path, String... form) throws IOException {
    HttpHeaders h = secretHeader();
    h.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
    var body = new LinkedMultiValueMap<String, String>();
    for (int i = 0; i + 1 < form.length; i += 2) body.add(form[i], form[i + 1]);
    return rest.postForObject(path, new HttpEntity<>(body, h), String.class);
  }

  private String get(String path) throws IOException {
    return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(secretHeader()), String.class).getBody();
  }

  @Test
  void searchTakesAFormPostWithSpacesAndClampsTheLimit() throws Exception {
    for (int i = 0; i < 3; i++) memory.log("telegram", "555", "Boss", "owner", "in", "quokka picnic " + i);
    assertThat(post("/memory/search", "q", "quokka picnic")).contains("quokka");
    assertThat(post("/memory/search", "q", "quokka", "limit", "-1").lines().count()).isEqualTo(1);
  }

  @Test
  void tasksCanBeListedAndCancelled() throws Exception {
    tasks.add(System.currentTimeMillis() + 3_600_000, null, "telegram", "555", "water the plants");
    String line = get("/tasks").lines().filter(l -> l.contains("water the plants")).findFirst().orElseThrow();
    assertThat(line).contains("@telegram");
    String id = line.substring(0, line.indexOf(':'));
    assertThat(post("/tasks/cancel", "id", id)).isEqualTo("cancelled");
    assertThat(get("/tasks")).doesNotContain("water the plants");
    assertThat(post("/tasks/cancel", "id", id)).startsWith("no pending task");
  }

  @Test
  void nobodyOutsideThePeopleListIsEverMessaged() throws Exception {
    assertThat(post("/message/send", "channel", "whatsapp", "to", "2200000321", "text", "hi")).contains("not on the People list");
    assertThat(post("/message/later", "to", "2200000321", "text", "hi", "when", "+1s")).contains("not on the People list");
    assertThat(sent).noneMatch(m -> m.startsWith("2200000321"));
  }

  @Test
  void theOwnerCanMessageAContact() throws Exception {
    assertThat(post("/message/send", "channel", "WhatsApp", "to", "+220 000 0777", "text", "running late")).isEqualTo("sent");
    assertThat(sent).contains("2200000777|running late");
    assertThat(memory.search("running late", 5)).isNotEmpty();
    assertThat(post("/message/send", "channel", "fax", "to", "2200000777", "text", "hi")).startsWith("not sent");
  }

  @Test
  void nobodyIsAddedFromAChat() throws Exception {
    assertThat(post("/memory/fact", "key", "contact:whatsapp:2200000888", "value", "x")).startsWith("not saved");
    assertThat(access.admit("whatsapp", "2200000888", "Gran", "hi")).isEmpty();
  }

  @Test
  void stopPausesSendingUntilStart() throws Exception {
    agent.submit(owner("stop"), "stop-1");
    assertThat(post("/message/send", "channel", "whatsapp", "to", "2200000777", "text", "hi")).contains("paused");
    agent.submit(owner("start"), "start-1");
    assertThat(post("/message/send", "channel", "whatsapp", "to", "2200000777", "text", "hi")).isEqualTo("sent");
  }

  @Test
  void aNumberWithoutCountryCodeIsRefused() throws Exception {
    assertThat(post("/message/send", "channel", "whatsapp", "to", "7001234", "text", "hi")).contains("country code");
    assertThat(post("/message/later", "to", "7001234", "text", "hi", "when", "+1h")).startsWith("not scheduled");
  }

  @Test
  void aLaterMessageGoesOutByItselfAndShowsInTheChatList() throws Exception {
    assertThat(post("/message/later", "to", "2200000666", "text", "happy day", "when", "+1s")).startsWith("scheduled");
    for (int i = 0; i < 150 && sent.stream().noneMatch(t -> t.equals("2200000666|happy day")); i++) Thread.sleep(100);
    assertThat(sent).contains("2200000666|happy day");
    assertThat(get("/memory/chats?days=1")).contains("+2200000666");
  }

  @Test
  void theOwnerHearsWhatContactsSaidSinceTheirLastMessage() {
    agent.ask(owner("hello"));
    memory.log("whatsapp", "2201", "Fatou", "guest", "in", "papaya delivery is here");
    assertThat(agent.ask(owner("anything new?"))).contains("Fatou").contains("papaya");
    assertThat(agent.ask(owner("and now?"))).doesNotContain("papaya"); // each contact message is told once
  }

  @Test
  void newStartsAFreshSessionButKeepsMemory() {
    agent.ask(owner("remember mango"));
    assertThat(memory.sessionId("owner")).isPresent();
    assertThat(agent.ask(owner("/new"))).contains("Fresh session");
    assertThat(memory.sessionId("owner")).isEmpty();
    assertThat(memory.search("mango", 5)).isNotEmpty();
  }

  @Test
  void aCrashedProcessComesBackOnTheSameSession() throws Exception {
    agent.ask(owner("warm up"));
    assertThat(agent.ask(owner("DIE once"))).contains("echo:");
    List<String> starts = Files.readAllLines(DIR.resolve("work/starts.log"));
    assertThat(starts.get(starts.size() - 1)).isEqualTo("--resume fake-session");
  }

  @Test
  void turnsOfOneChatRunInTheOrderTheyArrived() throws Exception {
    for (int i = 1; i <= 5; i++) agent.submit(owner("order " + i), "order-test-" + i);
    // messages that had to wait are answered together, so look for each one in the replies, in order
    var numbers = java.util.regex.Pattern.compile("order (\\d)");
    java.util.function.Supplier<List<String>> read = () -> sent.stream().flatMap(t -> numbers.matcher(t).results()).map(m -> m.group(1)).toList();
    for (int i = 0; i < 100 && read.get().size() < 5; i++) Thread.sleep(100);
    assertThat(read.get()).containsExactly("1", "2", "3", "4", "5");
    assertThat(sent.stream().filter(t -> t.contains("I will answer this right after")).count()).isLessThanOrEqualTo(2);
  }

  @Test
  void onlyMaxLiveClaudeProcessesStayRunning() {
    agent.ask(owner("hi"));
    agent.ask(new Inbound("telegram", "901", "901", "Ama", false, "hi"));
    agent.ask(new Inbound("telegram", "902", "902", "Kojo", false, "hi"));
    assertThat(claude.running()).isLessThanOrEqualTo(2);
  }

  @Test
  void theOwnerCanAskAboutOnePersonsChat() throws Exception {
    memory.log("whatsapp", "2209000001@s.whatsapp.net", "Barbie", "guest", "in", "can we meet at the lychee bar");
    memory.log("whatsapp", "2209000001", "anditu", "reply", "out", "he is at work until five");
    memory.log("whatsapp", "2209000002@s.whatsapp.net", "Barbie Jallow", "guest", "in", "send the durian price");
    memory.log("telegram", "555", "Boss", "owner", "in", "a private rambutan plan");
    assertThat(post("/memory/chat", "who", "+220 900 0001")).contains("lychee", "until five").doesNotContain("durian", "rambutan");
    assertThat(post("/memory/chat", "who", "jallow")).contains("durian").doesNotContain("lychee");
    assertThat(post("/memory/chat", "who", "barbie")).contains("more than one", "+2209000001", "+2209000002").doesNotContain("lychee");
    assertThat(post("/memory/chat", "who", "Nobody")).contains("no chat");
    assertThat(gm.anditu.safety.Rules.isMemoryCall("curl -s -H \"X-Secret: $ANDITU_SECRET\" --data-urlencode \"who=Barbie\" \"$ANDITU_URL/memory/chat\"")).isTrue();
  }
}
