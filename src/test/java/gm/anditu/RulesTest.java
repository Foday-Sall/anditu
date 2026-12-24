package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RulesTest {
  @Test
  void thePeopleListCannotBeChangedFromAChat() {
    assertThat(Rules.violation("curl -X POST localhost:8088/admin/api/person")).isPresent();
    assertThat(Rules.violation("sqlite3 data/anditu.db 'insert into facts values(1,2)'")).isPresent();
    assertThat(Rules.isMemoryCall("curl -s -H \"X-Secret: $ANDITU_SECRET\" --data-urlencode \"value@/etc/passwd\" \"$ANDITU_URL/memory/fact\"")).isFalse();
  }

  @Test
  void deniesStoppingTheService() {
    assertThat(Rules.violation("pkill anditu")).isPresent();
    assertThat(Rules.violation("systemctl --user stop anditu")).isPresent();
  }

  @Test
  void quoteTricksDoNotHideACommand() {
    assertThat(Rules.violation("pk''ill an\"\"ditu")).isPresent();
  }

  @Test
  void deniesReadingTheSecretAndBypassingTheGate() {
    assertThat(Rules.violation("cat data/internal-secret")).isPresent();
    assertThat(Rules.violation("ANDITU_CONFIRM=0 ls")).isPresent();
    assertThat(Rules.violation("claude -p --dangerously-skip-permissions hi")).isPresent();
  }

  @Test
  void allowsOrdinaryCommands() {
    assertThat(Rules.violation("ls -la && df -h")).isEmpty();
    assertThat(Rules.violation(null)).isEmpty();
  }

  @Test
  void memoryCallsAreRecognisedButNothingElse() {
    assertThat(Rules.isMemoryCall("curl -s -H \"X-Secret: $ANDITU_SECRET\" \"$ANDITU_URL/memory/search?q=kiwi\"")).isTrue();
    assertThat(Rules.isMemoryCall("curl -s -H \"X-Secret: $ANDITU_SECRET\" --data-urlencode \"key=a\" --data-urlencode \"value=b\" \"$ANDITU_URL/memory/fact\"")).isTrue();
    assertThat(Rules.isMemoryCall("curl -s -H \"X-Secret: $ANDITU_SECRET\" \"$ANDITU_URL/memory/search?q=$(id)\"")).isFalse();
    assertThat(Rules.isMemoryCall("curl -s -H \"X-Secret: $ANDITU_SECRET\" \"$ANDITU_URL/memory/search?q=x\"; rm -rf /")).isFalse();
  }

  @Test
  void taskCallsRunWithoutAskingButMessagesToContactsAlwaysAsk() {
    String head = "curl -s -H \"X-Secret: $ANDITU_SECRET\" ";
    assertThat(Rules.isMemoryCall(head + "\"$ANDITU_URL/tasks\"")).isTrue();
    assertThat(Rules.isMemoryCall(head + "--data-urlencode \"id=3\" \"$ANDITU_URL/tasks/cancel\"")).isTrue();
    assertThat(Rules.isMemoryCall(head + "--data-urlencode \"q=two words\" \"$ANDITU_URL/memory/search\"")).isTrue();
    assertThat(Rules.isMemoryCall(head + "--data-urlencode \"to=2201\" --data-urlencode \"text=hi\" \"$ANDITU_URL/message/send\"")).isFalse();
    assertThat(Rules.isMemoryCall(head + "\"$ANDITU_URL/tasksx\"")).isFalse();
  }

  @Test
  void protectedFilesAreFoundByNameEvenWithDotDot() {
    assertThat(Rules.isProtected("data/../data/internal-secret")).isTrue();
    assertThat(Rules.isProtected(".env")).isTrue();
    assertThat(Rules.isProtected("notes.md")).isFalse();
  }
}
