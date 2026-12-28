package gm.anditu.tasks;

import java.util.Locale;
import java.time.temporal.ChronoUnit;
import java.time.format.TextStyle;
import java.time.format.DateTimeFormatter;
import java.time.LocalDate;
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
  // typed fast on a phone: "5 minites", "tomorow", "at 5" and "half an hour" are times too
  private static final String UNITS = "(s|secs?|seconds?|m|m[iu]n[a-z]{0,6}|h|hrs?|hours?|hors?|huors?|days?|weeks?)";
  private static final Pattern SAID = Pattern.compile("(?i)\\b(\\d+\\s*" + UNITS + "|\\d{1,2}([:.]\\d{2})?\\s*[ap]\\.?m|\\d{1,2}:\\d{2}|(at|around|by) \\d{1,2}(?=$|[\\s,!?]|\\.(?!\\d))"
      + "|(an?|one|two|three|four|five|six|seven|eight|nine|ten|fifteen|twenty|thirty|few|couple of) (m[iu]n[a-z]{0,6}|hrs?|hours?|days?|weeks?)"
      + "|half an? hour|next (hour|day|week|month)|tom+[aeo]r+[aeo]w|tmrw?|tmw|2moro(row)?|tonight|tonite|later|remind(er)?|every ?day|every|daily|weekly"
      + "|morning|afternoon|evening|noon|midnight|(mon|tues|wednes|thurs|fri|satur|sun)day)\\b");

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

  /** The ways people write a time, turned into the few forms read below. */
  private static String plain(String expr, ZoneId zone, long now) {
    String s = expr.strip().toLowerCase().replaceAll("\\s+", " ").replaceFirst("^every ?day (?:at )?", "daily ").replaceFirst("^at ", "").replace(" at ", " ");
    s = s.replaceAll("(\\d)\\s*(?:minutes?|mins?)\\b", "$1m").replaceAll("(\\d)\\s*(?:hours?|hrs?)\\b", "$1h")
        .replaceAll("(\\d)\\s*(?:seconds?|secs?)\\b", "$1s").replaceAll("(\\d)\\s*days?\\b", "$1d").replaceAll("(\\d)\\s*weeks?\\b", "$1w");
    Matcher half = AMPM.matcher(s);
    if (half.find()) {
      int h = Integer.parseInt(half.group(1));
      if (h >= 1 && h <= 12) {
        s = s.substring(0, half.start()) + (h % 12 + (half.group(3).equals("p") ? 12 : 0)) + ":" + (half.group(2) == null ? "00" : half.group(2)) + s.substring(half.end());
      }
    }
    LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
    return s.replaceFirst("^tomorrow ", today.plusDays(1) + " ").replaceFirst("^today ", today + " ");
  }

  private static final Pattern AMPM = Pattern.compile("\\b(\\d{1,2})(?::(\\d{2}))? ?([ap])m\\b");
  private static final Pattern BOTH = Pattern.compile("(?:in )?\\+?(\\d{1,3})h ?(\\d{1,3})m");

  /** The time in the owner's words: "at 22:05", "tomorrow at 09:00", "every day at 09:00". */
  public static String say(long at, Long repeatMs, ZoneId zone, long now) {
    ZonedDateTime t = Instant.ofEpochMilli(at).atZone(zone);
    String clock = " at " + DateTimeFormatter.ofPattern("HH:mm").format(t);
    if (repeatMs != null && repeatMs == 86_400_000L) return "every day" + clock;
    if (repeatMs != null && repeatMs == 604_800_000L) return "every " + t.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + clock;
    long days = ChronoUnit.DAYS.between(Instant.ofEpochMilli(now).atZone(zone).toLocalDate(), t.toLocalDate());
    String when = days == 0 ? clock.strip() : days == 1 ? "tomorrow" + clock : "on " + DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH).format(t) + clock;
    if (repeatMs == null) return when;
    long minutes = repeatMs / 60_000;
    return "every " + (minutes % 1440 == 0 ? minutes / 1440 + " days" : minutes % 60 == 0 ? (minutes == 60 ? "hour" : minutes / 60 + " hours") : minutes + " minutes") + ", first " + when;
  }

  public static Optional<When> parse(String expr, ZoneId zone, long now) {
    String s = plain(expr, zone, now);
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
    m = BOTH.matcher(s);
    if (m.matches()) return Optional.of(new When(now + Long.parseLong(m.group(1)) * 3_600_000L + Long.parseLong(m.group(2)) * 60_000L, null, s));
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
