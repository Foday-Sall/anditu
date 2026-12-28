package gm.anditu.agent;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

/** Learns after the answer is sent: a throwaway copy of the conversation saves what is worth keeping. */
@Component
public class Review {
  private static final int MESSAGES = 10; // of the owner, between looks for notes
  private static final int STEPS = 10; // tools used, between looks for a skill

  private static final String NOTES = """
      Notes. Two places, one fact goes in one of them: "about" is who the owner is and how they want things done;
      "work" is facts about their server and projects. Save only what a message or a result above actually shows.
      Never guess their traits or mood, and do not turn a one-time request into a standing wish unless they said
      "always", "from now on" or "remember". Write facts ("Owner likes short answers"), not orders to yourself.
      """;
  private static final String SKILLS = """
      Skills. A skill is how to do a kind of job the way this owner wants it: the steps in order, the commands that
      worked, their wishes about the result, and each trap with why. If the owner corrected you, or a fix or method
      was found, update the skill that fits (patch it); make a new one only when none does, named for the kind of job,
      not for today's task. Do not save one-off tasks, missing programs, passing errors, "X does not work", or
      attempts that never succeeded.
      """;

  private final Claude claude;
  private final AtomicInteger messages = new AtomicInteger();
  private final AtomicInteger steps = new AtomicInteger();
  private final AtomicBoolean running = new AtomicBoolean();

  public Review(Claude claude) {
    this.claude = claude;
  }

  void step(String tool) {
    steps.incrementAndGet();
  }

  /** A skill was just saved, so the job is already written down. */
  public void skillSaved() {
    steps.set(0);
  }

  public void answered() {
    boolean notes = messages.incrementAndGet() >= MESSAGES;
    boolean skills = steps.get() >= STEPS;
    if (!(notes || skills) || !running.compareAndSet(false, true)) return;
    if (notes) messages.set(0);
    if (skills) steps.set(0);
    String ask = "This is a review, not a message from the owner: nobody reads your answer. Look back at the conversation above"
        + " and save what will help next time, with the self-improvement commands and nothing else. If nothing is worth it, do nothing.\n\n"
        + (notes ? NOTES : "") + (skills ? SKILLS : "");
    Thread.startVirtualThread(() -> {
      try {
        claude.review(ask);
      } finally {
        running.set(false);
      }
    });
  }
}
