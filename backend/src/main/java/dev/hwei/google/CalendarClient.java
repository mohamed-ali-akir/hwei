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
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;

/** Google Agenda (calendrier principal). */
@Component
public class CalendarClient {

    static final int MAX_EVENTS = 100;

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
        var uri = UriComponentsBuilder.fromUriString(baseUrl)
                .path("/calendars/primary/events")
                .queryParam("timeMin", from.toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
                .queryParam("timeMax", to.toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
                .queryParam("singleEvents", true)
                .queryParam("orderBy", "startTime")
                .queryParam("maxResults", Math.clamp(max, 1, MAX_EVENTS))
                .queryParam("timeZone", from.getZone().getId());
        if (query != null && !query.isBlank()) {
            uri.queryParam("q", query);
        }
        JsonNode body = api.get(uri.encode().build().toUri());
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
            body.put("start", Map.of("dateTime", event.start().toString(), "timeZone", zone.getId()));
            body.put("end", Map.of("dateTime", event.end().toString(), "timeZone", zone.getId()));
        }
        return toEvent(api.post(eventsUri(null), body), zone);
    }

    public void delete(String eventId) {
        api.delete(eventsUri(eventId));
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
