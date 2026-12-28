package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import gm.anditu.chat.Cli;
import gm.anditu.chat.Inbound;
import gm.anditu.memory.Memory;
import gm.anditu.safety.Approvals;
import gm.anditu.whatsapp.Whatsapp;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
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

/** Whole app on a random port with a fake `claude`: queue, memory, gate, webhook and timeout paths. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AppTest {
  static final Path DIR = tempDir();

  static Path tempDir() {
    try {
      return Files.createTempDirectory("anditu-test");
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("anditu.data-dir", DIR::toString);
    r.add("anditu.brain-dir", () -> DIR.resolve("brain").toString());
    r.add("anditu.claude-bin", () -> Path.of("src/test/resources/fake-claude.sh").toAbsolutePath().toString());
    r.add("anditu.turn-seconds", () -> "2");
    r.add("anditu.job-seconds", () -> "2");
    r.add("anditu.approval-seconds", () -> "1");
    r.add("anditu.yes-delay-millis", () -> "0");
    r.add("anditu.webhook-secret", () -> "hooksecret");
    r.add("anditu.owner-whatsapp", () -> "2200000001");
  }

  @Autowired TestRestTemplate rest;
  @Autowired Memory memory;
  @Autowired Approvals approvals;
  @Autowired gm.anditu.agent.Agent agent;
  @MockitoSpyBean Cli cli;
  @MockitoSpyBean Whatsapp whatsapp;

  private HttpHeaders headers() throws IOException {
    HttpHeaders h = new HttpHeaders();
    h.set("X-Secret", Files.readString(DIR.resolve("internal-secret")).strip());
    return h;
  }

  private String say(String text) throws IOException {
    return agent.ask(new Inbound("cli", "local", "owner", "owner", true, text));
  }

  private String search(String q) throws IOException {
    return rest.exchange("/memory/search?q={q}", HttpMethod.GET, new HttpEntity<>(headers()), String.class, q).getBody();
  }

  private String hook(String json) throws IOException {
    HttpHeaders h = headers();
    h.setContentType(MediaType.APPLICATION_JSON);
    h.set("X-Chat-Key", "owner");
    return rest.postForObject("/hook/pretool", new HttpEntity<>(json, h), String.class);
  }

  @Test
  void sayAnswersAndRemembers() throws Exception {
    assertThat(say("hello pineapple")).contains("echo:").contains("hello pineapple");
    assertThat(search("pineapple")).contains("[cli]");
  }

  @Test
  void nobodyInsideTheServerCanSpeakAsTheOwner() throws Exception {
    assertThat(rest.postForEntity("/internal/say", new HttpEntity<>("x", headers()), String.class).getStatusCode().value()).isEqualTo(404);
  }

  @Test
  void memoryIsSharedAcrossChannels() throws Exception {
    memory.log("telegram", "1", "Boss", "owner", "in", "mango on telegram");
    memory.log("whatsapp", "2", "Boss", "owner", "in", "mango on whatsapp");
    assertThat(search("mango")).contains("[telegram]").contains("[whatsapp]");
  }

  @Test
  void aHungTurnIsKilledAndTheNextOneWorks() throws Exception {
    assertThat(say("HANG now")).contains("timed out");
    assertThat(say("hello again")).contains("echo:");
  }

  @Test
  void gateDeniesBannedCommandsAndAllowsMemoryCalls() throws Exception {
    assertThat(hook("{\"tool_name\":\"Bash\",\"tool_input\":{\"command\":\"pkill anditu\"}}")).contains("\"deny\"").contains("not allowed");
    String memoryCall = "curl -s -H \\\"X-Secret: $ANDITU_SECRET\\\" \\\"$ANDITU_URL/memory/search?q=x\\\"";
    assertThat(hook("{\"tool_name\":\"Bash\",\"tool_input\":{\"command\":\"" + memoryCall + "\"}}")).contains("\"allow\"");
  }

  @Test
  void gateDeniesWhenTheOwnerDoesNotAnswer() throws Exception {
    say("hi"); // gives the gate a chat to ask on
    assertThat(hook("{\"tool_name\":\"Bash\",\"tool_input\":{\"command\":\"rm -rf /tmp/x\"}}")).contains("\"deny\"");
  }

  @Test
  void ownerYesApproves() throws Exception {
    Inbound owner = new Inbound("cli", "local", "owner", "owner", true, "");
    approvals.begin("owner", owner);
    CompletableFuture<Boolean> asked = CompletableFuture.supplyAsync(() -> approvals.ask("owner", "Bash: ls"));
    var question = org.mockito.ArgumentCaptor.forClass(String.class);
    verify(cli, timeout(900).atLeastOnce()).send(any(), question.capture());
    // phone keyboards add capitals and dots
    assertThat(approvals.answer(new Inbound("cli", "local", "owner", "owner", true, "Yes."))).isTrue();
    assertThat(asked.get(3, TimeUnit.SECONDS)).isTrue();
  }

  @Test
  void webhookRejectsBadSignature() throws Exception {
    HttpHeaders h = new HttpHeaders();
    h.setContentType(MediaType.APPLICATION_JSON);
    h.set("X-Hub-Signature-256", "sha256=00");
    assertThat(rest.postForEntity("/webhook/whatsapp", new HttpEntity<>("{}", h), String.class).getStatusCode().value()).isEqualTo(401);
  }

  @Test
  void webhookMessageIsHandledOnceEvenWhenDeliveredTwice() throws Exception {
    String body = "{\"event\":\"message\",\"payload\":{\"id\":\"M1\",\"from\":\"2200000001@s.whatsapp.net\","
        + "\"chat_id\":\"2200000001@s.whatsapp.net\",\"from_name\":\"Boss\",\"body\":\"remember kiwi\",\"is_from_me\":false}}";
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec("hooksecret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    HttpHeaders h = new HttpHeaders();
    h.setContentType(MediaType.APPLICATION_JSON);
    h.set("X-Hub-Signature-256", "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8))));
    for (int i = 0; i < 2; i++) {
      assertThat(rest.postForEntity("/webhook/whatsapp", new HttpEntity<>(body, h), String.class).getBody()).isEqualTo("ok");
    }
    String found = "";
    for (int i = 0; i < 50 && !found.contains("echo:"); i++) {
      Thread.sleep(100);
      found = search("kiwi");
    }
    assertThat(found.lines().filter(l -> l.contains("] Boss:")).count()).isEqualTo(1);
    org.mockito.Mockito.verify(whatsapp, org.mockito.Mockito.timeout(2000).atLeastOnce()).read("2200000001@s.whatsapp.net", "M1");
  }
}
