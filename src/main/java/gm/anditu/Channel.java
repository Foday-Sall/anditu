package gm.anditu;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** A place the agent can write to. Receiving is done by a separate class so sending stays dependency-free. */
public interface Channel {
  String name();

  void send(String chatId, String text);

  /** The "typing..." sign, where the app has one. */
  default void typing(String chatId, boolean on) {}

  default void sendFile(String chatId, Path file) {
    send(chatId, "(files cannot be sent here)");
  }

  /** Splits long replies at a newline when possible so phones get readable pieces. */
  static List<String> chunk(String text, int max) {
    List<String> out = new ArrayList<>();
    String rest = text;
    while (rest.length() > max) {
      int cut = rest.lastIndexOf('\n', max);
      if (cut < max / 2) cut = max;
      if (Character.isHighSurrogate(rest.charAt(cut - 1))) cut--; // never cut an emoji in half
      out.add(rest.substring(0, cut));
      rest = rest.substring(cut).stripLeading();
    }
    if (!rest.isBlank() || out.isEmpty()) out.add(rest);
    return out;
  }
}
