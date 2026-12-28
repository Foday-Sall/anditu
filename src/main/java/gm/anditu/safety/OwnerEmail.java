package gm.anditu.safety;

import gm.anditu.util.Web;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Claude Code tells every chat the email of the account it is signed in to, and cannot be told not to. It never leaves to a contact. */
@Component
public class OwnerEmail {
  private final Path file;
  private long read = -1;
  private Pattern email;

  @Autowired
  public OwnerEmail() {
    this(Path.of(System.getProperty("user.home"), ".claude.json"));
  }

  public OwnerEmail(Path file) {
    this.file = file;
  }

  public synchronized String hide(String text) {
    try {
      long now = Files.exists(file) ? Files.getLastModifiedTime(file).toMillis() : 0;
      if (now != read) {
        email = now == 0 ? null : pattern(Web.JSON.readTree(file.toFile()).path("oauthAccount").path("emailAddress").asText(""));
        read = now;
      }
    } catch (IOException e) {
      // it is being rewritten: the address read before still counts, and the next reply looks again
    }
    return email == null ? text : email.matcher(text).replaceAll("[private]");
  }

  // also spelled out, as in "b o s s at gmail dot com", and the part before the @ alone
  private static Pattern pattern(String address) {
    int at = address.indexOf('@');
    if (at < 1) return null;
    String name = spelled(address.substring(0, at)), site = spelled(address.substring(at + 1));
    String whole = name + "[\\W_]{0,3}(?:@|at)[\\W_]{0,3}" + site;
    return Pattern.compile("(?i)(?<![\\p{L}\\p{N}])(?:" + whole + (at >= 6 ? "|" + name : "") + ")(?![\\p{L}\\p{N}])");
  }

  private static String spelled(String part) {
    return part.chars().mapToObj(c -> c == '.' ? "(?:\\.|dot)" : Pattern.quote(Character.toString(c))).collect(Collectors.joining("[\\W_]{0,3}"));
  }
}
