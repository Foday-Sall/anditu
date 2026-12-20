package gm.anditu;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;

/** Outbound guard, enforced in code: credentials and personal ids never leave in a chat message. */
public final class Guard {
  private static final Pattern TOKEN = Pattern.compile(
      "\\b(?:ghp_[A-Za-z0-9]{20,}|gho_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|sk-ant-[A-Za-z0-9_-]{20,}"
          + "|sk-[A-Za-z0-9]{20,}|xox[baprs]-[A-Za-z0-9-]{10,}|AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{30,})"
          + "|-----BEGIN [A-Z ]*PRIVATE KEY-----");
  private static final Pattern SECRET_NAME = Pattern.compile("token|key|pass|secret|password|auth|webhook", Pattern.CASE_INSENSITIVE);
  // the environment never changes while running, so its secret values and their forms are worked out once
  private static final List<String> ENV_FORMS = System.getenv().entrySet().stream()
      .filter(e -> SECRET_NAME.matcher(e.getKey()).find()).flatMap(e -> forms(e.getValue()).stream()).toList();

  private Guard() {}

  /** extra: values to hide besides secret-looking environment variables (owner ids, the internal secret). */
  public static String redact(String text, Collection<String> extra) {
    String out = TOKEN.matcher(text).replaceAll("[redacted]");
    for (String form : ENV_FORMS) out = out.replace(form, "[redacted]");
    for (String v : extra) for (String form : forms(v)) out = out.replace(form, "[redacted]");
    return out;
  }

  /** The value plus its base64 and hex forms, the classic way to sneak a secret out. Short values are skipped. */
  private static List<String> forms(String v) {
    if (v.length() < 7) return List.of();
    byte[] raw = v.getBytes(StandardCharsets.UTF_8);
    return List.of(v, Base64.getEncoder().encodeToString(raw), HexFormat.of().formatHex(raw));
  }
}
