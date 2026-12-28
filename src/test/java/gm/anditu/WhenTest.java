package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;

import gm.anditu.tasks.When;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class WhenTest {
  private static When parse(String s) {
    return When.parse(s, ZoneOffset.UTC, 0).orElse(null);
  }

  @Test
  void timesAsPeopleWriteThem() {
    for (String s : new String[] {"in 5 minites send it", "in 5 munites send it", "wait 5 mints", "in five minutes", "in half an hour", "tomorow send it", "tmr send it",
        "at 5 send me the pdf", "next week", "remind me"}) assertThat(When.said(s)).as(s).isTrue();
    for (String s : new String[] {"build me a website", "clean up the server", "look at 192.168.1.5", "raise it to 5", "open the menu"}) assertThat(When.said(s)).as(s).isFalse();
    assertThat(parse("in 5 minutes").at()).isEqualTo(300_000);
    assertThat(parse("+1h30m").at()).isEqualTo(5_400_000);
    assertThat(parse("5pm").at()).isEqualTo(17 * 3_600_000L);
    assertThat(parse("tomorrow at 9:30 am").at()).isEqualTo(33 * 3_600_000L + 1_800_000);
    assertThat(parse("every day at 09:00").repeatMs()).isEqualTo(86_400_000L);
    assertThat(parse("every 2 hours").repeatMs()).isEqualTo(7_200_000L);
    assertThat(parse("soon")).isNull();
  }

  @Test
  void theTimeIsSaidInPlainWords() {
    assertThat(When.say(600_000, null, ZoneOffset.UTC, 0)).isEqualTo("at 00:10");
    assertThat(When.say(33 * 3_600_000L, null, ZoneOffset.UTC, 0)).isEqualTo("tomorrow at 09:00");
    assertThat(When.say(57 * 3_600_000L, null, ZoneOffset.UTC, 0)).isEqualTo("on Sat 3 Jan at 09:00");
    assertThat(When.say(9 * 3_600_000L, 86_400_000L, ZoneOffset.UTC, 0)).isEqualTo("every day at 09:00");
    assertThat(When.say(7_200_000L, 7_200_000L, ZoneOffset.UTC, 0)).isEqualTo("every 2 hours, first at 02:00");
  }

  @Test
  void relativeTimes() {
    assertThat(parse("+10m").at()).isEqualTo(600_000);
    assertThat(parse("in 2h").at()).isEqualTo(7_200_000);
    assertThat(parse("+10m").repeatMs()).isNull();
  }

  @Test
  void clockAndDailyUseTheNextOccurrence() {
    assertThat(parse("09:00").at()).isEqualTo(9 * 3_600_000L);
    When daily = parse("daily 09:00");
    assertThat(daily.at()).isEqualTo(9 * 3_600_000L);
    assertThat(daily.repeatMs()).isEqualTo(86_400_000L);
  }

  @Test
  void everyIsRefusedBelowFiveMinutes() {
    assertThat(parse("every 1m")).isNull();
    assertThat(parse("every 10m").repeatMs()).isEqualTo(600_000L);
  }

  // time 0 is Thursday 1 January 1970
  @Test
  void weekdaysAndDates() {
    assertThat(parse("fri 09:00").at()).isEqualTo(33 * 3_600_000L);
    assertThat(parse("fri 09:00").repeatMs()).isNull();
    assertThat(parse("every friday 09:00").repeatMs()).isEqualTo(604_800_000L);
    assertThat(parse("1970-01-02 9:00").at()).isEqualTo(33 * 3_600_000L);
    assertThat(parse("1969-12-31 09:00")).isNull();
    assertThat(parse("1970-02-30 09:00")).isNull();
  }

  @Test
  void garbageIsRejected() {
    assertThat(parse("whenever")).isNull();
    assertThat(parse("25:00")).isNull();
    assertThat(parse("+99999999999999999999m")).isNull();
  }
}
