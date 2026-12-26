package gm.anditu.telegram;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import gm.anditu.agent.Agent;
import gm.anditu.people.Access;
import gm.anditu.safety.Approvals;
import gm.anditu.util.Web;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** A tapped Yes, Always or No counts only from an admin, on the newest question. */
class TelegramButtonTest {
  private final Telegram telegram = mock(Telegram.class);
  private final Access access = mock(Access.class);
  private final Agent agent = mock(Agent.class);
  private final Approvals approvals = mock(Approvals.class);
  private final TelegramPoller poller = new TelegramPoller(telegram, access, agent, approvals);

  private void tap(String from, String chat, long message, String data) throws Exception {
    poller.handle(Web.JSON.readTree("{\"update_id\":1,\"callback_query\":{\"id\":\"q\",\"data\":\"" + data + "\",\"from\":{\"id\":" + from
        + "},\"message\":{\"message_id\":" + message + ",\"chat\":{\"id\":" + chat + ",\"type\":\"private\"}}}}"));
  }

  @Test
  void onlyAnAdminOnTheNewestQuestion() throws Exception {
    when(access.owners("telegram")).thenReturn(Set.of("555"));
    when(telegram.takeAnswer("555", 7)).thenReturn(true);

    tap("666", "666", 7, "yes"); // not an admin
    tap("666", "555", 7, "yes"); // someone else in the chat
    tap("555", "555", 7, "delete everything"); // not one of the buttons
    tap("555", "555", 6, "yes"); // an old question
    verify(approvals, never()).tap(any());

    tap("555", "555", 7, "yes");
    verify(approvals, times(1)).tap(any());
    verify(agent, never()).submit(any(), any()); // a tap is never a new message to Claude
  }
}
