package gm.anditu;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** The dashboard's API. Whoever gets in controls the agent: loopback only (SSH tunnel or HTTPS proxy) plus a password. */
@RestController
@RequestMapping("/admin/api")
class Admin {
  private static final Pattern BOT_TOKEN = Pattern.compile("\\d+:[A-Za-z0-9_-]{30,}");
  private static final String DEFAULT_NOTE = "Reply politely and briefly. Say the owner will get back to them.";
  private final Settings s;
  private final Store store;
  private final Access access;
  private final Memory memory;
  private final Claude claude;
  private final Telegram telegram;
  private final Whatsapp whatsapp;
  private final Tasks tasks;
  private int failures;
  private long lockedUntil;

  Admin(Settings s, Store store, Access access, Memory memory, Claude claude, Telegram telegram, Whatsapp whatsapp, Tasks tasks) {
    this.s = s;
    this.store = store;
    this.access = access;
    this.memory = memory;
    this.claude = claude;
    this.telegram = telegram;
    this.whatsapp = whatsapp;
    this.tasks = tasks;
  }

  @ModelAttribute
  synchronized void guard(HttpServletRequest req, @RequestHeader(value = "X-Admin-Password", defaultValue = "") String got)
      throws IOException {
    if (!InetAddress.getByName(req.getRemoteAddr()).isLoopbackAddress() || s.adminPassword().length() < 8) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
    if (System.currentTimeMillis() < lockedUntil) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
    if (MessageDigest.isEqual(got.getBytes(StandardCharsets.UTF_8), s.adminPassword().getBytes(StandardCharsets.UTF_8))) {
      failures = 0;
      return;
    }
    if (++failures >= 10) {
      failures = 0;
      lockedUntil = System.currentTimeMillis() + 300_000;
    }
    throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
  }

  @ExceptionHandler(IllegalArgumentException.class)
  ResponseEntity<Map<String, String>> bad(IllegalArgumentException e) {
    return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
  }

  @GetMapping("/state")
  Map<String, Object> state() {
    List<Map<String, String>> people = new ArrayList<>(memory.contacts().entrySet().stream().filter(e -> e.getKey().startsWith("contact:whatsapp:")).map(e -> {
      String[] key = e.getKey().split(":", 3);
      return Map.of("number", key[2], "note", e.getValue(),
          "gender", memory.fact(Access.genderKey(key[1], key[2])));
    }).toList());
    // people allowed in .env can text too, so the list must not hide them
    access.fixedGuests().stream().filter(id -> people.stream().noneMatch(p -> p.get("number").equals(id)))
        .forEach(id -> people.add(Map.of("number", id, "note", "Allowed in the .env file on your server.", "gender", "")));
    return Map.of("owners", Map.of("whatsapp", access.owners("whatsapp"), "telegram", access.owners("telegram")),
        "people", people, "style", read("STYLE.md"), "about", read("USER.md"),
        "bot", store.get("telegram.bot"), "telegram", !telegram.token().isBlank(),
        "whatsapp", whatsapp.linked(), "voice", !s.transcribe().isBlank());
  }

  @GetMapping("/activity")
  Map<String, Object> activity() {
    return Map.of("days", memory.perDay(), "chats", memory.lastChats(), "tasks", tasks.pending());
  }

  @PostMapping("/telegram")
  Map<String, String> telegramToken(@RequestBody JsonNode body) throws IOException {
    String token = body.path("token").asText().strip();
    if (!BOT_TOKEN.matcher(token).matches()) throw new IllegalArgumentException("That is not a bot token from @BotFather.");
    String bot;
    try {
      bot = Web.JSON.readTree(Web.get("https://api.telegram.org/bot" + token + "/getMe", 15)).path("result").path("username").asText();
    } catch (RuntimeException e) {
      throw new IllegalArgumentException("Telegram did not accept that token.");
    }
    store.set("telegram.token", token);
    store.set("telegram.bot", bot);
    return Map.of("bot", bot);
  }

  @PostMapping("/whatsapp/code")
  Map<String, String> whatsappCode(@RequestBody JsonNode body) {
    String phone = Access.clean(body.path("phone").asText());
    if (phone.length() < 8 || phone.length() > 15) throw new IllegalArgumentException("Type the number with its country code.");
    try {
      return Map.of("code", whatsapp.pairCode(phone));
    } catch (UncheckedIOException e) {
      throw new IllegalArgumentException("The WhatsApp bridge did not answer. Is it running? (docker compose up -d)");
    } catch (RuntimeException e) {
      // GOWA answered but refused
      String why = String.valueOf(e.getMessage()).contains("ALREADY_LOGGED_IN") ? "WhatsApp is already linked." : "WhatsApp gave no code. Check the number, wait a minute and try again.";
      throw new IllegalArgumentException(why);
    }
  }

  @PostMapping("/pair-code")
  Map<String, String> pairCode() {
    return Map.of("code", access.newPairCode());
  }

  @PostMapping("/owner")
  void addOwner(@RequestBody JsonNode body) {
    String app = app(body);
    String id = Access.clean(body.path("number").asText());
    if (id.length() < (app.equals("whatsapp") ? 8 : 5) || id.length() > 15) throw new IllegalArgumentException("Type the number with its country code.");
    if (!access.addOwner(app, id)) throw new IllegalArgumentException("There are already two admins here. Remove one first.");
  }

  @PostMapping("/owner/remove")
  void removeOwner(@RequestBody JsonNode body) {
    String app = app(body), id = Access.clean(body.path("number").asText());
    if (access.isFixedOwner(app, id)) throw new IllegalArgumentException("This admin is set in the .env file on your server. Remove it there.");
    store.remove("owner." + app, id);
  }

  @PostMapping("/person")
  void savePerson(@RequestBody JsonNode body) {
    String note = body.path("note").asText().strip();
    if (note.length() > 500) throw new IllegalArgumentException("Keep the instructions under 500 characters.");
    String gender = body.path("gender").asText();
    if (!gender.isEmpty() && !gender.equals("male") && !gender.equals("female")) throw new IllegalArgumentException("Pick male or female.");
    write(body, note.isEmpty() ? DEFAULT_NOTE : note, gender);
  }

  @PostMapping("/person/remove")
  void removePerson(@RequestBody JsonNode body) {
    if (access.fixedGuests().contains(Access.clean(body.path("number").asText()))) throw new IllegalArgumentException("This person is set in the .env file on your server. Remove them there.");
    write(body, "", "");
  }

  @PostMapping("/prompt")
  void prompt(@RequestBody JsonNode body) throws IOException {
    String style = body.path("style").asText();
    String about = body.path("about").asText();
    if (style.length() > 4000 || about.length() > 4000) throw new IllegalArgumentException("Keep each box under 4000 characters.");
    Path dir = Files.createDirectories(Path.of(s.brainDir()));
    Files.writeString(dir.resolve("STYLE.md"), style);
    Files.writeString(dir.resolve("USER.md"), about);
    claude.restartIdle();
  }

  private void write(JsonNode body, String note, String gender) {
    String app = "whatsapp"; // the allow list is for WhatsApp; Telegram is only for the owner
    String id = Access.clean(body.path("number").asText());
    if (!Access.isFullNumber(id)) throw new IllegalArgumentException("Type the number with its country code.");
    memory.setFact(Access.genderKey(app, id), gender);
    memory.setFact(Access.noteKey(app, id), note);
    claude.restartContact(app + ":" + id);
  }

  private static String app(JsonNode body) {
    String app = body.path("channel").asText();
    if (!app.equals("whatsapp") && !app.equals("telegram")) throw new IllegalArgumentException("Pick WhatsApp or Telegram.");
    return app;
  }

  private String read(String name) {
    try {
      return Files.readString(Path.of(s.brainDir(), name));
    } catch (IOException e) {
      return "";
    }
  }
}
