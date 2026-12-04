package dev.hwei.google;

import dev.hwei.config.HweiProperties;
import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;

/** Google Agenda (calendrier principal). */
@Component
public class CalendarClient {

    static final int MAX_EVENTS = 100;
    private static final DateTimeFormatter LOCAL_DATE_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
    /** Identifiant d'événement Google : lettres, chiffres, « _ » et « - » ; jamais « / », « . » ni « ? ». */
    private static final Pattern EVENT_ID = Pattern.compile("[A-Za-z0-9_-]{1,1024}");

    private final GoogleApi api;
    private final String baseUrl;

    CalendarClient(GoogleApi api, HweiProperties properties) {
        this.api = api;
        this.baseUrl = properties.google().calendarApiUrl();
    }

    /**
     * @param start nul si l'événement dure toute la journée ({@code allDayStart} est alors renseigné)
     */
    public record Event(String id, String title, ZonedDateTime start, ZonedDateTime end, LocalDate allDayStart,
                        LocalDate allDayEnd, String location, String description, String link) {
    }

    public record NewEvent(String title, LocalDateTime start, LocalDateTime end, boolean allDay,
                           String location, String description) {
    }

    public List<Event> list(ZonedDateTime from, ZonedDateTime to, String query, int max) {
        // Les valeurs passent en variables : elles sont encodées en entier (le « + » d'un décalage horaire,
        // les accolades d'une recherche), au lieu d'être lues comme un gabarit d'URI.
        var values = new LinkedHashMap<String, Object>();
        values.put("timeMin", from.toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        values.put("timeMax", to.toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        values.put("timeZone", from.getZone().getId());
        var uri = UriComponentsBuilder.fromUriString(baseUrl)
                .path("/calendars/primary/events")
                .queryParam("timeMin", "{timeMin}")
                .queryParam("timeMax", "{timeMax}")
                .queryParam("singleEvents", true)
                .queryParam("orderBy", "startTime")
                .queryParam("maxResults", Math.clamp(max, 1, MAX_EVENTS))
                .queryParam("timeZone", "{timeZone}");
        if (query != null && !query.isBlank()) {
            uri.queryParam("q", "{q}");
            values.put("q", query);
        }
        JsonNode body = api.get(uri.encode().buildAndExpand(values).toUri());
        List<Event> events = new ArrayList<>();
        for (JsonNode item : body.path("items")) {
            if ("cancelled".equals(item.path("status").asString(""))) {
                continue;
            }
            events.add(toEvent(item, from.getZone()));
        }
        return events;
    }

    public Event create(NewEvent event, ZoneId zone) {
        var body = new LinkedHashMap<String, Object>();
        body.put("summary", event.title());
        if (event.location() != null) {
            body.put("location", event.location());
        }
        if (event.description() != null) {
            body.put("description", event.description());
        }
        if (event.allDay()) {
            // Pour Google, la date de fin d'un événement « journée entière » est exclusive.
            body.put("start", Map.of("date", event.start().toLocalDate().toString()));
            body.put("end", Map.of("date", event.end().toLocalDate().plusDays(1).toString()));
        } else {
            // Secondes toujours écrites (RFC 3339) : LocalDateTime.toString() les omet quand elles valent 0.
            body.put("start", Map.of("dateTime", event.start().format(LOCAL_DATE_TIME), "timeZone", zone.getId()));
            body.put("end", Map.of("dateTime", event.end().format(LOCAL_DATE_TIME), "timeZone", zone.getId()));
        }
        return toEvent(api.post(eventsUri(null), body), zone);
    }

    /** Relit un événement par son identifiant (pour montrer son vrai titre avant de le supprimer). */
    public Event get(String eventId, ZoneId zone) {
        if (!isEventId(eventId)) {
            throw new IllegalArgumentException("Identifiant d'événement invalide");
        }
        JsonNode item = api.get(eventsUri(eventId));
        if ("cancelled".equals(item.path("status").asString(""))) {
            throw new GoogleApiException("Cet événement a déjà été supprimé", 410);
        }
        return toEvent(item, zone);
    }

    public void delete(String eventId) {
        if (!isEventId(eventId)) {
            throw new IllegalArgumentException("Identifiant d'événement invalide");
        }
        api.delete(eventsUri(eventId));
    }

    public static boolean isEventId(String eventId) {
        return eventId != null && EVENT_ID.matcher(eventId).matches();
    }

    private URI eventsUri(String eventId) {
        var builder = UriComponentsBuilder.fromUriString(baseUrl).path("/calendars/primary/events");
        if (eventId != null) {
            builder.pathSegment(eventId);
        }
        return builder.encode().build().toUri();
    }

    private static Event toEvent(JsonNode item, ZoneId zone) {
        JsonNode start = item.path("start");
        JsonNode end = item.path("end");
        ZonedDateTime startTime = dateTime(start, zone);
        ZonedDateTime endTime = dateTime(end, zone);
        LocalDate allDayStart = startTime == null ? date(start) : null;
        LocalDate allDayEnd = endTime == null && date(end) != null ? date(end).minusDays(1) : null;
        return new Event(item.path("id").asString(""), item.path("summary").asString("(sans titre)"),
                startTime, endTime, allDayStart, allDayEnd,
                item.path("location").asString(null), item.path("description").asString(null),
                item.path("htmlLink").asString(null));
    }

    private static ZonedDateTime dateTime(JsonNode node, ZoneId zone) {
        String value = node.path("dateTime").asString(null);
        return value == null ? null : OffsetDateTime.parse(value).atZoneSameInstant(zone);
    }

    private static LocalDate date(JsonNode node) {
        String value = node.path("date").asString(null);
        return value == null ? null : LocalDate.parse(value);
    }
}
