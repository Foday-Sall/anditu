package gm.anditu;

import java.util.ArrayList;
import java.util.List;

/** A place the agent can write to. Receiving is done by a separate class so sending stays dependency-free. */
public interface Channel {
  String name();

  void send(String chatId, String text);

  /** Splits long replies at a newline when possible so phones get readable pieces. */
  static List<String> chunk(String text, int max) {
    List<String> out = new ArrayList<>();
    String rest = text;
    while (rest.length() > max) {
      int cut = rest.lastIndexOf('\n', max);
      if (cut < max / 2) cut = max;
      out.add(rest.substring(0, cut));
      rest = rest.substring(cut).stripLeading();
    }
    if (!rest.isBlank() || out.isEmpty()) out.add(rest);
    return out;
  }
}
