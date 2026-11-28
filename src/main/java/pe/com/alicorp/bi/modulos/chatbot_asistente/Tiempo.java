package pe.com.alicorp.bi.modulos.chatbot_asistente;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Calendar;
import java.util.TimeZone;

/** Utilidades de fecha/hora con el mismo criterio que el resto del proyecto (lectura en UTC, día en hora de Perú). */
final class Tiempo {

    static final ZoneOffset ZONA_PERU = ZoneOffset.ofHours(-5);

    private Tiempo() {}

    /** Lee un TIMESTAMP como instante UTC (igual que ServicioSeguridadRelacional.getTimestampUtc). */
    static Timestamp utc(ResultSet rs, String col) throws SQLException {
        return rs.getTimestamp(col, Calendar.getInstance(TimeZone.getTimeZone("UTC")));
    }

    static LocalDate hoyPeru() { return OffsetDateTime.now(ZONA_PERU).toLocalDate(); }

    static Timestamp inicioDia(LocalDate d) { return Timestamp.from(d.atStartOfDay().toInstant(ZONA_PERU)); }

    static String iso(Timestamp t) { return t == null ? null : t.toInstant().toString(); }

    static String hace(Timestamp f) {
        if (f == null) return "—";
        long min = Math.max(0, Duration.between(f.toInstant(), Instant.now()).toMinutes());
        if (min < 1) return "menos de 1 min";
        if (min < 60) return min + " min";
        if (min < 1440) return (min / 60) + " h";
        return (min / 1440) + " d";
    }
}
