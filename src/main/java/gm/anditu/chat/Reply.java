package gm.anditu.chat;

import gm.anditu.safety.Rules;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What goes back to a person, with any files. */
public record Reply(String text, String channel, List<Path> files, List<String> refused) {
  private static final Pattern FILE = Pattern.compile("(?m)^FILE:[ \\t]*(.+?)[ \\t]*$");
  private static final Pattern REPLY_ON = Pattern.compile("(?mi)^REPLY-ON:[ \\t]*(telegram|whatsapp)[ \\t]*$");
  private static final Pattern PRIVATE = Pattern.compile("/\\.ssh/|/\\.claude|/\\.git-credentials|/\\.env|/\\.aws/|/\\.config/(?:gh|gcloud)/|/\\.kube/|/\\.docker/config|/\\.gnupg/|/\\.netrc|/\\.npmrc|/data/whatsapp/|/anditu\\.db|/data/sign-ins/|/saving\\.env|^/proc/|^/etc/");
  private static final long MAX_BYTES = 20 * 1024 * 1024;

  public static Reply parse(String raw, String channel, Path work) {
    List<Path> files = new ArrayList<>();
    List<String> refused = new ArrayList<>();
    Matcher file = FILE.matcher(raw);
    while (file.find()) {
      Path safe = safeFile(work, file.group(1));
      if (safe == null) refused.add(file.group(1));
      else files.add(safe);
    }
    Matcher on = REPLY_ON.matcher(raw);
    String target = on.find() ? on.group(1).toLowerCase() : channel;
    return new Reply(strip(raw), target, files, refused);
  }

  public static String strip(String raw) {
    return REPLY_ON.matcher(FILE.matcher(raw).replaceAll("")).replaceAll("").strip();
  }

  // check the real path, so a link or ../ cannot send out keys
  private static Path safeFile(Path work, String name) {
    try {
      Path real = work.resolve(name).toRealPath();
      boolean allowed = Files.isRegularFile(real) && Files.size(real) <= MAX_BYTES
          && !Rules.isProtected(real.toString()) && !PRIVATE.matcher(real.toString()).find();
      return allowed ? real : null;
    } catch (IOException | RuntimeException e) {
      return null;
    }
  }
}
