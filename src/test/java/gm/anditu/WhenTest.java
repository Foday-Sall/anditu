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
