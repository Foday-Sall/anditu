package gm.anditu;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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

  private Guard() {}

  /** extra: values to hide besides secret-looking environment variables (owner ids, the internal secret). */
  public static String redact(String text, Collection<String> extra) {
    String out = TOKEN.matcher(text).replaceAll("[redacted]");
    List<String> secrets = new ArrayList<>(extra);
    System.getenv().forEach((k, v) -> {
      if (SECRET_NAME.matcher(k).find()) secrets.add(v);
    });
    for (String v : secrets) {
      if (v.length() < 7) continue;
      byte[] raw = v.getBytes(StandardCharsets.UTF_8);
      // base64 and hex forms too, the classic way to sneak a secret out
      for (String form : List.of(v, Base64.getEncoder().encodeToString(raw), HexFormat.of().formatHex(raw))) {
        out = out.replace(form, "[redacted]");
      }
    }
    return out;
  }
}
