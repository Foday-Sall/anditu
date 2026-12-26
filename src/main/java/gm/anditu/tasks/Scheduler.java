package gm.anditu.tasks;

import gm.anditu.agent.Agent;
import gm.anditu.chat.Inbound;
import gm.anditu.people.Access;
import gm.anditu.people.Contacts;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs tasks when they are due. */
@Component
public class Scheduler {
  private final Tasks tasks;
  private final Agent agent;

  private final Contacts contacts;
  private final Access access;

  public Scheduler(Tasks tasks, Agent agent, Contacts contacts, Access access) {
    this.access = access;
    this.contacts = contacts;
    this.tasks = tasks;
    this.agent = agent;
  }

  @Scheduled(fixedDelay = 5000)
  public void tick() {
    long now = System.currentTimeMillis();
    for (Tasks.Task t : tasks.due(now)) {
      if ("send".equals(t.channel())) {
        // move the task on first, so a crash never sends the message twice
        tasks.advance(t, now);
        contacts.sendScheduled(t.chatId(), t.prompt());
        continue;
      }
      if (!access.isOwner(t.channel(), t.chatId())) {
        tasks.cancel(t.id());
        continue;
      }
      // queue first: the dedupe key makes a crash here harmless
      agent.submit(new Inbound(t.channel(), t.chatId(), "scheduler", "scheduler", true, (t.quiet() ? Inbound.ASKED : "[scheduled task] ") + t.prompt()),
          "task:" + t.id() + ":" + t.runAt());
      tasks.advance(t, now);
    }
  }
}
