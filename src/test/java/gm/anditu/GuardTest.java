package gm.anditu;

import static org.assertj.core.api.Assertions.assertThat;

import gm.anditu.safety.Guard;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;

class GuardTest {
  @Test
  void hidesTokenShapes() {
    String out = Guard.redact("use ghp_abcdefghijklmnopqrstuvwxyz0123 now", List.of());
    assertThat(out).doesNotContain("ghp_").contains("[redacted]");
  }

  @Test
  void hidesGivenValuesAndTheirBase64() {
    String phone = "2207654321";
    String b64 = Base64.getEncoder().encodeToString(phone.getBytes(StandardCharsets.UTF_8));
    String out = Guard.redact("number " + phone + " encoded " + b64, List.of(phone));
    assertThat(out).doesNotContain(phone).doesNotContain(b64);
  }

  @Test
  void leavesNormalTextAlone() {
    assertThat(Guard.redact("Deployed to port 8088, all good", List.of())).isEqualTo("Deployed to port 8088, all good");
  }
}
