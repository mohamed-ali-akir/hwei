package dev.hwei.demo;

import dev.hwei.memory.MemoryCategory;
import dev.hwei.memory.MemoryService;
import dev.hwei.task.TaskService;
import dev.hwei.task.TaskService.TaskDraft;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Données fictives du mode démo, posées au démarrage puis remises à zéro régulièrement
 * ({@code HWEI_DEMO_RESET_INTERVAL}, une heure par défaut) : tâches, souvenirs, agenda et boîte mail.
 * Ne vide que la base {@value DemoGuard#DATABASE}, vérifiée par {@link DemoGuard} avant tout.
 */
@Component
@Profile("demo")
class DemoData {

    private static final Logger log = LoggerFactory.getLogger(DemoData.class);
    /** Tables vidées à chaque remise à zéro (l'historique Flyway n'est jamais touché). */
    static final String TRUNCATE = "TRUNCATE TABLE message, pending_action, llm_usage, conversation, task, "
            + "memory_fact, google_account";

    private final JdbcTemplate jdbc;
    private final TaskService tasks;
    private final MemoryService memory;
    private final DemoCalendar calendar;
    private final DemoMailbox mailbox;
    private final Clock clock;

    /** @param guard injecté pour que les verrous de la démo soient vérifiés avant la première remise à zéro */
    DemoData(DemoGuard guard, JdbcTemplate jdbc, TaskService tasks, MemoryService memory, DemoCalendar calendar,
             DemoMailbox mailbox, Clock clock) {
        this.jdbc = jdbc;
        this.tasks = tasks;
        this.memory = memory;
        this.calendar = calendar;
        this.mailbox = mailbox;
        this.clock = clock;
    }

    @EventListener(ApplicationReadyEvent.class)
    void atStartup() {
        reset();
    }

    @Scheduled(initialDelayString = "${HWEI_DEMO_RESET_INTERVAL:PT1H}", fixedDelayString = "${HWEI_DEMO_RESET_INTERVAL:PT1H}")
    void periodically() {
        reset();
    }

    synchronized void reset() {
        jdbc.execute(TRUNCATE);
        calendar.reset();
        mailbox.reset();
        LocalDate today = LocalDate.now(clock);
        task("Préparer la présentation du projet Hwei", "Pour l'entretien de 14 h : 5 minutes, une démo, une question.",
                at(today, 13, 0), null);
        task("Signer et rapporter la convention de stage", null, at(today, 17, 0), null);
        task("Réviser le SQL (jointures et sous-requêtes)", "Exercices 4 à 7 du TD.", at(today.plusDays(1), 18, 0),
                at(today.plusDays(1), 17, 30));
        task("Rendre les livres à la médiathèque", null, at(today.plusDays(3), 18, 0), null);
        task("Lire le sujet de l'épreuve blanche E5", null, null, null);
        var done = tasks.create(new TaskDraft("Installer Docker et lancer la démo", null, null, null));
        tasks.complete(done.id());
        memory.remember("Je suis étudiant en BTS SIO, option SLAM.", MemoryCategory.ETUDES);
        memory.remember("Je préfère des réponses courtes et concrètes.", MemoryCategory.PREFERENCE);
        memory.remember("Karim est mon binôme pour les TP.", MemoryCategory.PERSONNE);
        memory.remember("Mon projet personnel s'appelle Hwei : un assistant PC et iPhone.", MemoryCategory.PROJET);
        log.info("Démo remise à zéro : données fictives rechargées");
    }

    private void task(String title, String notes, Instant dueAt, Instant remindAt) {
        tasks.create(new TaskDraft(title, notes, dueAt, remindAt));
    }

    private Instant at(LocalDate day, int hour, int minute) {
        return day.atTime(LocalTime.of(hour, minute)).atZone(clock.getZone()).toInstant();
    }
}
