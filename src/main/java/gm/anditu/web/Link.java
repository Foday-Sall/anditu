package gm.anditu.web;

import gm.anditu.Settings;
import gm.anditu.memory.Store;
import gm.anditu.people.Contacts;
import jakarta.annotation.PreDestroy;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** The dashboard link: a Cloudflare quick tunnel, on only after the owner asks for it. */
@Component
public class Link {
  private static final Pattern URL = Pattern.compile("https://[a-z0-9]+(?:-[a-z0-9]+)+\\.trycloudflare\\.com");

  private final Settings s;
  private final Store store;
  private final Contacts contacts;
  private final LinkPort port;
  private final LinkLogin login;
  private final Path file;
  private Process tunnel;
  private String url = "";
  private long notBefore;
  private long wait = 30_000;

  public Link(Settings s, Store store, Contacts contacts, LinkPort port, LinkLogin login) {
    this.login = login;
    this.s = s;
    this.store = store;
    this.contacts = contacts;
    this.port = port;
    this.file = Path.of(s.dataDir(), "link.txt");
  }

  /** What the owner typed after /link: nothing, or off. Returns the answer. */
  public synchronized String command(String word) {
    if (word.equalsIgnoreCase("off")) {
      store.set("link.on", "off");
      login.forgetAll();
      close();
      return "The dashboard link is closed.";
    }
    if (!word.isEmpty()) return "Send /link for your dashboard link, or /link off to close it.";
    store.set("link.on", "on");
    boolean alive = tunnel != null && tunnel.isAlive();
    if (alive && !url.isEmpty()) return message();
    if (!alive) {
      notBefore = 0;
      keep();
    }
    return tunnel == null ? "I could not start the link. Run the install command on your server again, then send /link."
        : "Making your link. I will send it in a moment.";
  }

  @Scheduled(initialDelay = 5_000, fixedDelay = 15_000)
  public synchronized void keep() {
    if (!store.get("link.on").equals("on") || (tunnel != null && tunnel.isAlive()) || System.currentTimeMillis() < notBefore) return;
    url = "";
    // Cloudflare limits how often a link can be asked for
    notBefore = System.currentTimeMillis() + wait;
    wait = Math.min(wait * 2, 600_000);
    var pb = new ProcessBuilder(List.of(s.cloudflared(), "tunnel", "--no-autoupdate", "--url", "http://127.0.0.1:" + port.number())).redirectErrorStream(true);
    pb.environment().keySet().removeIf(k -> !k.equals("PATH") && !k.equals("HOME"));
    try {
      tunnel = pb.start();
      Process started = tunnel;
      Thread.startVirtualThread(() -> read(started));
    } catch (IOException e) {
      tunnel = null;
      LoggerFactory.getLogger(Link.class).warn("no dashboard link: {} did not start", s.cloudflared());
    }
  }

  private void read(Process p) {
    try (var out = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
      for (String line = out.readLine(); line != null; line = out.readLine()) {
        var found = URL.matcher(line);
        if (found.find()) ready(p, found.group()); // keep reading, or the program stalls
      }
    } catch (IOException e) {
      LoggerFactory.getLogger(Link.class).warn("dashboard link closed");
    }
  }

  private void ready(Process p, String address) {
    String message;
    synchronized (this) {
      if (p != tunnel || address.equals(url)) return;
      url = address;
      wait = 30_000;
      write(address);
      message = message();
    }
    Thread.startVirtualThread(() -> {
      // right after a restart WhatsApp may not be up yet
      for (int tries = 0; tries < 30 && address.equals(current()) && !contacts.tellOwner(message); tries++) {
        try {
          Thread.sleep(20_000);
        } catch (InterruptedException e) {
          return;
        }
      }
    });
  }

  private synchronized String current() {
    return url;
  }

  private String message() {
    return "Your dashboard:\n" + url + "\n\nType your password, then the code I send you.";
  }

  @PreDestroy
  public synchronized void close() {
    if (tunnel != null) tunnel.destroy();
    tunnel = null;
    url = "";
    write("");
  }

  // the installer shows the link from here
  private void write(String address) {
    try {
      Files.writeString(file, address);
    } catch (IOException e) {
      LoggerFactory.getLogger(Link.class).warn("could not write the link file");
    }
  }
}
