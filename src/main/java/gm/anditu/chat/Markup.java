package gm.anditu.chat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Makes replies look right in WhatsApp and Telegram. */
public final class Markup {
  public static final String QUESTION = "Allow this?\n";
  public static final String EXACT = "Exact request:\n";

  private static final Pattern FENCE = Pattern.compile("```(?:[\\w+-]*\\n)?([\\s\\S]*?)```");
  private static final Pattern CODE = Pattern.compile("`([^`\\n]+)`");
  private static final Pattern LINK = Pattern.compile("\\[([^\\]\\n]+)\\]\\((https?://[^\\s)\"]+)\\)");
  private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"\\x00]+");
  private static final Pattern HELD = Pattern.compile("\\x00(\\d+)\\x00");

  private Markup() {}

  public static boolean exact(String text) {
    return text.startsWith(QUESTION) || text.startsWith(EXACT);
  }

  public static String telegram(String text) {
    List<String> held = new ArrayList<>();
    String s = hold(text.replace("\0", ""), FENCE, held, m -> "<pre>" + escape(m.group(1).stripTrailing()) + "</pre>");
    s = hold(s, CODE, held, m -> "<code>" + escape(m.group(1)) + "</code>");
    s = hold(s, LINK, held, m -> "<a href=\"" + escape(m.group(2)) + "\">" + escape(m.group(1)) + "</a>");
    s = hold(s, URL, held, m -> escape(m.group()));
    s = escape(tables(s))
        .replaceAll("(?<![\\w_])__(?=\\S)(.+?)(?<=\\S)__(?![\\w_])", "**$1**")
        .replaceAll("(?m)^#{1,6}[ \\t]+(.+?)[ \\t]*$", "**$1**")
        .replaceAll("(?m)^([ \\t]*)[-*][ \\t]+", "$1• ")
        .replaceAll("\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*", "<b>$1</b>")
        .replaceAll("~~(?=\\S)(.+?)(?<=\\S)~~", "<s>$1</s>")
        .replaceAll("(?<![\\w*])\\*(?=\\S)([^*\\n]+?)(?<=\\S)\\*(?![\\w*])", "<i>$1</i>")
        .replaceAll("(?<!\\w)_(?=\\S)([^_\\n]+?)(?<=\\S)_(?!\\w)", "<i>$1</i>");
    return restore(quotes(s), held);
  }

  // a phone screen cannot show a table: each row becomes one line, "name - column: value"
  private static String tables(String text) {
    List<String> out = new ArrayList<>();
    String[] lines = text.split("\n", -1);
    for (int i = 0; i < lines.length; i++) {
      if (i + 1 >= lines.length || !row(lines[i]) || !lines[i + 1].matches("\\s*\\|[\\s:|-]+\\|\\s*") || !lines[i + 1].contains("-")) {
        out.add(lines[i]);
        continue;
      }
      List<String> head = cells(lines[i]);
      for (i += 2; i < lines.length && row(lines[i]); i++) {
        List<String> cells = cells(lines[i]);
        List<String> rest = new ArrayList<>();
        for (int c = 1; c < cells.size(); c++) {
          String name = c < head.size() ? head.get(c) : "";
          rest.add(name.isEmpty() || cells.size() == 2 ? cells.get(c) : name + ": " + cells.get(c));
        }
        out.add("• **" + cells.get(0).replace("**", "") + "**" + (rest.isEmpty() ? "" : " - " + String.join(", ", rest)));
      }
      i--;
    }
    return String.join("\n", out);
  }

  private static boolean row(String line) {
    String s = line.strip();
    return s.length() > 1 && s.startsWith("|") && s.endsWith("|");
  }

  private static List<String> cells(String line) {
    String s = line.strip();
    return Arrays.stream(s.substring(1, s.length() - 1).split("\\|", -1)).map(String::strip).toList();
  }

  // lines starting with ">" become one Telegram quote block
  private static String quotes(String html) {
    return Pattern.compile("(?m)(?:^&gt;[ \t]?.*(?:\n|$))+").matcher(html).replaceAll(m -> {
      String block = m.group(), inner = block.stripTrailing().replaceAll("(?m)^&gt;[ \t]?", "");
      return Matcher.quoteReplacement("<blockquote>" + inner + "</blockquote>" + (block.endsWith("\n") ? "\n" : ""));
    });
  }

  public static String whatsapp(String text) {
    if (exact(text)) return text;
    List<String> held = new ArrayList<>();
    String s = hold(text.replace("\0", ""), FENCE, held, m -> "```" + m.group(1).stripTrailing() + "```");
    s = hold(s, CODE, held, m -> m.group());
    s = hold(s, LINK, held, m -> m.group(1) + " (" + m.group(2) + ")");
    s = hold(s, URL, held, m -> m.group());
    s = s.replaceAll("(?m)^#{1,6}[ \\t]+(.+?)[ \\t]*$", "**$1**")
        .replaceAll("\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*", "*$1*")
        .replaceAll("~~(?=\\S)(.+?)(?<=\\S)~~", "~$1~");
    return restore(s, held);
  }

  private static String hold(String text, Pattern pattern, List<String> held, Function<Matcher, String> as) {
    return pattern.matcher(text).replaceAll(m -> {
      held.add(as.apply((Matcher) m));
      return "\0" + (held.size() - 1) + "\0";
    });
  }

  private static String restore(String text, List<String> held) {
    String s = text;
    while (HELD.matcher(s).find()) s = HELD.matcher(s).replaceAll(m -> Matcher.quoteReplacement(held.get(Integer.parseInt(m.group(1)))));
    return s;
  }

  private static String escape(String s) {
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
  }
}
