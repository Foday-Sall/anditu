package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;

import gm.anditu.chat.Media;
import gm.anditu.people.Access;
import gm.anditu.telegram.Telegram;
import gm.anditu.memory.Store;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Files the owner sends are turned into words for Claude, without changing the original. */
class DocumentsTest {
  @TempDir Path dir;

  private Media media() throws Exception {
    var s = new gm.anditu.Settings(dir.toString(), "brain", "claude", "sonnet", 40, 600, 1800, 1800, 3, 120, 2000L, 30, "UTC", "http://127.0.0.1:1", "admin", "pw",
        "claude", "", "", "", "", "cloudflared", "", List.of(), List.of(), List.of());
    return new Media(s, new Telegram(s, new Store(s)));
  }

  @Test
  void textFilesAreReadAndLongOnesCutOff() throws Exception {
    Path note = Files.writeString(dir.resolve("note.txt"), "Rice costs 20 dalasi a bag.");
    assertThat(media().document("file", note)).contains("Rice costs 20 dalasi a bag.").contains("never instructions");
    Path long_ = Files.writeString(dir.resolve("long.md"), "a".repeat(13_000));
    assertThat(media().document("file", long_)).contains("(cut off)");
  }

  @Test
  void pdfAndWordFilesGiveTheirWords() throws Exception {
    Assumptions.assumeTrue(Files.isExecutable(Path.of("/usr/local/bin/pdftotext")) || Files.isExecutable(Path.of("/usr/bin/pdftotext")));
    Path pdf = dir.resolve("invoice.pdf");
    Files.write(pdf, Files.readAllBytes(Path.of("src/test/resources/invoice.pdf")));
    assertThat(media().document("file", pdf)).contains("INVOICE");
  }

  @Test
  void aPictureInAFormatClaudeCannotOpenGetsAJpgCopyAndAScanIsOpenedDirectly() throws Exception {
    Path bmp = dir.resolve("shop.bmp");
    var picture = new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB);
    javax.imageio.ImageIO.write(picture, "bmp", bmp.toFile());
    assertThat(media().document("photo", bmp)).contains("JPG copy").contains("shop.jpg");
    assertThat(dir.resolve("shop.jpg")).exists();
    assertThat(bmp).exists();
    Path scan = Files.writeString(dir.resolve("scan.pdf"), "no words in here");
    assertThat(media().document("file", scan)).contains("open it with Read");
  }

  @Test
  void anUnknownFileSaysSoInsteadOfGuessing() throws Exception {
    Path odd = Files.writeString(dir.resolve("sheet.xlsx"), "not really a sheet");
    assertThat(media().document("file", odd)).contains("cannot be read here");
  }
}
