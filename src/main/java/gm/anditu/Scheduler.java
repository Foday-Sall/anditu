package gm.anditu;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Fires due tasks through the normal pipeline, so the answer goes to the task's own reply channel. */
@Component
class Scheduler {
  private final Tasks tasks;
  private final Agent agent;

  Scheduler(Tasks tasks, Agent agent) {
    this.tasks = tasks;
    this.agent = agent;
  }

  @Scheduled(fixedDelay = 5000)
  void tick() {
    long now = System.currentTimeMillis();
    for (Tasks.Task t : tasks.due(now)) {
      // queue first, then move the task on: the dedupe key makes a crash between the two harmless
      agent.submit(new Inbound(t.channel(), t.chatId(), "scheduler", "scheduler", true, "[scheduled task] " + t.prompt()),
          "task:" + t.id() + ":" + t.runAt());
      tasks.advance(t, now);
    }
  }
}
