package gm.anditu;

import org.springframework.stereotype.Component;

/** The local /internal/say endpoint: the reply is the HTTP response, so there is nothing to push. */
@Component
class Cli implements Channel {
  public String name() {
    return "cli";
  }

  public void send(String chatId, String text) {}
}
