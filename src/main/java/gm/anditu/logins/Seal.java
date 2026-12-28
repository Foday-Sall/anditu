package gm.anditu.logins;

import gm.anditu.Settings;
import gm.anditu.util.OwnerFile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/** Encrypts saved logins (AES-256-GCM). The key is a file beside the database, so a copy of the database alone opens nothing. */
@Component
public class Seal {
  private static final int IV = 12, KEY = 32;
  private final SecretKeySpec key;
  private final SecureRandom random = new SecureRandom();

  public Seal(Settings s) throws IOException {
    Path file = Path.of(s.dataDir(), "logins.key");
    if (!Files.exists(file)) {
      byte[] fresh = new byte[KEY];
      random.nextBytes(fresh);
      OwnerFile.write(file, fresh);
    }
    byte[] saved = Files.readAllBytes(file);
    // never replaced by itself: a new key would make every saved login and API key unreadable
    if (saved.length != KEY) throw new IOException(file + " is damaged. Put logins.key back from a backup, or delete it and save your logins and keys again");
    key = new SecretKeySpec(saved, "AES");
  }

  /** Locks the text to the website it is for: it does not open for any other. */
  public String close(String text, String site) {
    byte[] iv = new byte[IV];
    random.nextBytes(iv);
    byte[] locked = run(Cipher.ENCRYPT_MODE, iv, text.getBytes(StandardCharsets.UTF_8), site);
    byte[] all = Arrays.copyOf(iv, IV + locked.length);
    System.arraycopy(locked, 0, all, IV, locked.length);
    return Base64.getEncoder().encodeToString(all);
  }

  public String open(String sealed, String site) {
    byte[] all = Base64.getDecoder().decode(sealed);
    return new String(run(Cipher.DECRYPT_MODE, Arrays.copyOf(all, IV), Arrays.copyOfRange(all, IV, all.length), site), StandardCharsets.UTF_8);
  }

  private byte[] run(int mode, byte[] iv, byte[] data, String site) {
    try {
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(mode, key, new GCMParameterSpec(128, iv));
      c.updateAAD(site.getBytes(StandardCharsets.UTF_8));
      return c.doFinal(data);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("this cannot be opened, save it again on the dashboard");
    }
  }
}
