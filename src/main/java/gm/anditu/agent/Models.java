package gm.anditu.agent;

import gm.anditu.Settings;
import gm.anditu.memory.Store;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Which Claude model answers the owner, and which answers contacts. */
@Component
public class Models {
  /** The name Claude Code knows, and what the owner is told about it. */
  public static final Map<String, String> ALL = new LinkedHashMap<>();
  static {
    ALL.put("sonnet", "Sonnet: good for every day");
    ALL.put("opus", "Opus: for hard jobs");
    ALL.put("haiku", "Haiku: the fastest");
  }

  private final Settings s;
  private final Store store;

  public Models(Settings s, Store store) {
    this.s = s;
    this.store = store;
  }

  public String forChat(boolean owner) {
    String chosen = store.get(key(owner));
    return chosen.isEmpty() ? s.model() : chosen;
  }

  public void choose(boolean owner, String model) {
    if (!ALL.containsKey(model)) throw new IllegalArgumentException("Choose one of: " + String.join(", ", ALL.keySet()));
    store.set(key(owner), model);
  }

  private static String key(boolean owner) {
    return owner ? "model.owner" : "model.contacts";
  }

  /** The answer to /model, /model 2, /model opus and /model contacts haiku. */
  public String command(String who, String pick) {
    boolean owner = !who.equalsIgnoreCase("contacts");
    if (pick.isEmpty()) {
      List<String> names = List.copyOf(ALL.keySet());
      StringBuilder list = new StringBuilder("Models:\n");
      for (int i = 0; i < names.size(); i++) list.append(i + 1).append(". ").append(ALL.get(names.get(i))).append('\n');
      return list + "\nStronger models use more of your Claude limit.\n\nYou: **" + forChat(true) + "**\nYour contacts: **" + forChat(false) + "**\n\n"
          + "To change yours, send /model 2 or /model opus.\nFor your contacts, send /model contacts haiku.";
    }
    String model = pick.toLowerCase();
    if (model.matches("[1-9]") && Integer.parseInt(model) <= ALL.size()) model = List.copyOf(ALL.keySet()).get(Integer.parseInt(model) - 1);
    if (!ALL.containsKey(model)) return "I don't know that model. Send /model to see the list.";
    choose(owner, model);
    return "Done. " + (owner ? "You now talk to **" : "Your contacts now get **") + model + "**.";
  }
}
