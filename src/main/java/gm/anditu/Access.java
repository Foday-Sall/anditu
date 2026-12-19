package gm.anditu;

import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Who may talk to the agent. Owners get full tools; listed guests get a no-tools Claude; everyone else is ignored. */
@Component
public class Access {
  private final Settings s;

  public Access(Settings s) {
    this.s = s;
  }

  public Optional<Inbound> admit(String channel, String rawId, String name, String text) {
    String id = clean(rawId);
    List<String> owners = "whatsapp".equals(channel) ? s.ownerWhatsapp() : s.ownerTelegram();
    boolean owner = owners.contains(id);
    if (!owner && !s.guests().contains(channel + ":" + id)) return Optional.empty();
    return Optional.of(new Inbound(channel, rawId, id, name, owner, text));
  }

  public List<String> ownerIds() {
    return java.util.stream.Stream.concat(s.ownerWhatsapp().stream(), s.ownerTelegram().stream()).toList();
  }

  /** "+2207...:12@s.whatsapp.net" and "2207..." are the same person. */
  static String clean(String raw) {
    String id = raw.startsWith("+") ? raw.substring(1) : raw;
    int at = id.indexOf('@');
    if (at >= 0) id = id.substring(0, at);
    int colon = id.indexOf(':');
    return colon >= 0 ? id.substring(0, colon) : id;
  }
}
