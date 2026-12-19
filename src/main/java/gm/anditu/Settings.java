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
    @DefaultValue("120") int approvalSeconds,
    @DefaultValue("UTC") String tz,
    @DefaultValue("http://127.0.0.1:3011") String gowaUrl,
    @DefaultValue("admin") String gowaUser,
    @DefaultValue("") String gowaPass,
    @DefaultValue("claude") String gowaDevice,
    @DefaultValue("") String webhookSecret,
    @DefaultValue("") String telegramToken,
    List<String> ownerWhatsapp,
    List<String> ownerTelegram,
    List<String> guests) {}
