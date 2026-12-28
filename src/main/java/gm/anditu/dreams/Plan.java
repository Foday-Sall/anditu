package gm.anditu.dreams;

import gm.anditu.memory.Learned;
import gm.anditu.memory.Memory;
import gm.anditu.safety.Guard;
import gm.anditu.util.Web;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What the dreaming Claude asks for, after the checks. It has no tools: only what passes here can happen. */
record Plan(List<Day> diary, List<String> about, List<String> work, Map<String, String> facts, List<String> dropFacts,
    List<Skill> skills, List<String> dropSkills, List<Long> junk) {
  record Day(String day, String text) {}

  record Skill(String name, String when, String steps) {}

  /** about and work are null when they stay as they are. Throws when the answer cannot be read. */
  static Plan read(String answer, Set<Long> shown, List<String> secrets) {
    int from = answer.indexOf('{'), to = answer.lastIndexOf('}');
    if (from < 0 || to < from) throw new IllegalArgumentException("no plan in the answer");
    JsonNode n;
    try {
      n = Web.JSON.readTree(answer.substring(from, to + 1));
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException("the plan cannot be read");
    }
    List<Day> diary = new ArrayList<>();
    for (JsonNode d : n.path("diary")) {
      String day = d.path("day").asText(), text = clean(d.path("text").asText(), 400, secrets);
      if (text != null && day.matches("\\d{4}-\\d{2}-\\d{2}") && diary.size() < 40) diary.add(new Day(day, text));
    }
    Map<String, String> facts = new LinkedHashMap<>();
    n.path("facts").fields().forEachRemaining(e -> {
      String key = clean(e.getKey(), 80, secrets), value = clean(e.getValue().asText(), 500, secrets);
      if (key != null && value != null && !Memory.isPeople(key) && facts.size() < 40) facts.put(key, value);
    });
    List<Skill> skills = new ArrayList<>();
    for (JsonNode s : n.path("skills")) {
      String steps = s.path("steps").asText();
      if (skills.size() < 5 && !unsafe(s.path("when").asText() + "\n" + steps, secrets)) skills.add(new Skill(s.path("name").asText(), s.path("when").asText(), steps));
    }
    List<Long> junk = new ArrayList<>();
    for (JsonNode id : n.path("junk")) if (shown.contains(id.asLong()) && !junk.contains(id.asLong())) junk.add(id.asLong());
    return new Plan(diary, lines(n.path("about"), secrets), lines(n.path("work"), secrets), facts, texts(n.path("drop_facts")), skills,
        texts(n.path("drop_skills")), junk);
  }

  private static List<String> lines(JsonNode list, List<String> secrets) {
    if (!list.isArray() || list.isEmpty()) return null; // an empty answer must never wipe the notes
    List<String> out = new ArrayList<>();
    for (JsonNode l : list) {
      String text = clean(l.asText().replaceFirst("^-\\s*", ""), 400, secrets);
      if (text != null) out.add("- " + text);
    }
    return out.isEmpty() ? null : out;
  }

  private static List<String> texts(JsonNode list) {
    List<String> out = new ArrayList<>();
    for (JsonNode t : list) out.add(t.asText());
    return out;
  }

  private static String clean(String text, int max, List<String> secrets) {
    String line = Memory.oneLine(text);
    return line.length() < 3 || line.length() > max || unsafe(line, secrets) ? null : line;
  }

  private static boolean unsafe(String text, List<String> secrets) {
    if (Guard.holdsKey(text, secrets)) return true;
    try {
      Learned.check(text);
      return false;
    } catch (IllegalArgumentException e) {
      return true;
    }
  }
}
