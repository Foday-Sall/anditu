package gm.anditu.safety;

import java.util.Map;

/** The gate's answer to Claude Code: may this tool run, and why. */
public record Verdict(boolean allow, String why) {
  public static Verdict yes(String why) {
    return new Verdict(true, why);
  }

  public static Verdict no(String why) {
    return new Verdict(false, why);
  }

  public static Verdict owner(boolean approved) {
    return approved ? yes("owner approved") : no("owner did not approve");
  }

  public Map<String, Object> toHook() {
    return Map.of("hookSpecificOutput", Map.of("hookEventName", "PreToolUse",
        "permissionDecision", allow ? "allow" : "deny", "permissionDecisionReason", why));
  }
}
