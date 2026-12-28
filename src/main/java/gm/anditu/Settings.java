package gm.anditu;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Settings from ANDITU_* variables (see .env.example). */
@ConfigurationProperties("anditu")
public record Settings(
    @DefaultValue("data") String dataDir,
    @DefaultValue("brain") String brainDir,
    @DefaultValue("claude") String claudeBin,
    @DefaultValue("sonnet") String model,
    @DefaultValue("100") int maxTurns,
    @DefaultValue("600") int turnSeconds,
    @DefaultValue("1800") int jobSeconds,
    @DefaultValue("1800") int idleSeconds,
    @DefaultValue("3") int maxLive,
    @DefaultValue("300") int approvalSeconds,
    @DefaultValue("2000") long yesDelayMillis,
    @DefaultValue("30") int guestPerHour,
    @DefaultValue("UTC") String tz,
    @DefaultValue("http://127.0.0.1:3011") String gowaUrl,
    @DefaultValue("admin") String gowaUser,
    @DefaultValue("") String gowaPass,
    @DefaultValue("claude") String gowaDevice,
    @DefaultValue("") String webhookSecret,
    @DefaultValue("") String telegramToken,
    @DefaultValue("") String transcribe,
    @DefaultValue("") String adminPassword,
    @DefaultValue("cloudflared") String cloudflared,
    @DefaultValue("reader/bin/python") String readerPython,
    List<String> ownerWhatsapp,
    List<String> ownerTelegram,
    List<String> guests) {
  public Settings {
    ownerWhatsapp = ownerWhatsapp == null ? List.of() : ownerWhatsapp;
    ownerTelegram = ownerTelegram == null ? List.of() : ownerTelegram;
    guests = guests == null ? List.of() : guests;
  }
}
