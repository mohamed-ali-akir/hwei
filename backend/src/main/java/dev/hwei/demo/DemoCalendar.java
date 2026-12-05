package dev.hwei.demo;

import dev.hwei.google.CalendarClient;
import dev.hwei.google.GoogleApiException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Agenda fictif du mode démo, en mémoire, calé sur la date du jour : aucun appel à Google.
 * Les créations et suppressions confirmées modifient seulement cette liste, remise à zéro avec la démo.
 */
@Component
@Profile("demo")
public final class DemoCalendar implements CalendarClient {

    private static final Logger log = LoggerFactory.getLogger(DemoCalendar.class);
    /** Plafond d'événements : la démo ne doit pas grossir sans fin. */
    static final int MAX_STORED = 200;

    private final Clock clock;
    private final AtomicInteger nextId = new AtomicInteger(1);
    private final List<Event> events = new ArrayList<>();

    DemoCalendar(Clock clock) {
        this.clock = clock;
        reset();
    }

    /** Remet l'agenda dans son état de départ, relatif à aujourd'hui. */
    public synchronized void reset() {
        events.clear();
        nextId.set(1);
        ZoneId zone = clock.getZone();
        LocalDate today = LocalDate.now(clock);
        timed(today, 9, 30, 11, 30, "Cours de développement web (SLAM)", "Salle B204", null, zone);
        timed(today, 14, 0, 14, 45, "Entretien de stage : Agence Pixel Nord", "Visio",
                "Entretien fictif de la démo. Préparer la présentation du projet Hwei.", zone);
        timed(today, 18, 30, 19, 30, "Futsal avec l'équipe", "Gymnase du centre", null, zone);
        timed(today.plusDays(1), 10, 0, 12, 0, "Révisions BTS : bloc 2", "Médiathèque", null, zone);
        allDay(today.plusDays(1), "Journée portes ouvertes du lycée", "Lycée");
        timed(today.plusDays(2), 16, 0, 17, 0, "Point projet avec le tuteur", "Bureau 12",
                "Montrer l'avancement de l'appli et la démo.", zone);
        timed(today.plusDays(4), 8, 30, 12, 30, "Épreuve blanche E5", "Salle A101", null, zone);
    }

    private void timed(LocalDate day, int startHour, int startMinute, int endHour, int endMinute, String title,
                       String location, String description, ZoneId zone) {
        events.add(new Event(newId(), title, day.atTime(LocalTime.of(startHour, startMinute)).atZone(zone),
                day.atTime(LocalTime.of(endHour, endMinute)).atZone(zone), null, null, location, description, null));
    }

    private void allDay(LocalDate day, String title, String location) {
        events.add(new Event(newId(), title, null, null, day, day, location, null, null));
    }

    private String newId() {
        return "demo" + nextId.getAndIncrement();
    }

    @Override
    public synchronized List<Event> list(ZonedDateTime from, ZonedDateTime to, String query, int max) {
        String needle = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        return events.stream()
                .filter(e -> overlaps(e, from, to))
                .filter(e -> needle.isEmpty() || contains(e, needle))
                .sorted(Comparator.comparing((Event e) -> start(e, from.getZone())))
                .limit(Math.clamp(max, 1, MAX_EVENTS))
                .map(e -> inZone(e, from.getZone()))
                .toList();
    }

    @Override
    public synchronized Event create(NewEvent event, ZoneId zone) {
        if (events.size() >= MAX_STORED) {
            throw new GoogleApiException("L'agenda de démonstration est plein : il sera remis à zéro bientôt.", 429);
        }
        Event created = event.allDay()
                ? new Event(newId(), event.title(), null, null, event.start().toLocalDate(), event.end().toLocalDate(),
                        event.location(), event.description(), null)
                : new Event(newId(), event.title(), event.start().atZone(zone), event.end().atZone(zone), null, null,
                        event.location(), event.description(), null);
        events.add(created);
        log.info("Démo : événement ajouté à l'agenda fictif (aucun appel à Google)");
        return created;
    }

    @Override
    public synchronized Event get(String eventId, ZoneId zone) {
        if (!CalendarClient.isEventId(eventId)) {
            throw new IllegalArgumentException("Identifiant d'événement invalide");
        }
        return events.stream().filter(e -> e.id().equals(eventId)).findFirst()
                .map(e -> inZone(e, zone))
                .orElseThrow(() -> new GoogleApiException("Élément introuvable dans l'agenda de démonstration", 404));
    }

    @Override
    public synchronized void delete(String eventId) {
        if (!CalendarClient.isEventId(eventId)) {
            throw new IllegalArgumentException("Identifiant d'événement invalide");
        }
        if (!events.removeIf(e -> e.id().equals(eventId))) {
            throw new GoogleApiException("Élément introuvable dans l'agenda de démonstration", 404);
        }
    }

    private static boolean overlaps(Event e, ZonedDateTime from, ZonedDateTime to) {
        if (e.start() != null) {
            return e.start().isBefore(to) && e.end().isAfter(from);
        }
        ZonedDateTime dayStart = e.allDayStart().atStartOfDay(from.getZone());
        ZonedDateTime dayEnd = e.allDayEnd().plusDays(1).atStartOfDay(from.getZone());
        return dayStart.isBefore(to) && dayEnd.isAfter(from);
    }

    private static boolean contains(Event e, String needle) {
        return e.title().toLowerCase(Locale.ROOT).contains(needle)
                || (e.location() != null && e.location().toLowerCase(Locale.ROOT).contains(needle))
                || (e.description() != null && e.description().toLowerCase(Locale.ROOT).contains(needle));
    }

    private static ZonedDateTime start(Event e, ZoneId zone) {
        return e.start() != null ? e.start() : e.allDayStart().atStartOfDay(zone);
    }

    private static Event inZone(Event e, ZoneId zone) {
        if (e.start() == null) {
            return e;
        }
        return new Event(e.id(), e.title(), e.start().withZoneSameInstant(zone), e.end().withZoneSameInstant(zone),
                null, null, e.location(), e.description(), e.link());
    }
}
