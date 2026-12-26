package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;

import gm.anditu.chat.Reply;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReplyTest {
  @TempDir Path dir;

  @Test
  void sendsOrdinaryFilesOnlyAndSwitchesApp() throws Exception {
    Files.writeString(dir.resolve("report.txt"), "hi");
    Files.writeString(dir.resolve(".env"), "SECRET=1");
    Files.createSymbolicLink(dir.resolve("innocent.txt"), dir.resolve(".env"));
    Reply r = Reply.parse("Here.\nFILE: report.txt\nFILE: innocent.txt\nFILE: /etc/passwd\nREPLY-ON: Telegram", "whatsapp", dir);
    assertThat(r.text()).isEqualTo("Here.");
    assertThat(r.channel()).isEqualTo("telegram");
    assertThat(r.files()).containsExactly(dir.resolve("report.txt").toRealPath());
    assertThat(r.refused()).containsExactly("innocent.txt", "/etc/passwd");
  }
}
