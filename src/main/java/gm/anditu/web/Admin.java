package gm.anditu.web;

import java.util.stream.Stream;
import gm.anditu.chat.Inbound;
import gm.anditu.people.Contacts;
import gm.anditu.whatsapp.Watch;
import gm.anditu.Settings;
import gm.anditu.agent.Claude;
import gm.anditu.memory.Memory;
import gm.anditu.memory.Store;
import gm.anditu.people.Access;
import gm.anditu.people.Identity;
import gm.anditu.safety.Vault;
import gm.anditu.tasks.Tasks;
import gm.anditu.telegram.Telegram;
import gm.anditu.util.Web;
import gm.anditu.whatsapp.Whatsapp;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** What the dashboard shows and saves. DashboardLock decides who gets here. */
@RestController
@RequestMapping("/admin/api")
public class Admin {
  private static final Pattern BOT_TOKEN = Pattern.compile("\\d+:[A-Za-z0-9_-]{30,}");
  private final Settings s;
  private final Store store;
  private final Access access;
  private final Memory memory;
  private final Claude claude;
  private final Telegram telegram;
  private final Whatsapp whatsapp;
  private final Tasks tasks;
  private final Vault vault;

  public Admin(Settings s, Store store, Access access, Memory memory, Claude claude, Telegram telegram, Whatsapp whatsapp, Tasks tasks, Vault vault) {
    this.vault = vault;
    this.s = s;
    this.store = store;
    this.access = access;
    this.memory = memory;
    this.claude = claude;
    this.telegram = telegram;
    this.whatsapp = whatsapp;
    this.tasks = tasks;
  }

  @GetMapping("/state")
  public Map<String, Object> state() {
    var saved = memory.contacts(); // one query, not two more for each person
    List<Map<String, String>> people = new ArrayList<>(saved.entrySet().stream().filter(e -> e.getKey().startsWith("contact:whatsapp:")).map(e -> {
      String[] key = e.getKey().split(":", 3);
      return Map.of("number", key[2], "note", e.getValue(),
          "gender", saved.getOrDefault(Access.genderKey(key[1], key[2]), ""),
          "mode", saved.getOrDefault(Access.modeKey(key[1], key[2]), ""));
    }).toList());
    access.fixedGuests().stream().filter(id -> people.stream().noneMatch(p -> p.get("number").equals(id)))
        .forEach(id -> people.add(Map.of("number", id, "note", "Allowed in the .env file on your server.", "gender", "", "mode", "")));
    var state = new java.util.HashMap<String, Object>(Map.of("owners", Map.of("whatsapp", access.owners("whatsapp"), "telegram", access.owners("telegram")),
        "people", people, "style", read("STYLE.md"), "about", read("USER.md"),
        "bot", store.get("telegram.bot"), "telegram", !telegram.token().isBlank(),
        "whatsapp", whatsapp.linked(), "voice", !s.transcribe().isBlank()));
    state.put("keys", vault.names());
    state.put("telegramProblem", telegram.problem());
    return state;
  }

  @GetMapping("/activity")
  public Map<String, Object> activity() {
    return Map.of("days", memory.perDay(), "chats", memory.lastChats(), "tasks", Stream.concat(tasks.pending().stream(), tasks.failures(System.currentTimeMillis()).stream()).map(this::shown).toList());
  }

  private Map<String, Object> shown(Tasks.Task t) {
    boolean message = "send".equals(t.channel());
    String name = message ? Contacts.shortName(memory.who(t.chatId()).getOrDefault(t.chatId(), "")) : "";
    return Map.of("id", t.id(), "runAt", t.runAt(), "repeats", t.repeatMs() != null, "to", !message ? "" : name.isBlank() ? "+" + t.chatId() : name,
        "text", message ? t.prompt() : Tasks.reminder(t.prompt()).map(w -> "Reminder: " + w).orElse(Inbound.bare(t.prompt())), "problem", t.problem(), "failed", t.failed());
  }

  @PostMapping("/task/cancel")
  public void cancelTask(@RequestBody JsonNode body) {
    if (!tasks.cancel(body.path("id").asLong())) throw new IllegalArgumentException("That one is already done.");
  }

  @PostMapping("/telegram")
  public Map<String, String> telegramToken(@RequestBody JsonNode body) throws IOException {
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

  @PostMapping("/telegram/remove")
  public void removeTelegram() {
    if (!telegram.removable()) throw new IllegalArgumentException("This bot is set in the .env file on your server. Remove it there.");
    store.set("telegram.token", "");
    store.set("telegram.bot", "");
  }

  @PostMapping("/whatsapp/remove")
  public void removeWhatsapp() {
    try {
      whatsapp.unlink();
      store.set(Watch.KEY, ""); // the owner did this, so it is no news
    } catch (RuntimeException e) {
      throw new IllegalArgumentException("The WhatsApp bridge did not answer, so nothing changed.");
    }
  }

  @PostMapping("/whatsapp/code")
  public Map<String, String> whatsappCode(@RequestBody JsonNode body) {
    String phone = Access.clean(body.path("phone").asText());
    if (phone.length() < 8 || phone.length() > 15) throw new IllegalArgumentException("Type the number with its country code.");
    try {
      return Map.of("code", whatsapp.pairCode(phone));
    } catch (UncheckedIOException e) {
      throw new IllegalArgumentException("The WhatsApp bridge did not answer. Is it running? (docker compose up -d)");
    } catch (RuntimeException e) {
      String why = String.valueOf(e.getMessage()).contains("ALREADY_LOGGED_IN") ? "WhatsApp is already linked." : "WhatsApp gave no code. Check the number, wait a minute and try again.";
      throw new IllegalArgumentException(why);
    }
  }

  @PostMapping("/key")
  public void saveKey(@RequestBody JsonNode body) {
    vault.put(body.path("name").asText().strip(), body.path("value").asText().strip());
    claude.restartIdle();
  }

  @PostMapping("/key/remove")
  public void removeKey(@RequestBody JsonNode body) {
    vault.remove(body.path("name").asText());
    claude.restartIdle();
  }

  @PostMapping("/pair-code")
  public Map<String, String> pairCode() {
    return Map.of("code", access.newPairCode());
  }

  @PostMapping("/invite-code")
  public Map<String, String> inviteCode() {
    return Map.of("code", access.newInviteCode());
  }

  @PostMapping("/owner")
  public void addOwner(@RequestBody JsonNode body) {
    String app = app(body);
    String id = Access.clean(body.path("number").asText());
    if (id.length() < (app.equals("whatsapp") ? 8 : 5) || id.length() > 15) throw new IllegalArgumentException("Type the number with its country code.");
    if (!access.addOwner(app, id)) throw new IllegalArgumentException("There are already two admins here. Remove one first.");
  }

  @PostMapping("/owner/remove")
  public void removeOwner(@RequestBody JsonNode body) {
    String app = app(body), id = Access.clean(body.path("number").asText());
    if (access.isFixedOwner(app, id)) throw new IllegalArgumentException("This admin is set in the .env file on your server. Remove it there.");
    store.list("owner." + app).stream().filter(saved -> Access.clean(saved).equals(id)).forEach(saved -> store.remove("owner." + app, saved));
  }

  @PostMapping("/person")
  public void savePerson(@RequestBody JsonNode body) {
    String note = body.path("note").asText().strip();
    if (note.length() > 3000) throw new IllegalArgumentException("Keep the instructions under 3000 characters.");
    String mode = body.path("mode").asText();
    if (!mode.isEmpty() && !mode.equals(Identity.ASSISTANT) && !mode.equals(Identity.ME)) throw new IllegalArgumentException("Choose your assistant or you.");
    String gender = body.path("gender").asText();
    if (!gender.isEmpty() && !gender.equals("male") && !gender.equals("female")) throw new IllegalArgumentException("Pick male or female.");
    write(body, note.isEmpty() ? Access.DEFAULT_NOTE : note, gender, mode);
  }

  @PostMapping("/person/remove")
  public void removePerson(@RequestBody JsonNode body) {
    if (access.fixedGuests().contains(Access.clean(body.path("number").asText()))) throw new IllegalArgumentException("This person is set in the .env file on your server. Remove them there.");
    write(body, "", "", "");
  }

  @PostMapping("/prompt")
  public void prompt(@RequestBody JsonNode body) throws IOException {
    String style = body.path("style").asText();
    String about = body.path("about").asText();
    if (style.length() > 4000 || about.length() > 4000) throw new IllegalArgumentException("Keep each box under 4000 characters.");
    Path dir = Files.createDirectories(Path.of(s.brainDir()));
    Files.writeString(dir.resolve("STYLE.md"), style);
    Files.writeString(dir.resolve("USER.md"), about);
    claude.restartIdle();
  }

  private void write(JsonNode body, String note, String gender, String mode) {
    String app = "whatsapp";
    String id = Access.clean(body.path("number").asText());
    if (!Access.isFullNumber(id)) throw new IllegalArgumentException("Type the number with its country code.");
    memory.setFact(Access.genderKey(app, id), gender);
    memory.setFact(Access.noteKey(app, id), note);
    memory.setFact(Access.modeKey(app, id), mode);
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
