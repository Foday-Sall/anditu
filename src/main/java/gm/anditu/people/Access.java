package gm.anditu.people;

import gm.anditu.Settings;
import gm.anditu.chat.Inbound;
import gm.anditu.memory.Memory;
import gm.anditu.memory.Store;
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

/** Who may talk to Anditu, and the codes that add them. */
@Component
public class Access {
  private static final Pattern NOT_DIGIT = Pattern.compile("\\D");
  public static final String DEFAULT_NOTE = "Reply politely and briefly. Say the owner will get back to them.";
  private final Set<String> ownerWhatsapp;
  private final Set<String> ownerTelegram;
  private final Set<String> guests;

  private final Memory memory;
  private final Store store;
  private String pairCode;
  private long pairUntil;
  private String inviteCode;
  private long inviteUntil;

  public Access(Settings s, Memory memory, Store store) {
    this.memory = memory;
    this.store = store;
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

  public boolean isListed(String channel, String rawId) {
    if (!"whatsapp".equals(channel)) return false;
    return guests.contains(channel + ":" + clean(rawId)) || !memory.fact(noteKey(channel, rawId)).isBlank();
  }

  public static String noteKey(String channel, String rawId) {
    return "contact:" + channel + ":" + clean(rawId);
  }

  public static String modeKey(String channel, String rawId) {
    return "mode:" + channel + ":" + clean(rawId);
  }

  public static String genderKey(String channel, String rawId) {
    return "gender:" + channel + ":" + clean(rawId);
  }

  public Set<String> owners(String channel) {
    Set<String> out = new LinkedHashSet<>("whatsapp".equals(channel) ? ownerWhatsapp : "telegram".equals(channel) ? ownerTelegram : Set.of());
    store.list("owner." + channel).stream().map(Access::clean).forEach(out::add);
    return out;
  }

  public synchronized String newPairCode() {
    byte[] random = new byte[6];
    new SecureRandom().nextBytes(random);
    pairCode = "pair " + HexFormat.of().formatHex(random);
    pairUntil = System.currentTimeMillis() + 600_000;
    return pairCode;
  }

  public synchronized String newInviteCode() {
    byte[] random = new byte[6];
    new SecureRandom().nextBytes(random);
    inviteCode = "/pair " + HexFormat.of().formatHex(random);
    inviteUntil = System.currentTimeMillis() + 3_600_000;
    return inviteCode;
  }

  public synchronized boolean redeemInvite(String rawId, String text) {
    String id = clean(rawId);
    if (inviteCode == null || System.currentTimeMillis() > inviteUntil || !text.strip().equalsIgnoreCase(inviteCode)) return false;
    if (!isFullNumber(id) || owners("whatsapp").contains(id) || isListed("whatsapp", id)) return false;
    memory.setFact(noteKey("whatsapp", id), DEFAULT_NOTE);
    inviteCode = null;
    return true;
  }

  private synchronized boolean paired(String channel, String id, String text) {
    if (pairCode == null || System.currentTimeMillis() > pairUntil || !sent(text).equalsIgnoreCase(pairCode) || !addOwner(channel, id)) return false;
    pairCode = null;
    return true;
  }

  private static String sent(String text) {
    return text.strip().replaceFirst("^/start\\s+", "").replace('_', ' ');
  }

  public synchronized boolean addOwner(String channel, String id) {
    Set<String> now = owners(channel);
    if (now.contains(id)) return true;
    if (now.size() >= 2) return false;
    store.add("owner." + channel, id);
    return true;
  }

  public List<String> ownerIds() {
    return Stream.concat(owners("whatsapp").stream(), owners("telegram").stream()).toList();
  }

  public String ownerChat(String channel) {
    return owners(channel).stream().findFirst().orElse(null);
  }

  public static String clean(String raw) {
    String id = raw;
    int cut = id.indexOf('@');
    if (cut >= 0) id = id.substring(0, cut);
    cut = id.indexOf(':');
    if (cut >= 0) id = id.substring(0, cut);
    // 00220 is another way to write +220, and no number or Telegram id starts with 00
    return NOT_DIGIT.matcher(id).replaceAll("").replaceFirst("^00", "");
  }

  public boolean isOwner(String channel, String rawId) {
    return owners(channel).contains(clean(rawId));
  }

  public boolean isFixedOwner(String channel, String id) {
    return ("whatsapp".equals(channel) ? ownerWhatsapp : ownerTelegram).contains(id);
  }

  public Set<String> fixedGuests() {
    return guests.stream().filter(g -> g.startsWith("whatsapp:")).map(g -> g.substring(9)).collect(Collectors.toSet());
  }

  public static boolean isFullNumber(String id) {
    return id.length() >= 8 && id.length() <= 15;
  }

  private static Set<String> ids(Stream<String> raw) {
    return raw.map(Access::clean).filter(id -> !id.isEmpty()).collect(Collectors.toCollection(LinkedHashSet::new));
  }
}
