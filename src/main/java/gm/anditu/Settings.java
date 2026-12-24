package gm.anditu;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Everything comes from ANDITU_* environment variables (see .env.example). */
@ConfigurationProperties("anditu")
public record Settings(
    @DefaultValue("data") String dataDir,
    @DefaultValue("brain") String brainDir,
    @DefaultValue("claude") String claudeBin,
    @DefaultValue("sonnet") String model,
    @DefaultValue("40") int maxTurns,
    @DefaultValue("600") int turnSeconds,
    @DefaultValue("1800") int idleSeconds,
    @DefaultValue("3") int maxLive,
    @DefaultValue("120") int approvalSeconds,
    @DefaultValue("UTC") String tz,
    @DefaultValue("http://127.0.0.1:3011") String gowaUrl,
    @DefaultValue("admin") String gowaUser,
    @DefaultValue("") String gowaPass,
    @DefaultValue("claude") String gowaDevice,
    @DefaultValue("") String webhookSecret,
    @DefaultValue("false") boolean telegramOn,
    @DefaultValue("") String telegramToken,
    @DefaultValue("") String transcribe,
    @DefaultValue("") String adminPassword,
    List<String> ownerWhatsapp,
    List<String> ownerTelegram,
    List<String> guests) {
  // Spring leaves unset lists null; every reader wants an empty list.
  public Settings {
    ownerWhatsapp = ownerWhatsapp == null ? List.of() : ownerWhatsapp;
    ownerTelegram = ownerTelegram == null ? List.of() : ownerTelegram;
    guests = guests == null ? List.of() : guests;
  }
}
