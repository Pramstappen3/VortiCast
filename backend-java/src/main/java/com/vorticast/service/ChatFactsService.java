package com.vorticast.service;

import com.vorticast.dto.response.PredictionComparisonResponse.ChangeAttribution;
import com.vorticast.dto.response.PredictionComparisonResponse.FactorChange;
import com.vorticast.entity.Observation;
import com.vorticast.entity.Prediction;
import com.vorticast.entity.SatelliteAnalysisRecord;
import com.vorticast.entity.Storm;
import com.vorticast.repository.ObservationRepository;
import com.vorticast.repository.PredictionRepository;
import com.vorticast.repository.SatelliteAnalysisRecordRepository;
import com.vorticast.repository.StormPeak;
import com.vorticast.repository.StormRepository;
import com.vorticast.util.GeospatialUtils;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Collects the stored facts that a chat question needs, as short readable lines. */
@Service
@Transactional(readOnly = true)
public class ChatFactsService {

    static final int MAX_STORMS = 3;
    private static final int TRACK_DAYS = 20;
    private static final int ACTIVE_HOURS = 48;
    private static final Pattern YEAR = Pattern.compile("\\b(19|20)\\d{2}\\b");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm 'UTC'", Locale.ENGLISH).withZone(ZoneOffset.UTC);
    private static final Map<String, String> BASINS = Map.of(
        "NI", "North Indian Ocean", "SI", "South Indian Ocean", "WP", "Western North Pacific",
        "EP", "Eastern North Pacific", "SP", "South Pacific", "NA", "North Atlantic", "SA", "South Atlantic");

    /** {@code named}: storms the question is about. {@code details}: their facts. {@code overview}: the whole database. */
    public record Facts(List<Storm> named, String details, String overview) {
    }

    private final StormRepository stormRepository;
    private final ObservationRepository observationRepository;
    private final PredictionRepository predictionRepository;
    private final SatelliteAnalysisRecordRepository analysisRepository;

    public ChatFactsService(
        StormRepository stormRepository,
        ObservationRepository observationRepository,
        PredictionRepository predictionRepository,
        SatelliteAnalysisRecordRepository analysisRepository
    ) {
        this.stormRepository = stormRepository;
        this.observationRepository = observationRepository;
        this.predictionRepository = predictionRepository;
        this.analysisRepository = analysisRepository;
    }

    /**
     * Storms named in the question come first. Without one, the question is taken as a follow-up on the storms
     * of the latest message that named any, and then on the storm open on the page.
     */
    public Facts collect(String question, List<String> earlierNewestFirst, Integer openStormId) {
        List<Storm> all = stormRepository.findAll();
        Map<Integer, Instant> lastSeen = new LinkedHashMap<>();
        for (Object[] row : observationRepository.findLastObservationTimes()) {
            lastSeen.put((Integer) row[0], (Instant) row[1]);
        }
        List<Storm> storms = named(question, all, lastSeen);
        for (String earlier : earlierNewestFirst) {
            if (!storms.isEmpty()) {
                break;
            }
            storms = named(earlier, all, lastSeen);
        }
        String heading = "STORMS IN THE QUESTION";
        if (storms.isEmpty() && openStormId != null) {
            storms = all.stream().filter(s -> s.getId().equals(openStormId)).toList();
            heading = "STORM OPEN ON THE PAGE (only relevant if the question is about \"this storm\" or \"it\")";
        }
        Map<Integer, StormPeak> peaks = all.isEmpty() ? Map.of()
            : observationRepository.findPeaks(all.stream().map(Storm::getId).toList()).stream()
                .collect(Collectors.toMap(StormPeak::stormId, Function.identity()));
        String details = storms.isEmpty() ? "" : heading + "\n"
            + storms.stream().map(s -> describe(s, peaks.get(s.getId()))).collect(Collectors.joining("\n"));
        return new Facts(storms, details, overview(all, lastSeen, peaks));
    }

    /** Stored storms whose name appears as a word, newest first. A year in the text picks between equal names. */
    static List<Storm> named(String text, List<Storm> all, Map<Integer, Instant> lastSeen) {
        String upper = text.toUpperCase(Locale.ROOT);
        List<Storm> found = all.stream()
            .filter(s -> mentions(upper, s))
            .sorted(Comparator.comparing((Storm s) -> lastSeen.getOrDefault(s.getId(), Instant.EPOCH)).reversed())
            .toList();
        Matcher year = YEAR.matcher(text);
        if (year.find()) {
            int wanted = Integer.parseInt(year.group());
            List<Storm> sameYear = found.stream().filter(s -> yearOf(s, lastSeen) == wanted).toList();
            if (!sameYear.isEmpty()) {
                found = sameYear;
            }
        }
        return found.stream().limit(MAX_STORMS).toList();
    }

    /** Whether the upper-case text has the storm's name as a word, without additions such as "Hurricane" or "(demo)". */
    static boolean mentions(String upper, Storm s) {
        String name = s.getName() == null ? "" : s.getName().toUpperCase(Locale.ROOT)
            .replaceAll("\\(.*?\\)", "").replaceAll("^\\s*(SUPER TYPHOON|HURRICANE|TYPHOON|CYCLONE|TROPICAL STORM)\\s+", "").trim();
        return name.length() > 2 && !name.equals("UNNAMED")
            && Pattern.compile("(?<![\\p{L}\\d])" + Pattern.quote(name) + "(?![\\p{L}\\d])").matcher(upper).find();
    }

    private static int yearOf(Storm s, Map<Integer, Instant> lastSeen) {
        Instant time = s.getStartTime() != null ? s.getStartTime() : lastSeen.get(s.getId());
        return time == null ? 0 : time.atZone(ZoneOffset.UTC).getYear();
    }

    private String describe(Storm storm, StormPeak peak) {
        List<Observation> track = observationRepository.findByStormIdOrderByTimestampUtcAsc(storm.getId());
        List<String> lines = new ArrayList<>();
        lines.add("%s (%s, %s)".formatted(title(storm), storm.getExternalId(), BASINS.getOrDefault(storm.getBasin(), storm.getBasin())));
        if (track.isEmpty()) {
            lines.add("- No observations stored.");
        } else {
            Observation last = track.getLast();
            lines.add("- Observed from %s to %s, %d observations.".formatted(
                TIME.format(track.getFirst().getTimestampUtc()), TIME.format(last.getTimestampUtc()), track.size()));
            lines.add("- Peak wind: %s. Lowest pressure: %s.".formatted(
                wind(peak == null ? null : peak.maxWindSpeedKts()), pressure(peak == null ? null : peak.minCentralPressureMb())));
            lines.add("- Last observation: %s, wind %s, pressure %s.".formatted(
                place(last.getLatitude(), last.getLongitude()), wind(last.getWindSpeedKts()), pressure(last.getCentralPressureMb())));
            lines.add("- Track, strongest observation of each day: " + daily(track).stream()
                .map(o -> "%s %s %s".formatted(TIME.format(o.getTimestampUtc()), place(o.getLatitude(), o.getLongitude()),
                    o.getWindSpeedKts() == null ? "wind not recorded" : Math.round(o.getWindSpeedKts()) + " kt"))
                .collect(Collectors.joining("; ")) + ".");
        }
        forecast(storm, track, lines);
        analysisRepository.findByStormIdOrderByCreatedAtUtcDesc(storm.getId()).stream()
            .filter(a -> "COMPLETED".equals(a.getStatus()) && a.getPredictedTNumber() != null)
            .findFirst()
            .ifPresent(a -> lines.add(satellite(a)));
        return String.join("\n", lines);
    }

    private void forecast(Storm storm, List<Observation> track, List<String> lines) {
        List<Prediction> forecasts = predictionRepository.findByStormIdOrderByCreatedAtAsc(storm.getId());
        if (forecasts.isEmpty()) {
            lines.add("- No VortiCast forecast stored.");
            return;
        }
        Prediction latest = forecasts.getLast();
        lines.add("- Latest VortiCast forecast: issued %s for %s (%d h ahead), position %s, wind %s.".formatted(
            TIME.format(latest.getIssuedAtUtc()), TIME.format(latest.getValidAtUtc()), latest.getForecastHorizonHours(),
            place(latest.getPredictedLatitude(), latest.getPredictedLongitude()), wind(latest.getPredictedWindSpeedKts())));
        Double now = track.stream().filter(o -> o.getTimestampUtc().equals(latest.getIssuedAtUtc()))
            .map(Observation::getWindSpeedKts).filter(w -> w != null).findFirst().orElse(null);
        if (now != null && latest.getPredictedWindSpeedKts() != null) {
            lines.add("- Expected in those %d hours: wind %s from the observed %.0f knots.".formatted(latest.getForecastHorizonHours(),
                moved(latest.getPredictedWindSpeedKts() - now), now));
        }
        List<Prediction> earlier = forecasts.stream().limit(forecasts.size() - 1L)
            .filter(p -> p.getForecastHorizonHours().equals(latest.getForecastHorizonHours())).toList();
        if (!earlier.isEmpty()) {
            change(latest, earlier.getLast(), lines);
        }
    }

    private static void change(Prediction latest, Prediction previous, List<String> lines) {
        List<String> parts = new ArrayList<>();
        if (latest.getPredictedWindSpeedKts() != null && previous.getPredictedWindSpeedKts() != null) {
            parts.add("the forecast wind %s, from %.1f to %.1f knots".formatted(
                moved(latest.getPredictedWindSpeedKts() - previous.getPredictedWindSpeedKts()),
                previous.getPredictedWindSpeedKts(), latest.getPredictedWindSpeedKts()));
        }
        if (latest.getPredictedLatitude() != null && latest.getPredictedLongitude() != null
            && previous.getPredictedLatitude() != null && previous.getPredictedLongitude() != null) {
            parts.add("the forecast position moved by %.0f km".formatted(GeospatialUtils.haversineDistanceKm(
                previous.getPredictedLatitude(), previous.getPredictedLongitude(),
                latest.getPredictedLatitude(), latest.getPredictedLongitude())));
        }
        if (parts.isEmpty()) {
            return;
        }
        String line = "- Why the forecast changed. Compared with the forecast issued %s, %s.".formatted(TIME.format(previous.getIssuedAtUtc()), String.join(", ", parts));
        ChangeAttribution reasons = ChangeAttributionCalculator.calculate(latest, previous);
        if (reasons != null) {
            line += " Reasons for that change in forecast wind, by model input: " + reasons.factors().stream()
                .filter(f -> f.windChangeKts() != null)
                .sorted(Comparator.comparingDouble((FactorChange f) -> -Math.abs(f.windChangeKts())))
                .limit(4)
                .map(f -> "%s %s it by %.1f knots".formatted(f.label().toLowerCase(Locale.ROOT),
                    f.windChangeKts() < 0 ? "lowered" : "raised", Math.abs(f.windChangeKts())))
                .collect(Collectors.joining(", ")) + ". Smaller shares are left out.";
        }
        lines.add(line);
    }

    private static String moved(double knots) {
        return "%s by %.1f knots".formatted(knots < 0 ? "falls" : "rises", Math.abs(knots));
    }

    private static String satellite(SatelliteAnalysisRecord a) {
        String confidence = a.getConfidenceScore() == null ? "" : ", confidence %.0f%%".formatted(a.getConfidenceScore() * 100);
        String group = a.getStrengthGroup() == null ? "" : " Strength group: %s (%.0f%%), from an estimated wind of %.0f knots."
            .formatted(a.getStrengthGroup().toLowerCase(Locale.ROOT), a.getGroupConfidence() * 100, a.getStormWindKts());
        return "- Latest satellite estimate (experimental): %s%s.%s".formatted(a.getPredictedTNumber(), confidence, group);
    }

    /** The strongest observation of each day, thinned out evenly for very long storms. */
    private static List<Observation> daily(List<Observation> track) {
        Map<LocalDate, Observation> days = new TreeMap<>();
        for (Observation o : track) {
            days.merge(o.getTimestampUtc().atZone(ZoneOffset.UTC).toLocalDate(), o, (a, b) -> speed(b) > speed(a) ? b : a);
        }
        List<Observation> all = List.copyOf(days.values());
        if (all.size() <= TRACK_DAYS) {
            return all;
        }
        List<Observation> out = new ArrayList<>();
        for (int i = 0; i < TRACK_DAYS; i++) {
            out.add(all.get(Math.round(i * (all.size() - 1) / (float) (TRACK_DAYS - 1))));
        }
        return out;
    }

    private static double speed(Observation o) {
        return o.getWindSpeedKts() == null ? -1 : o.getWindSpeedKts();
    }

    private static String overview(List<Storm> all, Map<Integer, Instant> lastSeen, Map<Integer, StormPeak> peaks) {
        Map<Integer, Storm> byId = all.stream().collect(Collectors.toMap(Storm::getId, Function.identity()));
        List<String> lines = new ArrayList<>();
        lines.add("DATABASE");
        lines.add("- %d storms stored.".formatted(all.size()));
        Instant recent = Instant.now().minus(ACTIVE_HOURS, ChronoUnit.HOURS);
        String active = lastSeen.entrySet().stream()
            .filter(e -> e.getValue().isAfter(recent) && byId.containsKey(e.getKey()))
            .map(e -> title(byId.get(e.getKey()))).collect(Collectors.joining(", "));
        lines.add("- Active storms (observed in the last %d hours): %s.".formatted(ACTIVE_HOURS,
            active.isEmpty() ? "none, so name the latest observed ones with their dates" : active));
        lines.add("- Latest observed storms: " + lastSeen.entrySet().stream().limit(5)
            .filter(e -> byId.containsKey(e.getKey()))
            .map(e -> "%s, last seen %s".formatted(title(byId.get(e.getKey())), TIME.format(e.getValue())))
            .collect(Collectors.joining("; ")) + ".");
        Map<String, List<Storm>> basins = all.stream().filter(s -> s.getBasin() != null)
            .collect(Collectors.groupingBy(Storm::getBasin, TreeMap::new, Collectors.toList()));
        basins.forEach((basin, storms) -> {
            Map<Integer, Long> years = storms.stream()
                .collect(Collectors.groupingBy(s -> yearOf(s, lastSeen), TreeMap::new, Collectors.counting()));
            lines.add("- %s: %d storms (%s). Strongest peak winds of all years: %s.".formatted(BASINS.getOrDefault(basin, basin)
                    + (basin.equals("NI") ? " (Bay of Bengal and Arabian Sea together; which of the two is not stored)" : ""), storms.size(),
                years.entrySet().stream().map(e -> e.getKey() + ": " + e.getValue()).collect(Collectors.joining(", ")),
                strongest(storms, 3, lastSeen, peaks)));
        });
        all.stream().collect(Collectors.groupingBy(s -> yearOf(s, lastSeen), TreeMap::new, Collectors.toList()))
            .forEach((year, storms) -> lines.add("- Strongest storms of %d in all basins, by peak wind: %s.".formatted(
                year, strongest(storms, 5, lastSeen, peaks))));
        return String.join("\n", lines);
    }

    private static String strongest(List<Storm> storms, int count, Map<Integer, Instant> lastSeen, Map<Integer, StormPeak> peaks) {
        String names = storms.stream()
            .filter(s -> peaks.get(s.getId()) != null && peaks.get(s.getId()).maxWindSpeedKts() != null)
            .sorted(Comparator.comparingDouble((Storm s) -> -peaks.get(s.getId()).maxWindSpeedKts()))
            .limit(count)
            .map(s -> "%s (%s, %d) %.0f kt".formatted(title(s), s.getBasin(), yearOf(s, lastSeen), peaks.get(s.getId()).maxWindSpeedKts()))
            .collect(Collectors.joining(", "));
        return names.isEmpty() ? "not recorded" : names;
    }

    static String title(Storm s) {
        return s.getName() == null || s.getName().equalsIgnoreCase("UNNAMED") ? "Unnamed storm " + s.getExternalId() : s.getName();
    }

    private static String wind(Double kts) {
        return kts == null ? "not recorded" : "%.0f knots (%.0f km/h)".formatted(kts, kts * 1.852);
    }

    private static String pressure(Double mb) {
        return mb == null ? "not recorded" : "%.0f mb".formatted(mb);
    }

    private static String place(Double lat, Double lon) {
        if (lat == null || lon == null) {
            return "position not recorded";
        }
        return "%.1f°%s %.1f°%s".formatted(Math.abs(lat), lat < 0 ? "S" : "N", Math.abs(lon), lon < 0 ? "W" : "E");
    }
}
