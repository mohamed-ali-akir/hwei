package dev.hwei.google;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Agenda de l'utilisateur (calendrier principal).
 * Google Agenda en temps normal ({@link GoogleCalendarClient}) ; un agenda fictif en mémoire sous le profil {@code demo}.
 */
public interface CalendarClient {

    int MAX_EVENTS = 100;
    /** Identifiant d'événement Google : lettres, chiffres, « _ » et « - » ; jamais « / », « . » ni « ? ». */
    Pattern EVENT_ID = Pattern.compile("[A-Za-z0-9_-]{1,1024}");

    /**
     * @param start nul si l'événement dure toute la journée ({@code allDayStart} est alors renseigné)
     */
    record Event(String id, String title, ZonedDateTime start, ZonedDateTime end, LocalDate allDayStart,
                 LocalDate allDayEnd, String location, String description, String link) {
    }

    record NewEvent(String title, LocalDateTime start, LocalDateTime end, boolean allDay,
                    String location, String description) {
    }

    List<Event> list(ZonedDateTime from, ZonedDateTime to, String query, int max);

    Event create(NewEvent event, ZoneId zone);

    /** Relit un événement par son identifiant (pour montrer son vrai titre avant de le supprimer). */
    Event get(String eventId, ZoneId zone);

    void delete(String eventId);

    static boolean isEventId(String eventId) {
        return eventId != null && EVENT_ID.matcher(eventId).matches();
    }
}
