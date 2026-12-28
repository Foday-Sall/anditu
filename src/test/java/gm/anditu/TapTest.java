package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import gm.anditu.chat.Channel;
import gm.anditu.chat.Inbound;
import gm.anditu.memory.Db;
import gm.anditu.safety.Approvals;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** A tapped button answers at once, and only a question that is really waiting. */
class TapTest {
  private static Inbound owner(String text) {
    return new Inbound("telegram", "555", "555", "Boss", true, text);
  }

  @Test
  void aQuickTapCountsAndAnOldOneDoesNothing() throws Exception {
    Channel telegram = mock(Channel.class);
    when(telegram.name()).thenReturn("telegram");
    Settings settings = mock(Settings.class);
    when(settings.approvalSeconds()).thenReturn(10);
    Approvals approvals = new Approvals(List.of(telegram), settings, mock(Db.class));
    approvals.yesDelayMillis = 60_000;
    approvals.begin("telegram:555", owner("do it"));

    assertThat(approvals.tap(owner("yes"))).isFalse(); // nothing is waiting
    var answer = CompletableFuture.supplyAsync(() -> approvals.ask("telegram:555", "Delete a file"));
    verify(telegram, timeout(3000)).send(any(), any());
    assertThat(approvals.tap(owner("always"))).isFalse(); // this one is asked every time
    assertThat(approvals.tap(owner("yes"))).isTrue();
    assertThat(answer.get(3, TimeUnit.SECONDS)).isTrue();
    assertThat(approvals.tap(owner("yes"))).isFalse(); // already answered
  }
}
