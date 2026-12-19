package gm.anditu;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses the "when" of a SCHEDULE line: +10m, 15:30, daily 09:00, every 2h. Anything else is rejected. */
public record When(long at, Long repeatMs, String label) {
  private static final Map<String, Long> UNIT = Map.of("s", 1000L, "m", 60_000L, "h", 3_600_000L, "d", 86_400_000L, "w", 604_800_000L);
  private static final Pattern EVERY = Pattern.compile("every (\\d+)([mhdw])");
  private static final Pattern DAILY = Pattern.compile("daily (\\d{1,2}):(\\d{2})");
  private static final Pattern CLOCK = Pattern.compile("(\\d{1,2}):(\\d{2})");
  private static final Pattern RELATIVE = Pattern.compile("(?:in )?\\+?(\\d+)([smhdw])");

  public static Optional<When> parse(String expr, ZoneId zone, long now) {
    String s = expr.strip().toLowerCase();
    Matcher m = EVERY.matcher(s);
    if (m.matches()) {
      long ms = Long.parseLong(m.group(1)) * UNIT.get(m.group(2));
      // shortcut: under 5 minutes is refused because every run costs a Claude turn
      return ms < 300_000 ? Optional.empty() : Optional.of(new When(now + ms, ms, s));
    }
    m = DAILY.matcher(s);
    if (m.matches()) return clock(m, zone, now, 86_400_000L, s);
    m = CLOCK.matcher(s);
    if (m.matches()) return clock(m, zone, now, null, s);
    m = RELATIVE.matcher(s);
    if (m.matches()) return Optional.of(new When(now + Long.parseLong(m.group(1)) * UNIT.get(m.group(2)), null, s));
    return Optional.empty();
  }

  // shortcut: daily repeats every 24h of wall time, so it drifts one hour across a DST change; Gambia has none
  private static Optional<When> clock(Matcher m, ZoneId zone, long now, Long repeat, String label) {
    int h = Integer.parseInt(m.group(1)), min = Integer.parseInt(m.group(2));
    if (h > 23 || min > 59) return Optional.empty();
    ZonedDateTime n = Instant.ofEpochMilli(now).atZone(zone);
    ZonedDateTime t = n.withHour(h).withMinute(min).withSecond(0).withNano(0);
    if (!t.isAfter(n)) t = t.plusDays(1);
    return Optional.of(new When(t.toInstant().toEpochMilli(), repeat, label));
  }
}
