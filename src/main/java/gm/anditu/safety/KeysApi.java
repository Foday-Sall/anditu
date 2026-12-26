package gm.anditu.safety;

import gm.anditu.agent.Claude;
import java.util.Arrays;
import java.util.List;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** How Claude runs a command with a saved API key it never sees. */
@RestController
public class KeysApi {
  private final Secret secret;
  private final Vault vault;
  private final Hidden hidden;
  private final Approvals approvals;
  private final Claude claude;

  public KeysApi(Secret secret, Vault vault, Hidden hidden, Approvals approvals, Claude claude) {
    this.secret = secret;
    this.vault = vault;
    this.hidden = hidden;
    this.approvals = approvals;
    this.claude = claude;
  }

  @PostMapping("/keys/run")
  public String withKeys(@RequestHeader(value = "X-Secret", required = false) String sec,
      @RequestHeader(value = "X-Chat-Key", defaultValue = "owner") String chatKey, @RequestParam String use,
      @RequestParam String why, @RequestParam String command) {
    secret.check(sec);
    List<String> names = Arrays.stream(use.split(",")).filter(n -> !n.isBlank()).distinct().toList();
    List<String> saved = vault.names();
    if (names.isEmpty() || !saved.containsAll(names)) return "not run: saved keys are " + (saved.isEmpty() ? "none" : String.join(", ", saved));
    var banned = Rules.violation(command);
    if (banned.isPresent()) return "not run: " + banned.get();
    if (command.length() > 1500) return "not run: command too long to show the owner";
    // always show this command: it is about to be handed a key
    String words = why.replaceAll("\\p{Cf}", "").replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
    String question = Guard.redact(vault.hide("Use your key " + String.join(", ", names) + "\n"
        + (words.length() > 200 ? words.substring(0, 200) : words) + "\n\nIt will run:\n" + command), hidden.values());
    if (!approvals.ask(chatKey, question)) return "not run: the owner did not approve";
    return Guard.redact(vault.run(chatKey, names, command, claude.workDir(), Vault.RUN_SECONDS), hidden.values());
  }
}
