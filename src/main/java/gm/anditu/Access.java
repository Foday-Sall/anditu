package gm.anditu;

import java.security.SecureRandom;
import java.util.HexFormat;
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

  private final Memory memory;
  private final Store store;
  private String pairCode;
  private long pairUntil;

  public Access(Settings s, Memory memory, Store store) {
    this.memory = memory;
    this.store = store;
    // .env may say "+220 700-0001"; ids are compared in their cleaned form, so that still matches
    ownerWhatsapp = ids(s.ownerWhatsapp().stream());
    ownerTelegram = ids(s.ownerTelegram().stream());
    guests = s.guests().stream().filter(g -> g.indexOf(':') > 0)
        .map(g -> g.substring(0, g.indexOf(':')).strip().toLowerCase() + ":" + clean(g.substring(g.indexOf(':') + 1)))
        .filter(g -> !g.endsWith(":")).collect(Collectors.toUnmodifiableSet());
  }

  public Optional<Inbound> admit(String channel, String rawId, String name, String text) {
    String id = clean(rawId);
    if (id.isEmpty()) return Optional.empty();
    if (paired(channel, id, text)) {
      return Optional.of(new Inbound(channel, rawId, id, name, true, "We were just paired from the dashboard. Say hello."));
    }
    boolean owner = owners(channel).contains(id);
    if (!owner && !isListed(channel, id)) return Optional.empty();
    return Optional.of(new Inbound(channel, rawId, id, name, owner, text));
  }

  /** The allow list: people in .env or given instructions by the owner, on WhatsApp only. Nobody else is ever answered. */
  boolean isListed(String channel, String rawId) {
    if (!"whatsapp".equals(channel)) return false;
    return guests.contains(channel + ":" + clean(rawId)) || !memory.fact(noteKey(channel, rawId)).isBlank();
  }

  static String noteKey(String channel, String rawId) {
    return "contact:" + channel + ":" + clean(rawId);
  }

  static String genderKey(String channel, String rawId) {
    return "gender:" + channel + ":" + clean(rawId);
  }

  /** Owner ids from .env plus those paired on the dashboard. */
  Set<String> owners(String channel) {
    Set<String> out = new LinkedHashSet<>("whatsapp".equals(channel) ? ownerWhatsapp : "telegram".equals(channel) ? ownerTelegram : Set.of());
    out.addAll(store.list("owner." + channel));
    return out;
  }

  /** A one-time code: whoever sends it within 10 minutes becomes an owner. Long enough that it cannot be guessed. */
  synchronized String newPairCode() {
    byte[] random = new byte[6];
    new SecureRandom().nextBytes(random);
    pairCode = "pair " + HexFormat.of().formatHex(random);
    pairUntil = System.currentTimeMillis() + 600_000;
    return pairCode;
  }

  private synchronized boolean paired(String channel, String id, String text) {
    if (pairCode == null || System.currentTimeMillis() > pairUntil || !sent(text).equalsIgnoreCase(pairCode) || !addOwner(channel, id)) return false;
    pairCode = null;
    return true;
  }

  /** A t.me link sends the code as "/start pair_1234". */
  private static String sent(String text) {
    return text.strip().replaceFirst("^/start\\s+", "").replace('_', ' ');
  }

  /** Admins control the server, so there are never more than two per app. */
  synchronized boolean addOwner(String channel, String id) {
    Set<String> now = owners(channel);
    if (now.contains(id)) return true;
    if (now.size() >= 2) return false;
    store.add("owner." + channel, id);
    return true;
  }

  public List<String> ownerIds() {
    return Stream.concat(owners("whatsapp").stream(), owners("telegram").stream()).toList();
  }

  /** Where to reach the owner on a channel: the first owner id listed for it, or null. */
  public String ownerChat(String channel) {
    return owners(channel).stream().findFirst().orElse(null);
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

  /** Checked again when work starts: an admin removed meanwhile must not have waiting messages or tasks carried out. */
  boolean isOwner(String channel, String rawId) {
    return "cli".equals(channel) || owners(channel).contains(clean(rawId));
  }

  /** Set in .env, so the dashboard can show them but not remove them. */
  boolean isFixedOwner(String channel, String id) {
    return ("whatsapp".equals(channel) ? ownerWhatsapp : ownerTelegram).contains(id);
  }

  Set<String> fixedGuests() {
    return guests.stream().filter(g -> g.startsWith("whatsapp:")).map(g -> g.substring(9)).collect(Collectors.toSet());
  }

  /** With country code: 8 to 15 digits. A local number would reach a stranger in another country. */
  static boolean isFullNumber(String id) {
    return id.length() >= 8 && id.length() <= 15;
  }

  private static Set<String> ids(Stream<String> raw) {
    return raw.map(Access::clean).filter(id -> !id.isEmpty()).collect(Collectors.toCollection(LinkedHashSet::new));
  }
}
