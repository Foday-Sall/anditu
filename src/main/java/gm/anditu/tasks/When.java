package gm.anditu.tasks;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads times like +10m, 15:30 or daily 09:00. */
public record When(long at, Long repeatMs, String label) {
  private static final Pattern SAID = Pattern.compile("(?i)\\b(\\d+\\s*(s|secs?|seconds?|m|mins?|minutes?|h|hrs?|hours?|days?|weeks?)|\\d{1,2}(:\\d{2})?\\s*[ap]m|\\d{1,2}:\\d{2}"
      + "|in an? (minute|hour|day|week)|tomorrow|tonight|later|remind|every|daily|weekly|morning|afternoon|evening|noon|midnight|(mon|tues|wednes|thurs|fri|satur|sun)day)\\b");

  /** Whether a message itself names a time, so what it asks for is meant for later. */
  public static boolean said(String words) {
    return SAID.matcher(words).find();
  }

  private static final Map<String, Long> UNIT = Map.of("s", 1000L, "m", 60_000L, "h", 3_600_000L, "d", 86_400_000L, "w", 604_800_000L);
  private static final Pattern EVERY = Pattern.compile("every (\\d{1,5})([mhdw])");
  private static final Pattern DAILY = Pattern.compile("daily (\\d{1,2}):(\\d{2})");
  private static final Pattern CLOCK = Pattern.compile("(\\d{1,2}):(\\d{2})");
  private static final Pattern RELATIVE = Pattern.compile("(?:in )?\\+?(\\d{1,5})([smhdw])");

  private static final Pattern WEEKDAY = Pattern.compile("(every |weekly )?(mon|tue|wed|thu|fri|sat|sun)[a-z]* (\\d{1,2}):(\\d{2})");
  private static final Pattern DATE = Pattern.compile("(\\d{4}-\\d{2}-\\d{2}) (\\d{1,2}:\\d{2})");
  private static final List<String> DAYS = List.of("mon", "tue", "wed", "thu", "fri", "sat", "sun");

  public static Optional<When> parse(String expr, ZoneId zone, long now) {
    String s = expr.strip().toLowerCase();
    Matcher m = EVERY.matcher(s);
    if (m.matches()) {
      long ms = Long.parseLong(m.group(1)) * UNIT.get(m.group(2));
      return ms < 300_000 ? Optional.empty() : Optional.of(new When(now + ms, ms, s));
    }
    m = DAILY.matcher(s);
    if (m.matches()) return clock(m, zone, now, 86_400_000L, s);
    m = CLOCK.matcher(s);
    if (m.matches()) return clock(m, zone, now, null, s);
    m = WEEKDAY.matcher(s);
    if (m.matches()) return weekday(m, zone, now, s);
    m = DATE.matcher(s);
    if (m.matches()) return date(m, zone, now, s);
    m = RELATIVE.matcher(s);
    if (m.matches()) return Optional.of(new When(now + Long.parseLong(m.group(1)) * UNIT.get(m.group(2)), null, s));
    return Optional.empty();
  }

  private static Optional<When> weekday(Matcher m, ZoneId zone, long now, String label) {
    int h = Integer.parseInt(m.group(3)), min = Integer.parseInt(m.group(4));
    if (h > 23 || min > 59) return Optional.empty();
    ZonedDateTime n = Instant.ofEpochMilli(now).atZone(zone);
    ZonedDateTime t = n.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(DAYS.indexOf(m.group(2)) + 1)))
        .withHour(h).withMinute(min).withSecond(0).withNano(0);
    if (!t.isAfter(n)) t = t.plusWeeks(1);
    return Optional.of(new When(t.toInstant().toEpochMilli(), m.group(1) == null ? null : UNIT.get("w"), label));
  }

  private static Optional<When> date(Matcher m, ZoneId zone, long now, String label) {
    try {
      String time = m.group(2).length() == 4 ? "0" + m.group(2) : m.group(2);
      long at = LocalDateTime.parse(m.group(1) + "T" + time).atZone(zone).toInstant().toEpochMilli();
      return at > now ? Optional.of(new When(at, null, label)) : Optional.empty();
    } catch (DateTimeParseException e) {
      return Optional.empty();
    }
  }

  // daily means every 24 hours, so it moves one hour when clocks change
  private static Optional<When> clock(Matcher m, ZoneId zone, long now, Long repeat, String label) {
    int h = Integer.parseInt(m.group(1)), min = Integer.parseInt(m.group(2));
    if (h > 23 || min > 59) return Optional.empty();
    ZonedDateTime n = Instant.ofEpochMilli(now).atZone(zone);
    ZonedDateTime t = n.withHour(h).withMinute(min).withSecond(0).withNano(0);
    if (!t.isAfter(n)) t = t.plusDays(1);
    return Optional.of(new When(t.toInstant().toEpochMilli(), repeat, label));
  }
}
