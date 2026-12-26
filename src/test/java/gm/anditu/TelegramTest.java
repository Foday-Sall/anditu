package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;

import gm.anditu.chat.Markup;
import org.junit.jupiter.api.Test;

/** How replies look in Telegram. */
class TelegramTest {
  @Test
  void tablesBecomeLinesAPhoneCanShow() {
    String out = Markup.telegram("Plans:\n| Plan | Price | Users |\n|---|---|---|\n| Small | $5 | 1 |\n| **Big** | $9 | <5 |\nDone");
    assertThat(out).isEqualTo("Plans:\n• <b>Small</b> - Price: $5, Users: 1\n• <b>Big</b> - Price: $9, Users: &lt;5\nDone");
  }

  @Test
  void quotesAndUnderlinesLookRightAndNamesStayPlain() {
    assertThat(Markup.telegram("> one\n> two <b>\nafter")).isEqualTo("<blockquote>one\ntwo &lt;b&gt;</blockquote>\nafter");
    assertThat(Markup.telegram("__Ready__ in my__file__name")).isEqualTo("<b>Ready</b> in my__file__name");
    assertThat(Markup.telegram("```\n| a | b |\n|---|---|\n```")).startsWith("<pre>| a | b |");
  }
}
