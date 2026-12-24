package gm.anditu;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/** Hard rules the owner's "yes" cannot override, plus the file list that gets an extra warning. */
public final class Rules {
  private record Rule(Pattern re, String why) {}

  private static final int I = Pattern.CASE_INSENSITIVE;
  private static final List<Rule> RULES = List.of(
      new Rule(Pattern.compile("claude\\s+plugin\\s+(install|enable)\\b[^|;&]*(telegram|whatsapp|gowa)", I),
          "channel plugins are banned: Anditu owns the channels"),
      new Rule(Pattern.compile("(systemctl\\s+(--user\\s+)?(stop|kill|restart|disable)\\s+[^|;&]*anditu|(?:pkill|kill)[^|;&]*anditu)", I),
          "stopping the Anditu service from a chat is not allowed"),
      new Rule(Pattern.compile("ANDITU_CONFIRM=0|\\bunset\\s+ANDITU_CONFIRM\\b", I),
          "bypassing the confirmation gate is not allowed"),
      new Rule(Pattern.compile("(?:^|[;&|\\s])(?:env\\s+)?claude\\b[^;&|]*--(?:dangerously-skip-permissions|allowedTools)", I),
          "nested Claude processes cannot be launched from a chat session"),
      new Rule(Pattern.compile("\\b(cat|head|tail|less|more|strings|xxd|od|cp|base64)\\b[^|;&]*internal-secret", I),
          "the internal secret must never be read"),
      new Rule(Pattern.compile("/admin/api|anditu\\.db|dashboard/\\.env|ANDITU_ADMIN_PASSWORD", I),
          "people are added on the web dashboard only"));

  private static final Set<String> PROTECTED = Set.of(".env", "internal-secret", "pretool.sh", "claude-settings.json", "application.properties");

  /**
   * The command shapes the agent may run without asking: its own memory and task API, no shell tricks inside the
   * quotes. /message/send is left out on purpose, so every message to a contact asks the owner first.
   */
  private static final Pattern MEMORY_CALL = Pattern.compile(
      "curl -s -H \"X-Secret: \\$ANDITU_SECRET\" (?:--data-urlencode \"(?:q|key|value|id|limit|days)=[^\"$`\\\\]*\" )*"
          + "\"\\$ANDITU_URL/(?:memory/(?:search|fact|chats)|tasks(?:/cancel)?)(?:\\?[^\"$`\\\\]*)?\"");

  private Rules() {}

  public static Optional<String> violation(String command) {
    if (command == null) return Optional.empty();
    // quotes and escapes are stripped first so pk''ill style tricks still match
    String c = command.substring(0, Math.min(command.length(), 2000))
        .replaceAll("\\\\([\\\\'\"$`])", "$1").replaceAll("['\"`]", "");
    return RULES.stream().filter(r -> r.re().matcher(c).find()).map(Rule::why).findFirst();
  }

  public static boolean isMemoryCall(String command) {
    return command != null && MEMORY_CALL.matcher(command.strip()).matches();
  }

  /** Compares the name of the lexical path and of the real path, so symlinks and ../ cannot hide it. */
  public static boolean isProtected(String file) {
    if (file == null || file.isBlank()) return false;
    try {
      Path p = Path.of(file).toAbsolutePath().normalize();
      if (PROTECTED.contains(String.valueOf(p.getFileName()))) return true;
      return PROTECTED.contains(String.valueOf(p.toRealPath().getFileName()));
    } catch (InvalidPathException e) {
      return true;
    } catch (IOException e) {
      return false;
    }
  }
}
