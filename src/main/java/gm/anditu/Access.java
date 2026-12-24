package gm.anditu;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/** Who may talk to the agent. Owners get full tools; listed guests get a no-tools Claude; everyone else is ignored. */
@Component
public class Access {
  private static final Pattern NOT_DIGIT = Pattern.compile("\\D");
  private final Set<String> ownerWhatsapp;
  private final Set<String> ownerTelegram;
  private final Set<String> guests;
  private final List<String> ownerIds;

  private final Memory memory;

  public Access(Settings s, Memory memory) {
    this.memory = memory;
    // .env may say "+220 700-0001"; ids are compared in their cleaned form, so that still matches
    ownerWhatsapp = ids(s.ownerWhatsapp().stream());
    ownerTelegram = ids(s.ownerTelegram().stream());
    guests = s.guests().stream().filter(g -> g.indexOf(':') > 0)
        .map(g -> g.substring(0, g.indexOf(':')).strip().toLowerCase() + ":" + clean(g.substring(g.indexOf(':') + 1)))
        .filter(g -> !g.endsWith(":")).collect(Collectors.toUnmodifiableSet());
    ownerIds = Stream.concat(ownerWhatsapp.stream(), ownerTelegram.stream()).toList();
  }

  public Optional<Inbound> admit(String channel, String rawId, String name, String text) {
    String id = clean(rawId);
    if (id.isEmpty()) return Optional.empty();
    boolean owner = ("whatsapp".equals(channel) ? ownerWhatsapp : ownerTelegram).contains(id);
    // a contact is someone listed in .env, or someone the owner gave instructions for
    if (!owner && !guests.contains(channel + ":" + id) && memory.fact(noteKey(channel, id)).isBlank()) return Optional.empty();
    return Optional.of(new Inbound(channel, rawId, id, name, owner, text));
  }

  static String noteKey(String channel, String rawId) {
    return "contact:" + channel + ":" + clean(rawId);
  }

  public List<String> ownerIds() {
    return ownerIds;
  }

  /** Where to reach the owner on a channel: the first owner id listed for it, or null. */
  public String ownerChat(String channel) {
    Set<String> ids = "whatsapp".equals(channel) ? ownerWhatsapp : "telegram".equals(channel) ? ownerTelegram : Set.of();
    return ids.stream().findFirst().orElse(null);
  }

  /** "+220 700-0001:12@s.whatsapp.net" and "2207000001" are the same person: the digits before any @ or :device. */
  static String clean(String raw) {
    String id = raw;
    int cut = id.indexOf('@');
    if (cut >= 0) id = id.substring(0, cut);
    cut = id.indexOf(':');
    if (cut >= 0) id = id.substring(0, cut);
    return NOT_DIGIT.matcher(id).replaceAll("");
  }

  private static Set<String> ids(Stream<String> raw) {
    return raw.map(Access::clean).filter(id -> !id.isEmpty()).collect(Collectors.toCollection(LinkedHashSet::new));
  }
}
