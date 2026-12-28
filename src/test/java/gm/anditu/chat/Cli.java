package gm.anditu.chat;

import org.springframework.stereotype.Component;

/** A silent channel for tests. */
@Component
public class Cli implements Channel {
  public String name() {
    return "cli";
  }

  public void send(String chatId, String text) {}
}
