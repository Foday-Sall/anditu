package gm.anditu.safety;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;

/** Finds and blanks keys and private numbers. */
public final class Guard {
  private static final Pattern TOKEN = Pattern.compile(
      "\\b(?:gh[oprsu]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|sk-ant-[A-Za-z0-9_-]{20,}"
          + "|sk-[A-Za-z0-9]{20,}|sk-(?:proj|svcacct|admin)-[A-Za-z0-9_-]{20,}|[sr]k_(?:live|test)_[A-Za-z0-9]{16,}|whsec_[A-Za-z0-9]{20,}|\\d{8,12}:[A-Za-z0-9_-]{35}|xox[baprs]-[A-Za-z0-9-]{10,}|AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{30,}|eyJ[A-Za-z0-9_-]{8,}\\.eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,})"
          + "|-----BEGIN [A-Z ]*PRIVATE KEY-----");
  private static final Pattern SECRET_NAME = Pattern.compile("token|key|pass|secret|password|auth|webhook", Pattern.CASE_INSENSITIVE);
  private static final List<String> ENV_FORMS = System.getenv().entrySet().stream()
      .filter(e -> SECRET_NAME.matcher(e.getKey()).find()).flatMap(e -> forms(e.getValue()).stream()).toList();

  private static final Pattern TYPED = Pattern.compile(
      "(?i)(?:api[_ -]?key|token|secret|password|passwd)\\s*(?:is\\b|[:=])\\s*[\"']?"
          + "(?=[\\w./+=-]*\\d)(?=[\\w./+=-]*[a-z])[\\w./+=-]{12,}");

  private Guard() {}

  public static boolean holdsKey(String text, Collection<String> saved) {
    return TYPED.matcher(text).find() || !redact(text, saved).equals(text);
  }

  public static String redact(String text, Collection<String> extra) {
    String out = TOKEN.matcher(text).replaceAll("[redacted]");
    for (String form : ENV_FORMS) out = out.replace(form, "[redacted]");
    for (String v : extra) for (String form : forms(v)) out = out.replace(form, "[redacted]");
    return out;
  }

  private static List<String> forms(String v) {
    if (v.length() < 6) return List.of();
    byte[] raw = v.getBytes(StandardCharsets.UTF_8);
    return List.of(v, Base64.getEncoder().encodeToString(raw), HexFormat.of().formatHex(raw));
  }
}
