package dev.hwei.task;

import dev.hwei.events.EventHub;
import dev.hwei.events.HweiEvent;
import dev.hwei.task.TaskService.TaskView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Envoie les rappels échus à l'appli PC. Un rappel n'est marqué « envoyé » que s'il a été remis
 * à au moins une appli connectée : PC éteint, il partira dès la reconnexion au lieu d'être perdu.
 */
@Component
class ReminderScheduler {

    private static final Logger log = LoggerFactory.getLogger(ReminderScheduler.class);
    static final int BATCH = 50;

    private final TaskService tasks;
    private final EventHub hub;

    ReminderScheduler(TaskService tasks, EventHub hub) {
        this.tasks = tasks;
        this.hub = hub;
    }

    @Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT10S")
    void sendDueReminders() {
        if (hub.subscriberCount() == 0) {
            return;
        }
        for (TaskView task : tasks.dueReminders(BATCH)) {
            if (hub.broadcast(new HweiEvent("reminder", task)) > 0) {
                tasks.markReminded(task.id());
                log.info("Rappel envoyé pour la tâche {}", task.id());
            }
        }
    }
}
