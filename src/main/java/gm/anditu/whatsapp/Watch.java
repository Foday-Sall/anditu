package gm.anditu.whatsapp;

import gm.anditu.memory.Store;
import gm.anditu.people.Access;
import gm.anditu.telegram.Telegram;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Tells the owner on Telegram when WhatsApp gets disconnected, and when it is back. */
@Component
public class Watch {
  public static final String KEY = "whatsapp.link";
  private static final int MISSES = 3; // minutes, so a restart of the bridge is no news
  private final Whatsapp whatsapp;
  private final Telegram telegram;
  private final Access access;
  private final Store store;
  private int missed;

  public Watch(Whatsapp whatsapp, Telegram telegram, Access access, Store store) {
    this.whatsapp = whatsapp;
    this.telegram = telegram;
    this.access = access;
    this.store = store;
  }

  @Scheduled(initialDelay = 60_000, fixedDelay = 60_000)
  public synchronized void look() {
    boolean linked = whatsapp.linked();
    String before = store.get(KEY);
    if (linked) {
      missed = 0;
      if (before.equals("up") || before.equals("down") && !tell("WhatsApp is connected again.")) return;
      store.set(KEY, "up");
      return;
    }
    if (!before.equals("up") || ++missed < MISSES) return;
    if (tell("**WhatsApp is disconnected**, so I cannot answer anyone there. Send /link, open the dashboard and look under Connect, WhatsApp.")) {
      store.set(KEY, "down");
      missed = 0;
    }
  }

  // without Telegram there is nowhere to tell it, so it is not tried again
  private boolean tell(String text) {
    String chat = access.ownerChat("telegram");
    if (chat == null || telegram.token().isBlank()) return true;
    try {
      telegram.send(chat, text);
      return true;
    } catch (RuntimeException e) {
      LoggerFactory.getLogger(Watch.class).warn("not told on telegram: {}", e.getClass().getSimpleName());
      return false;
    }
  }
}
