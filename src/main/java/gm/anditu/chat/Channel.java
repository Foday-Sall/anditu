package gm.anditu.chat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** A place Anditu can write to. */
public interface Channel {
  public String name();

  public void send(String chatId, String text);

  default void typing(String chatId, boolean on) {}

  /** Sends a short note that can be changed later. Returns its id, or null when this app cannot. */
  default String post(String chatId, String text) {
    send(chatId, text);
    return null;
  }

  default void edit(String chatId, String messageId, String text) {
    send(chatId, text);
  }

  default void sendFile(String chatId, Path file) {
    send(chatId, "(files cannot be sent here)");
  }

  public static List<String> chunk(String text, int max) {
    List<String> out = new ArrayList<>();
    String rest = text;
    while (rest.length() > max) {
      int cut = rest.lastIndexOf('\n', max);
      if (cut < max / 2) cut = max;
      if (Character.isHighSurrogate(rest.charAt(cut - 1))) cut--;
      out.add(rest.substring(0, cut));
      rest = rest.substring(cut).stripLeading();
    }
    if (!rest.isBlank() || out.isEmpty()) out.add(rest);
    return out;
  }
}
