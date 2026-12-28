package gm.anditu.memory;

import gm.anditu.agent.Review;
import gm.anditu.people.Contacts;
import gm.anditu.safety.Guard;
import gm.anditu.safety.Hidden;
import gm.anditu.safety.Secret;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** How Claude saves what it learned: notes and skills. */
@RestController
public class LearnedApi {
  private final Secret secret;
  private final Learned learned;
  private final Review review;
  private final Contacts contacts;
  private final Hidden hidden;

  public LearnedApi(Secret secret, Learned learned, Review review, Contacts contacts, Hidden hidden) {
    this.secret = secret;
    this.learned = learned;
    this.review = review;
    this.contacts = contacts;
    this.hidden = hidden;
  }

  // saved without asking, so the owner is told each time and can /forget it
  @PostMapping("/self/note")
  public String note(@RequestHeader(value = "X-Secret", required = false) String sec, @RequestParam String file,
      @RequestParam(defaultValue = "add") String action, @RequestParam(defaultValue = "") String text,
      @RequestParam(defaultValue = "") String old) {
    secret.check(sec);
    if (Guard.holdsKey(text, hidden.values())) return "not saved: keys and passwords are never remembered";
    try {
      learned.note(file, action, text, old);
    } catch (IllegalArgumentException e) {
      return "not saved: " + e.getMessage();
    }
    tell("remove".equals(action) ? "Forgot: " + old : "Noted: " + text);
    return "saved, " + learned.usage(file);
  }

  @PostMapping("/self/skill")
  public String skill(@RequestHeader(value = "X-Secret", required = false) String sec, @RequestParam String name,
      @RequestParam(value = "when", defaultValue = "") String use, @RequestParam(defaultValue = "") String steps,
      @RequestParam(defaultValue = "save") String action, @RequestParam(defaultValue = "") String old,
      @RequestParam(value = "new", defaultValue = "") String with) {
    secret.check(sec);
    if (Guard.holdsKey(use + "\n" + steps + "\n" + with, hidden.values())) return "not saved: keys and passwords are never remembered";
    try {
      if ("patch".equals(action)) learned.patch(name, old, with);
      else learned.skill(name, use, steps);
    } catch (IllegalArgumentException e) {
      return "not saved: " + e.getMessage();
    }
    review.skillSaved();
    tell(("patch".equals(action) ? "Improved a skill: " : "Saved a skill: ") + name);
    return "saved";
  }

  @PostMapping("/self/show")
  public String show(@RequestHeader(value = "X-Secret", required = false) String sec, @RequestParam String name) {
    secret.check(sec);
    try {
      String skill = learned.use(name);
      return skill.isEmpty() ? "no such skill" : skill;
    } catch (IllegalArgumentException e) {
      return e.getMessage();
    }
  }

  private void tell(String news) {
    Thread.startVirtualThread(() -> contacts.tellOwner(news.length() > 200 ? news.substring(0, 200) + "..." : news));
  }
}
