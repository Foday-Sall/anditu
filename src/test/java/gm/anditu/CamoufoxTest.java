package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import gm.anditu.logins.Logins;
import gm.anditu.safety.Approvals;
import gm.anditu.safety.Hidden;
import gm.anditu.websites.Camoufox;
import gm.anditu.websites.WebGate;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The clicking browser: reading asks once like other web reading, every click or typing asks again. */
class CamoufoxTest {
  final Approvals approvals = mock(Approvals.class);
  final Hidden hidden = mock(Hidden.class);
  final Logins logins = mock(Logins.class);
  final WebGate gate = new WebGate(approvals, hidden, logins);

  private boolean run(String tool, String input) throws Exception {
    return gate.decide("owner", Camoufox.PREFIX + tool, new ObjectMapper().readTree(input)).allow();
  }

  @Test
  void clicksAreAskedAndShownWhileReadingIsOneQuestion() throws Exception {
    when(hidden.values()).thenReturn(List.of("S3cret-pass!"));
    when(logins.all()).thenReturn(List.of());
    when(approvals.ask(any(), any(), any(), any())).thenReturn(false);
    when(approvals.ask(any(), any(), any())).thenReturn(false);

    assertThat(run("camoufox_status", "{}")).isTrue();
    assertThat(run("browse_session_snapshot", "{\"sessionId\":\"a\"}")).isTrue();
    assertThat(run("browse_session_action", "{\"sessionId\":\"a\",\"action\":{\"type\":\"scroll\"}}")).isTrue();

    assertThat(run("browse", "{\"url\":\"https://school.gm\"}")).isFalse();
    verify(approvals).ask(eq("owner"), contains("https://school.gm"), eq(Approvals.WEB));

    run("browse_session_action", "{\"sessionId\":\"a\",\"action\":{\"type\":\"click\",\"selector\":\"#pay\"}}");
    verify(approvals).ask(eq("owner"), contains("- click #pay"), any(), eq(null));

    // never a saved password, a script, a changed browser or this server's own pages
    assertThat(run("browse_session_action", "{\"action\":{\"type\":\"fill\",\"selector\":\"#p\",\"value\":\"S3cret-pass!\"}}")).isFalse();
    assertThat(run("browse_sequence", "{\"url\":\"https://a.gm\",\"actions\":[{\"type\":\"evaluate\",\"script\":\"1\"}]}")).isFalse();
    assertThat(run("browse", "{\"url\":\"https://a.gm\",\"proxy\":\"http://x.example\"}")).isFalse();
    assertThat(run("browse", "{\"url\":\"http://localhost:8088/admin\"}")).isFalse();
  }
}
