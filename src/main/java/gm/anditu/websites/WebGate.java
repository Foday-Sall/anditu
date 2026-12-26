package gm.anditu.websites;

import gm.anditu.logins.Login;
import gm.anditu.logins.Logins;
import gm.anditu.safety.Approvals;
import gm.anditu.safety.Guard;
import gm.anditu.safety.Hidden;
import gm.anditu.safety.Verdict;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** Decides what Claude may do on websites, and keeps a signed-in browser on its own website. */
@Component
public class WebGate {
  private final Approvals approvals;
  private final Hidden hidden;
  private final Logins logins;
  private final Map<String, String> signedIn = new ConcurrentHashMap<>(); // browser session -> the login loaded in it

  public WebGate(Approvals approvals, Hidden hidden, Logins logins) {
    this.approvals = approvals;
    this.hidden = hidden;
    this.logins = logins;
  }

  public Verdict decide(String chatKey, String tool, JsonNode in) {
    if (tool.startsWith(Camoufox.PREFIX)) return camoufox(chatKey, tool, in);
    String all = in.toString(), url = in.path("url").asText(""), name = tool.substring(Scrapling.PREFIX.length());
    if (!url.isEmpty() && Scrapling.leadsInside(url)) return Verdict.no("addresses on this server are not web pages");
    if (!Guard.redact(all, hidden.values()).equals(all)) return Verdict.no("a key or secret may not be sent to a website");
    if (all.length() > 3000) return Verdict.no("too long to show the owner");
    if (name.equals("browser_save_state")) return Verdict.no("Anditu keeps the sign-ins itself");
    String session = chatKey + " " + in.path("session_id").asText("");
    if (name.equals("browser_load_state")) return load(chatKey, session, in.path("path").asText(""));

    var kind = Scrapling.kind(tool, in);
    if (signedIn.containsKey(session)) {
      var login = logins.find(signedIn.get(session));
      if (login.isEmpty()) return Verdict.no("that login was removed, close this session");
      if (!approved(chatKey, login.get())) return Verdict.owner(false);
      // request headers hold the cookies that keep it signed in
      if (name.startsWith("browser_network_")) return Verdict.no("not in a signed-in session");
      if (kind == Scrapling.Kind.LOOK) return Verdict.yes("looks at a page already opened");
      if (kind == Scrapling.Kind.READ && login.get().covers(url)) return Verdict.yes("the website the owner signed in to");
      if (kind == Scrapling.Kind.ACT && clicks(chatKey, name, tool, in)) return Verdict.yes("a timed job on its website");
      if (kind == Scrapling.Kind.ACT) return Verdict.owner(approvals.ask(chatKey, "On " + login.get().name() + ", signed in as you.\n" + Scrapling.describe(tool, in), all, null));
    }
    if (kind == Scrapling.Kind.LOOK) return Verdict.yes("looks at a page already opened");
    if (kind == Scrapling.Kind.ACT && clicks(chatKey, name, tool, in)) return Verdict.yes("a timed job on its website");
    if (kind == Scrapling.Kind.ACT) return Verdict.owner(approvals.ask(chatKey, Scrapling.describe(tool, in), all, null));
    return read(chatKey, url);
  }

  // clicks and typing only: never a script, or data sent to an address
  private boolean clicks(String chatKey, String name, String tool, JsonNode in) {
    return name.equals("browser_actions") && approvals.mayClick(chatKey, Scrapling.describe(tool, in));
  }

  private Verdict read(String chatKey, String url) {
    // a page seen while signed in could tell Claude to carry what it read to another website, inside the address
    var open = logins.all().stream().filter(l -> approvals.granted(chatKey, l.rule())).toList();
    if (!open.isEmpty() && open.stream().noneMatch(l -> l.covers(url))) {
      return Verdict.owner(approvals.ask(chatKey, "Open another website while signed in to " + String.join(", ", names(open)) + ":\n" + url, null));
    }
    return Verdict.owner(approvals.ask(chatKey, "Read web pages to answer this, starting with: " + url, Approvals.WEB));
  }

  // Camoufox never holds a saved sign-in, so it has none of the signed-in rules
  private Verdict camoufox(String chatKey, String tool, JsonNode in) {
    String all = in.toString(), url = in.path("url").asText("");
    if (!url.isEmpty() && Scrapling.leadsInside(url)) return Verdict.no("addresses on this server are not web pages");
    if (!Guard.redact(all, hidden.values()).equals(all)) return Verdict.no("a key or secret may not be sent to a website");
    if (all.length() > 3000) return Verdict.no("too long to show the owner");
    if (Camoufox.tampers(in)) return Verdict.no("scripts, proxies and browser settings are not allowed");
    var kind = Camoufox.kind(tool, in);
    if (kind == Scrapling.Kind.LOOK) return Verdict.yes("looks at a page already opened");
    if (kind == Scrapling.Kind.ACT && approvals.mayClick(chatKey, Camoufox.describe(in))) return Verdict.yes("a timed job on its website");
    if (kind == Scrapling.Kind.ACT) return Verdict.owner(approvals.ask(chatKey, Camoufox.describe(in), all, null));
    return read(chatKey, url);
  }

  private Verdict load(String chatKey, String session, String file) {
    var login = logins.byFile(file);
    if (login.isEmpty()) return Verdict.no("only a sign-in made by Anditu can be loaded");
    if (!approved(chatKey, login.get())) return Verdict.owner(false);
    signedIn.put(session, login.get().name());
    return Verdict.yes("the owner's saved login");
  }

  private boolean approved(String chatKey, Login l) {
    if (logins.signedIn(l)) return approvals.use(chatKey, l.rule());
    return approvals.ask(chatKey, "Use " + l.name() + " (" + l.host() + ") signed in as you", l.rule());
  }

  private static List<String> names(List<Login> all) {
    return all.stream().map(Login::name).toList();
  }
}
