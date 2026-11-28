package pe.com.alicorp.bi.modulos.chatbot_asistente;

import pe.com.alicorp.bi.config.DatabaseConfig;
import pe.com.alicorp.bi.modulos.acceso_biometria.ServicioActividadEquipo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static pe.com.alicorp.bi.modulos.chatbot_asistente.MotorIntenciones.*;

/**
 * Chatbot de administradores (superadmin). Consulta y resume: último latido y conexión del equipo, avance de analistas, resumen del día,
 * llaves y degradaciones pendientes, alertas, anuncios y mensajes de analistas; además explica cada pestaña del dashboard.
 * Nunca muestra claves, vectores biométricos ni contraseñas.
 */
public class ChatbotAdminService {

    private final AnunciosService anuncios;
    private final DegradacionService degradacion;
    private final SoporteInternoService soporte;

    public ChatbotAdminService(AnunciosService anuncios, DegradacionService degradacion, SoporteInternoService soporte) {
        this.anuncios = anuncios;
        this.degradacion = degradacion;
        this.soporte = soporte;
    }

    public static List<String> chipsIniciales() {
        return List.of("Resumen de hoy", "Explícame esta pantalla", "Guíame por el dashboard", "Mensajes de analistas",
                "Aprobaciones pendientes", "Último latido del equipo", "Anuncios publicados");
    }

    /** Conteos para la insignia y el aviso emergente del Centro de mando. */
    public Map<String, Object> pulso(String usuario) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("mensajes_no_leidos", soporte.noLeidosParaSuperadmin());
        m.put("degradaciones_pendientes", degradacion.pendientesParaAprobar(usuario));
        int llaves = 0;
        try (Connection c = DatabaseConfig.getDataSource().getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM SOLICITUDES_CAMBIO_CLAVE s INNER JOIN ADMINISTRADORES a ON a.id_admin = s.id_solicitante "
                     + "WHERE s.estado_solicitud = 'pendiente' AND UPPER(a.usuario) <> UPPER(?)")) {
            ps.setString(1, usuario);
            try (ResultSet rs = ps.executeQuery()) { if (rs.next()) llaves = rs.getInt(1); }
        } catch (SQLException e) {
            System.err.println("[CHATBOT-ADMIN] pulso: " + e.getMessage());
        }
        m.put("llaves_pendientes", llaves);
        return m;
    }

    public Map<String, Object> responder(String mensajeOriginal, String usuario, ContextoPantalla ctx, String tema) {
        String norm = normalizar(mensajeOriginal);
        if (norm.isEmpty()) return RespuestaChat.texto("Escribe tu consulta o toca una opción.").build();
        boolean ia = AsistenteIAOpcional.compartido().habilitada();

        if (norm.startsWith("ia ")) return explicarConIA(usuario, ctx, ia).build();

        // Ayuda del dashboard primero cuando se pide explícitamente (explicar, guiar, navegar)
        if (AyudaDashboard.pideAyuda(norm)) {
            Optional<RespuestaChat> ayuda = AyudaDashboard.manejar(norm, ctx, true, tema, ia);
            if (ayuda.isPresent()) return ayuda.get().build();
        }
        ServicioActividadEquipo.compartido().asegurarEsquemaAtencion();
        try (Connection c = DatabaseConfig.getDataSource().getConnection()) {
            if (tiene(norm, "mensaje*", "bandeja", "conversacion*", "chat*", "analistas me escribieron", "responder")) return mensajes().build();
            if (tiene(norm, "anuncio*", "aviso*", "comunicado*")) return anunciosPublicados().build();
            if (tiene(norm, "aprobacion*", "aprobar", "degradacion*", "degradar", "solicitud*", "llave*", "clave*", "rotacion*")) return aprobaciones(c, usuario).build();
            if (tiene(norm, "alerta*", "pendiente*", "urgente*", "grave*", "critic*", "atencion")) return alertas(c, usuario).build();
            if (tiene(norm, "latido*", "ultima actividad", "ultimo acceso", "actividad", "conectado*", "conectados", "en linea", "online", "quien esta")) return latidos(c, norm).build();
            if (tiene(norm, "avance*", "analista*", "progreso", "rendimiento", "productividad", "semana")) return avance(c).build();
            if (tiene(norm, "resumen", "hoy", "que paso", "ultimamente", "novedad*", "dia")) return resumenHoy(c).build();
            if (norm.split(" ").length <= 4 && tiene(norm, "hola", "buenas", "buenos dias", "buenas tardes", "hey")) {
                return RespuestaChat.texto("Hola. Te resumo el día, la actividad del equipo, las aprobaciones pendientes y los mensajes de analistas, y te explico cada pantalla del dashboard.")
                        .chip("Resumen de hoy").chip("Explícame esta pantalla").chip("Guíame por el dashboard").build();
            }
            if (norm.split(" ").length <= 3 && tiene(norm, "gracias", "ok", "listo", "chau", "perfecto")) {
                return RespuestaChat.texto("A la orden.").chip("Resumen de hoy").build();
            }
        } catch (SQLException e) {
            System.err.println("[CHATBOT-ADMIN] " + e.getMessage());
            return RespuestaChat.texto("No pude consultar los datos en este momento. Intenta nuevamente en unos segundos.").build();
        }
        // Términos sueltos («silueta», «r2») y seguimientos
        Optional<RespuestaChat> ayuda = AyudaDashboard.manejar(norm, ctx, true, tema, ia);
        if (ayuda.isPresent()) return ayuda.get().build();

        Optional<String> r = AsistenteIAOpcional.compartido().responder("admin", usuario, mensajeOriginal, ctx.comoTexto());
        if (r.isPresent()) return RespuestaChat.texto(r.get()).origen("ia").chip("Resumen de hoy").chip("Explícame esta pantalla").build();
        return RespuestaChat.texto("No tengo una respuesta para eso. Puedo resumirte el día, la actividad del equipo, las aprobaciones pendientes, los mensajes de analistas y explicarte cada pantalla.")
                .chip("Resumen de hoy").chip("Explícame esta pantalla").chip("Aprobaciones pendientes").chip("Guíame por el dashboard").build();
    }

    private RespuestaChat explicarConIA(String usuario, ContextoPantalla ctx, boolean ia) {
        Optional<GuiaDashboard.Ficha> f = GuiaDashboard.ficha(ctx.vista);
        if (ia) {
            String pregunta = "Explícale al Super Admin, de forma clara y con sentido de negocio, qué significan los resultados de esta pantalla ("
                    + f.map(GuiaDashboard.Ficha::nombre).orElse("dashboard") + ") y qué debería revisar o decidir a continuación.";
            Optional<String> r = AsistenteIAOpcional.compartido().responder("admin", usuario, pregunta, ctx.comoTexto());
            if (r.isPresent()) return RespuestaChat.texto(r.get()).origen("ia").tema(f.map(x -> "vista:" + x.id()).orElse(""))
                    .chip("Más detalle").chip("Guíame por el dashboard");
        }
        RespuestaChat base = f.map(x -> AyudaDashboard.explicarVista(x, ctx, true, false))
                .orElse(RespuestaChat.texto("No logré identificar la pestaña abierta."));
        return RespuestaChat.texto("La IA no está disponible en este momento (o no está configurada), así que te la explico con mi guía:\n\n" + base.build().get("texto"))
                .tema(f.map(x -> "vista:" + x.id()).orElse("")).chip("Más detalle").chip("Guíame por el dashboard");
    }

    // ------------------------------------------------------------------ Consultas
    private RespuestaChat mensajes() {
        List<Map<String, Object>> hilos = soporte.hilos();
        if (hilos.isEmpty()) {
            return RespuestaChat.texto("Aún no hay conversaciones con analistas. Cuando alguno te escriba desde su asistente, te avisaré aquí.")
                    .chip("Resumen de hoy").chip("Aprobaciones pendientes");
        }
        StringBuilder t = new StringBuilder("**Conversaciones con analistas**");
        for (Map<String, Object> h : hilos) {
            int nl = (Integer) h.get("no_leidos");
            t.append("\n• ").append(nl > 0 ? "🔵 " : "").append(h.get("nombre")).append(" — ").append(h.getOrDefault("vista_previa", ""))
                    .append(" (hace ").append(h.getOrDefault("hace", "—")).append(")").append(nl > 0 ? " · " + nl + " sin leer" : "");
        }
        RespuestaChat resp = RespuestaChat.texto(t + "\n\nToca un nombre para abrir la conversación y responder.");
        for (Map<String, Object> h : hilos) {
            int nl = (Integer) h.get("no_leidos");
            resp.accion((nl > 0 ? "🔵 " : "💬 ") + h.get("nombre"), "hilo", h.get("id_hilo") + "|" + h.get("nombre"));
        }
        return resp.chip("Resumen de hoy");
    }

    private RespuestaChat anunciosPublicados() {
        Map<String, Object> d = anuncios.listarParaSuperadmin();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> lista = (List<Map<String, Object>>) d.get("anuncios");
        int totalAn = (Integer) d.get("total_analistas");
        StringBuilder t = new StringBuilder();
        if (lista.isEmpty()) {
            t.append("No hay anuncios publicados para el equipo analista.");
        } else {
            t.append("**Anuncios publicados**");
            int n = 0;
            for (Map<String, Object> a : lista) {
                if (n++ >= 5) break;
                t.append("\n• ").append(a.get("titulo")).append(" (").append(a.get("prioridad")).append(") — leído por ")
                        .append(a.get("lecturas")).append(" de ").append(totalAn).append(" analistas")
                        .append(Boolean.TRUE.equals(a.get("vigente")) ? "" : " · caducado");
            }
        }
        t.append("\n\nPara publicar uno nuevo usa el bloque **Anuncios para el Equipo Analista** en Administración y Gestión de Equipo.");
        return RespuestaChat.texto(t.toString()).accion("👥 Ir a Gestión de Equipo", "vista", "administracion#bloqueAnunciosEquipo").chip("Mensajes de analistas").chip("Resumen de hoy");
    }

    private RespuestaChat aprobaciones(Connection c, String usuario) throws SQLException {
        StringBuilder t = new StringBuilder("**Aprobaciones y cambios sensibles**");
        List<String> llaves = new ArrayList<>();
        int pendLlaves = 0;
        String sql = "SELECT s.estado_solicitud, s.created_at, a.nombre_completo, a.usuario FROM SOLICITUDES_CAMBIO_CLAVE s "
                + "INNER JOIN ADMINISTRADORES a ON a.id_admin = s.id_solicitante ORDER BY s.created_at DESC";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setMaxRows(4);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String est = rs.getString("estado_solicitud");
                    if ("pendiente".equals(est)) pendLlaves++;
                    llaves.add("• Llave · " + rs.getString("nombre_completo") + " — " + est + " · hace " + Tiempo.hace(Tiempo.utc(rs, "created_at")));
                }
            }
        }
        t.append("\n\n🔑 **Rotación de llave**: ").append(pendLlaves).append(" pendiente(s)");
        for (String l : llaves) t.append("\n").append(l);

        List<Map<String, Object>> degr = degradacion.listar();
        int pendDeg = 0;
        List<String> filas = new ArrayList<>();
        for (Map<String, Object> s : degr) {
            if ("pendiente".equals(s.get("estado"))) pendDeg++;
            if (filas.size() < 4) filas.add("• Degradar a @" + s.get("objetivo") + " · pidió @" + s.get("solicitado_por") + " — " + s.get("estado"));
        }
        t.append("\n\n⬇️ **Degradación de rol**: ").append(pendDeg).append(" pendiente(s)");
        for (String f : filas) t.append("\n").append(f);
        int paraMi = degradacion.pendientesParaAprobar(usuario);
        if (paraMi > 0) t.append("\n\n⚠️ Tienes ").append(paraMi).append(" degradación(es) esperando TU aprobación (otro Super Admin la solicitó).");
        t.append("\n\nSe aprueban en **Seguridad y Llaves**: siempre las resuelve un Super Admin distinto de quien la pidió.");
        return RespuestaChat.texto(t.toString()).accion("🔐 Ir a Seguridad", "vista", "seguridad#tablaDegradacion").chip("Alertas pendientes").chip("Resumen de hoy");
    }

    private RespuestaChat resumenHoy(Connection c) throws SQLException {
        LocalDate hoy = Tiempo.hoyPeru();
        Timestamp desde = Tiempo.inicioDia(hoy);
        int nuevosMsg = contar(c, "SELECT COUNT(*) FROM INCIDENCIAS_CONTACTO WHERE fecha_creacion >= ?", desde);
        int nuevasFallas = contar(c, "SELECT COUNT(*) FROM FALLAS_WEB_SISTEMA WHERE fecha_reporte >= ?", desde);
        int resHoy = contar(c, "SELECT COUNT(*) FROM HISTORIAL_ATENCION WHERE estado_nuevo = 'resuelto' AND fecha_evento >= ?", desde);
        int pend = contar(c, "SELECT COUNT(*) FROM INCIDENCIAS_CONTACTO WHERE estado = 'pendiente'", null)
                + contar(c, "SELECT COUNT(*) FROM FALLAS_WEB_SISTEMA WHERE estado = 'pendiente'", null);
        int eventos = contar(c, "SELECT COUNT(*) FROM AMPLIACION_AUDITORIA WHERE fecha_evento >= ?", desde);
        int activos = contar(c, "SELECT COUNT(*) FROM ACTIVIDAD_USUARIOS WHERE fecha_sesion = ?", java.sql.Date.valueOf(hoy));
        int llavesHoy = contar(c, "SELECT COUNT(*) FROM SOLICITUDES_CAMBIO_CLAVE WHERE estado_solicitud = 'aprobada' AND resolved_at >= ?", desde);

        StringBuilder t = new StringBuilder("**Resumen de hoy**\n");
        t.append("• Tickets nuevos: ").append(nuevosMsg).append(" mensajes de clientes y ").append(nuevasFallas).append(" fallas del sistema.\n");
        t.append("• Tickets resueltos: ").append(resHoy).append(". Pendientes ahora: ").append(pend).append(".\n");
        t.append("• Miembros del equipo con actividad hoy: ").append(activos).append(".\n");
        t.append("• Eventos de auditoría hoy: ").append(eventos).append(".");
        if (llavesHoy > 0) t.append("\n• 🔑 La llave de acceso fue cambiada hoy (").append(llavesHoy).append(" rotación aprobada).");

        List<String> porAnalista = new ArrayList<>();
        String sql = "SELECT a.nombre_completo, COUNT(*) FROM HISTORIAL_ATENCION h JOIN ADMINISTRADORES a ON a.id_admin = h.id_admin "
                + "WHERE h.estado_nuevo = 'resuelto' AND h.fecha_evento >= ? GROUP BY a.nombre_completo ORDER BY COUNT(*) DESC";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setTimestamp(1, desde);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) porAnalista.add(rs.getString(1) + ": " + rs.getInt(2));
            }
        }
        if (!porAnalista.isEmpty()) t.append("\n• Resueltos por persona: ").append(String.join(" · ", porAnalista)).append(".");
        int msgs = soporte.noLeidosParaSuperadmin();
        if (msgs > 0) t.append("\n• 💬 ").append(msgs).append(" mensaje(s) de analistas sin leer.");
        return RespuestaChat.texto(t.toString())
                .chip("Último latido del equipo").chip("Aprobaciones pendientes").chip("Alertas pendientes");
    }

    private RespuestaChat latidos(Connection c, String norm) throws SQLException {
        String sql = "SELECT a.usuario, a.nombre_completo, r.codigo_rol, m.l, t.tiempo_segundos "
                + "FROM ADMINISTRADORES a JOIN ROLES_SEGURIDAD r ON a.id_rol = r.id_rol "
                + "LEFT JOIN (SELECT id_admin, MAX(ultimo_latido) l FROM ACTIVIDAD_USUARIOS GROUP BY id_admin) m ON m.id_admin = a.id_admin "
                + "LEFT JOIN (SELECT id_admin, tiempo_segundos FROM ACTIVIDAD_USUARIOS WHERE fecha_sesion = ?) t ON t.id_admin = a.id_admin "
                + "ORDER BY m.l DESC";
        List<String> filas = new ArrayList<>();
        int conectados = 0;
        String buscado = sinRelleno(norm, Set.of("ultimo", "latido", "latidos", "del", "de", "la", "el", "equipo", "quien", "esta",
                "conectado", "conectados", "actividad", "ultima", "acceso", "en", "linea", "online", "cuando", "que", "hizo", "paso", "ultimamente", "analista", "analistas", "los", "las", "y"));
        boolean filtrar = !buscado.isEmpty();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setDate(1, java.sql.Date.valueOf(Tiempo.hoyPeru()));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String nombre = rs.getString("nombre_completo");
                    String usr = rs.getString("usuario");
                    if (filtrar && !normalizar(nombre + " " + usr).contains(buscado)) continue;
                    Timestamp l = Tiempo.utc(rs, "l");
                    long diff = l == null ? Long.MAX_VALUE : System.currentTimeMillis() - l.getTime();
                    boolean on = l != null && diff >= -5000 && diff <= 60_000;
                    if (on) conectados++;
                    int seg = rs.getInt("tiempo_segundos");
                    String estado = on ? "🟢 conectado" : (l == null ? "sin actividad registrada" : "último latido hace " + Tiempo.hace(l));
                    filas.add("• " + nombre + " (" + rs.getString("codigo_rol") + ") — " + estado + (seg > 0 ? " · hoy " + (seg / 3600) + "h " + ((seg % 3600) / 60) + "m" : ""));
                    if (filas.size() >= 12) break;
                }
            }
        }
        if (filas.isEmpty()) return RespuestaChat.texto("No encontré a nadie con ese nombre en el equipo.").chip("Último latido del equipo");
        String cab = filtrar ? "**Actividad encontrada**\n" : "**Equipo** · " + conectados + " conectado(s) ahora\n";
        return RespuestaChat.texto(cab + String.join("\n", filas))
                .accion("👥 Ir a Gestión de Equipo", "vista", "administracion").chip("Resumen de hoy").chip("Avance de los analistas");
    }

    private RespuestaChat avance(Connection c) throws SQLException {
        Timestamp semana = Tiempo.inicioDia(Tiempo.hoyPeru().minusDays(6));
        Timestamp hoy = Tiempo.inicioDia(Tiempo.hoyPeru());
        String sql = "SELECT a.nombre_completo, "
                + "SUM(CASE WHEN h.fecha_evento >= ? THEN 1 ELSE 0 END) AS hoy, COUNT(*) AS semana "
                + "FROM HISTORIAL_ATENCION h JOIN ADMINISTRADORES a ON a.id_admin = h.id_admin "
                + "WHERE h.estado_nuevo = 'resuelto' AND h.fecha_evento >= ? GROUP BY a.nombre_completo ORDER BY COUNT(*) DESC";
        List<String> filas = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setTimestamp(1, hoy);
            ps.setTimestamp(2, semana);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) filas.add("• " + rs.getString(1) + ": " + rs.getInt("hoy") + " hoy · " + rs.getInt("semana") + " en 7 días");
            }
        }
        int pend = contar(c, "SELECT COUNT(*) FROM INCIDENCIAS_CONTACTO WHERE estado = 'pendiente'", null)
                + contar(c, "SELECT COUNT(*) FROM FALLAS_WEB_SISTEMA WHERE estado = 'pendiente'", null);
        if (filas.isEmpty()) {
            return RespuestaChat.texto("Aún no hay tickets resueltos registrados en los últimos 7 días (el historial por persona cuenta desde que se activó el registro). Pendientes ahora: " + pend + ".")
                    .chip("Resumen de hoy");
        }
        return RespuestaChat.texto("**Avance de analistas (tickets resueltos)**\n" + String.join("\n", filas) + "\nPendientes ahora: " + pend + ".")
                .chip("Resumen de hoy").chip("Último latido del equipo");
    }

    private RespuestaChat alertas(Connection c, String usuario) throws SQLException {
        int llaves = contar(c, "SELECT COUNT(*) FROM SOLICITUDES_CAMBIO_CLAVE WHERE estado_solicitud = 'pendiente'", null);
        int degr = degradacion.pendientesTotal();
        int graves = contar(c, "SELECT COUNT(*) FROM FALLAS_WEB_SISTEMA WHERE estado = 'pendiente' AND UPPER(gravedad) IN ('ALTA', 'CRITICA', 'CRÍTICA')", null);
        int msgs = contar(c, "SELECT COUNT(*) FROM INCIDENCIAS_CONTACTO WHERE estado = 'pendiente'", null);
        int fallas = contar(c, "SELECT COUNT(*) FROM FALLAS_WEB_SISTEMA WHERE estado = 'pendiente'", null);
        int susp = contar(c, "SELECT COUNT(*) FROM AMPLIACION_AUDITORIA WHERE UPPER(accion) = 'SUSPENSION' AND fecha_evento >= ?", Tiempo.inicioDia(Tiempo.hoyPeru()));
        int chat = soporte.noLeidosParaSuperadmin();
        List<String> a = new ArrayList<>();
        if (llaves > 0) a.add("🔐 " + llaves + " solicitud(es) de cambio de llave sin resolver.");
        if (degr > 0) a.add("⬇️ " + degr + " solicitud(es) de degradación de rol sin resolver.");
        if (chat > 0) a.add("💬 " + chat + " mensaje(s) de analistas sin leer.");
        if (graves > 0) a.add("🛑 " + graves + " falla(s) del sistema de gravedad alta pendientes.");
        if (susp > 0) a.add("🚫 " + susp + " suspensión(es) de usuarios hoy.");
        a.add("🎫 Tickets pendientes: " + msgs + " mensajes de clientes y " + fallas + " fallas.");
        return RespuestaChat.texto("**Alertas**\n" + String.join("\n", a))
                .chip("Aprobaciones pendientes").chip("Mensajes de analistas").chip("Avance de los analistas");
    }

    private static int contar(Connection c, String sql, Object param) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            if (param instanceof Timestamp t) ps.setTimestamp(1, t);
            else if (param instanceof java.sql.Date d) ps.setDate(1, d);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }
}
