package gm.anditu.logins;

import java.net.URI;

/** One saved website login, without its email and password. landed is the site's own host after signing in. */
public record Login(long id, String name, String url, String landed) {
  public String host() {
    return URI.create(url).getHost().toLowerCase();
  }

  public String file() {
    return "login-" + id + ".json";
  }

  public String rule() {
    return RULE + name;
  }

  public static final String RULE = "login ";

  /** True for this website and the names under it, never for a look-alike such as quiz.gm.evil.com. */
  public boolean covers(String address) {
    try {
      URI u = URI.create(address.strip());
      if (u.getHost() == null || u.getUserInfo() != null) return false;
      return under(u.getHost(), host()) || !landed.isEmpty() && under(u.getHost(), landed);
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  private static boolean under(String host, String site) {
    String h = host.toLowerCase(), base = site.replaceFirst("^www\\.", "");
    return h.equals(base) || h.endsWith("." + base);
  }
}
