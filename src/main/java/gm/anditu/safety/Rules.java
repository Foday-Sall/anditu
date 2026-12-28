package gm.anditu.safety;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/** Commands that are always refused, and files that are never changed or sent. */
public final class Rules {
  private record Rule(Pattern re, String why) {}

  private static final int I = Pattern.CASE_INSENSITIVE;
  private static final List<Rule> RULES = List.of(
      new Rule(Pattern.compile("claude\\s+plugin\\s+(install|enable)\\b[^|;&]*(telegram|whatsapp|gowa)", I),
          "channel plugins are banned: Anditu owns the channels"),
      new Rule(Pattern.compile("systemctl\\s[^|;&]*\\b(?:stop|kill|restart|disable|mask)\\s[^|;&]*anditu|\\bservice\\s+anditu\\S*\\s+(?:stop|restart)|(?<![\\w-])(?:pkill|killall|kill)\\s[^|;&]*anditu", I),
          "stopping the Anditu service from a chat is not allowed"),
      new Rule(Pattern.compile("ANDITU_CONFIRM=0|\\bunset\\s+ANDITU_CONFIRM\\b", I),
          "bypassing the confirmation gate is not allowed"),
      new Rule(Pattern.compile("(?:^|[;&|\\s])(?:env\\s+)?claude\\b[^;&|]*--(?:dangerously-skip-permissions|allowedTools)", I),
          "nested Claude processes cannot be launched from a chat session"),
      new Rule(Pattern.compile("internal-secret|\\binternal[\\w-]*[*?\\[]", I),
          "the internal secret must never be read"),
      new Rule(Pattern.compile("pretool\\.sh|claude-settings\\.json", I),
          "the files that ask the owner first may not be touched"),
      new Rule(Pattern.compile("logins\\.key|sign-ins\\b|login-\\d+\\.json", I),
          "saved logins are only used by asking Anditu to sign in"),
      new Rule(Pattern.compile("(?:localhost|127\\.0\\.0\\.1|0\\.0\\.0\\.0):3011\\b|ANDITU_GOWA|(?:docker|compose)\\s[^|;&]*\\bexec\\b[^|;&]*gowa", I),
          "WhatsApp is only used through Anditu"),
      new Rule(Pattern.compile("/admin/api|anditu\\.db|dashboard/\\.env|ANDITU_ADMIN_PASSWORD", I),
          "people are added on the web dashboard only"));

  // the owner sees these word for word, not only Claude's sentence about them
  private static final Pattern RISKY = Pattern.compile("(?<![\\w-])(?:sudo|su|rm|rmdir|unlink|shred|dd|mkfs\\S*|truncate|chmod|chown|kill|pkill|killall|reboot|shutdown|poweroff"
      + "|crontab|iptables|nft|ufw|userdel|useradd|usermod|passwd|eval|xargs|ssh|scp|rsync)(?![\\w-])"
      + "|\\|\\s*(?:\\S*/)?(?:ba|z|da)?sh\\b|(?<![\\w-])(?:ba|z|da)?sh\\s+-\\w*c|(?:python\\d?|perl|ruby)\\S*\\s+-(?:c|e)\\b|node\\s+(?:-e|--eval)|base64\\s+(?:-d|--decode)"
      + "|\\|\\s*(?:\\S*/)?(?:python[\\d.]*|perl|ruby|node|php)\\b|(?<![\\w-])mv\\s|curl\\s[^|;&]*(?:-X\\s*|--request[ =])[\"']?DELETE|\\bmigrate\\s+reset"
      + "|(?<![>&\\d-])>(?![>&]|\\s*/dev/null)" // writes over a file; >> and 2>&1 do not
      + "|-delete\\b|-exec\\b|git\\s[^|;&]*(?:push|reset|clean)|docker\\s[^|;&]*(?:rm|down|prune|stop|kill)|systemctl\\s[^|;&]*(?:stop|disable|mask|restart)"
      + "|\\b(?:drop|truncate)\\s+(?:table|database)|\\bdelete\\s+from\\b|authorized_keys|ANDITU_(?:SECRET|URL)", I);

  private static final Set<String> PROTECTED = Set.of(".env", "internal-secret", "logins.key", "pretool.sh", "claude-settings.json", ".claude.json", "authorized_keys");
  // Claude Code's own settings, and the ones Anditu would read from its folder: a change there could switch off the questions
  private static final Pattern SETTINGS = Pattern.compile(".*/\\.claude/settings[^/]*\\.json|" + Pattern.quote(Path.of("").toAbsolutePath().toString()) + "/(?:config/)?application[^/]*");

  // allowed without asking. /message/send is left out: every message to a contact is asked
  private static final Pattern MEMORY_CALL = Pattern.compile(
      "curl -s -H \"X-Secret: \\$ANDITU_SECRET\" (?:--data-urlencode \"(?:q|key|value|id|limit|days|who)=[^\"$`\\\\]*\" )*"
          + "\"\\$ANDITU_URL/(?:memory/(?:search|first|fact|chats|chat)|tasks(?:/cancel)?)(?:\\?[^\"$`\\\\]*)?\"");

  // several in a row, with a plain "echo ---" between, and their output cut short or sorted: none of it names a file
  private static final String PIPE = "(?:\\s*\\|\\s*(?:head|tail|sort)(?: -(?:r|n ?\\d+|c ?\\d+|\\d+))?)*";
  private static final String PART = "(?:(?:" + MEMORY_CALL.pattern() + "|echo(?: (?:\"[^\"$`\\\\]*\"|'[^']*'|[-=]+))?)" + PIPE + ")";
  private static final Pattern MEMORY_CALLS = Pattern.compile(PART + "(?:\\s*(?:;|&&|\\n)\\s*" + PART + ")*");

  // this shape is allowed without asking, so nothing in it may be expanded by the shell
  private static final Pattern KEY_CALL = Pattern.compile(
      "curl -s -H \"X-Secret: \\$ANDITU_SECRET\" -H \"X-Chat-Key: \\$ANDITU_CHAT_KEY\" --data-urlencode \"use=[A-Z0-9_,]+\" "
          + "--data-urlencode \"why=[^\"$`\\\\]*\" --data-urlencode 'command=[^']*' \"\\$ANDITU_URL/keys/run\"");

  // Anditu asks the owner itself, then signs in
  private static final Pattern LOGIN_CALL = Pattern.compile(
      "curl -s -H \"X-Secret: \\$ANDITU_SECRET\" -H \"X-Chat-Key: \\$ANDITU_CHAT_KEY\" --data-urlencode 'name=[^']*' (?:(?:--data-urlencode 'page=[^']*' )?\"\\$ANDITU_URL/logins/read\"|\"\\$ANDITU_URL/logins/open\")");

  // saving what it learned: single quotes, so nothing in it is expanded by the shell
  private static final Pattern SELF_CALL = Pattern.compile(
      "curl -s -H \"X-Secret: \\$ANDITU_SECRET\" (?:--data-urlencode '(?:file|action|text|old|new|name|when|steps)=[^']*' )+"
          + "\"\\$ANDITU_URL/self/(?:note|skill|show)\"");

  private static final int PIECE = 2000; // a longer command is always shown word for word
  private static final int LONGEST = 20_000;

  private Rules() {}

  public static boolean isSelfCall(String command) {
    return command != null && SELF_CALL.matcher(command.strip()).matches();
  }

  public static boolean isKeyCall(String command) {
    return command != null && KEY_CALL.matcher(command.strip()).matches();
  }

  public static boolean isLoginCall(String command) {
    return command != null && LOGIN_CALL.matcher(command.strip()).matches();
  }

  public static Optional<String> violation(String command) {
    if (command == null) return Optional.empty();
    if (command.length() > LONGEST) return Optional.of("this command is too long to check: write a script file first, then run it");
    String c = bare(command);
    // in overlapping pieces: all of a long command is checked, and no pattern gets slow on it
    for (int from = 0; ; from += PIECE / 2) {
      String piece = c.substring(from, Math.min(c.length(), from + PIECE));
      var why = RULES.stream().filter(r -> r.re().matcher(piece).find()).map(Rule::why).findFirst();
      if (why.isPresent() || from + PIECE >= c.length()) return why;
    }
  }

  // quotes are stripped first, so pk''ill style tricks still match
  private static String bare(String command) {
    return command.replaceAll("\\\\([\\\\'\"$`])", "$1").replaceAll("['\"`]", "").replaceAll("[ \\t]+", " ");
  }

  private static final Pattern DELETES = Pattern.compile("(?i)\\b(rm|rmdir|unlink|shred|truncate|mkfs|wipefs|dd|delete|destroy|drop|purge|wipe|prune|remove|uninstall)\\b|git\\s+(reset\\s+--hard|clean)\\b");

  /** Whether what is about to be done looks like it deletes something. The words inside a file being written do not count. */
  public static boolean deletes(String... said) {
    for (String s : said) {
      if (s == null || s.startsWith("Write: ") || s.startsWith("Edit: ") || s.startsWith("NotebookEdit: ")) continue;
      if (DELETES.matcher(bare(s).replace("--rm", "")).find()) return true;
    }
    return false;
  }

  /** Memory calls that change something, unlike searching and reading. */
  public static boolean saves(String command) {
    return command.contains("/self/note\"") || command.contains("/self/skill\"") || command.contains("/memory/fact\"") || command.contains("/tasks/cancel\"");
  }

  public static boolean isRisky(String command) {
    return command.length() > PIECE || RISKY.matcher(command).find() || RISKY.matcher(bare(command)).find();
  }

  public static boolean isMemoryCall(String command) {
    return command != null && command.length() <= 1500 && command.contains("$ANDITU_URL/") && MEMORY_CALLS.matcher(command.strip()).matches();
  }

  private static boolean isGuarded(Path p) {
    return PROTECTED.contains(String.valueOf(p.getFileName())) || SETTINGS.matcher(p.toString()).matches();
  }

  public static boolean isProtected(String file) {
    if (file == null || file.isBlank()) return false;
    try {
      Path p = Path.of(file).toAbsolutePath().normalize();
      if (isGuarded(p)) return true;
      // a new file has no real path yet, but its folder may be a link
      Path parent = p.getParent();
      if (Files.exists(p)) return isGuarded(p.toRealPath());
      return parent != null && Files.exists(parent) && isGuarded(parent.toRealPath().resolve(p.getFileName()));
    } catch (InvalidPathException e) {
      return true;
    } catch (IOException e) {
      return false;
    }
  }
}
