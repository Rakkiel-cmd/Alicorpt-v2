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

import static pe.com.alicorp.bi.modulos.chatbot_asistente.MotorIntenciones.*;

/**
 * Chatbot de analistas: tickets en tiempo real, avisos periódicos con el avance, anuncios del superadmin,
 * chat con un superadmin y explicación guiada del dashboard con sus cifras reales.
 */
public class ChatbotAnalistaService {

    private static final String[] FRASES = {
            "Sigue con el mismo ritmo.", "Un ticket a la vez.", "Buen avance.", "Constancia y orden.",
            "Vas bien, continúa.", "Paso a paso se completa.", "Buen trabajo hasta ahora."};
    private int turnoFrase = 0;

    private final AnunciosService anuncios;
    private final SoporteInternoService soporte;

    public ChatbotAnalistaService(AnunciosService anuncios, SoporteInternoService soporte) {
        this.anuncios = anuncios;
        this.soporte = soporte;
    }

    public static List<String> chipsIniciales() {
        return List.of("¿Cuántos tickets pendientes hay?", "Explícame esta pantalla", "Guíame por el dashboard", "Ver anuncios",
                "Hablar con un superadmin", "¿Cuántos he resuelto hoy?", "¿Qué es el R²?");
    }

    // ------------------------------------------------------------------ Datos en tiempo real
    /** Conteos de tickets y avance del analista, más anuncios y mensajes sin leer. */
    public Map<String, Object> pulso(String usuario, int idAdmin) {
        Map<String, Object> m = new LinkedHashMap<>();
        ServicioActividadEquipo.compartido().asegurarEsquemaAtencion();
        LocalDate hoy = Tiempo.hoyPeru();
        try (Connection c = DatabaseConfig.getDataSource().getConnection()) {
            int incPend = contar(c, "SELECT COUNT(*) FROM INCIDENCIAS_CONTACTO WHERE estado = 'pendiente'");
            int fallaPend = contar(c, "SELECT COUNT(*) FROM FALLAS_WEB_SISTEMA WHERE estado = 'pendiente'");
            int enProceso = contar(c, "SELECT COUNT(*) FROM INCIDENCIAS_CONTACTO WHERE estado = 'en_revision'")
                    + contar(c, "SELECT COUNT(*) FROM FALLAS_WEB_SISTEMA WHERE estado = 'en_revision'");
            Integer id = idAdmin >= 0 ? idAdmin : null;
            m.put("incidencias_pendientes", incPend);
            m.put("fallas_pendientes", fallaPend);
            m.put("pendientes", incPend + fallaPend);
            m.put("en_proceso", enProceso);
            m.put("resueltos_hoy", id == null ? 0 : resueltos(c, id, Tiempo.inicioDia(hoy)));
            m.put("resueltos_semana", id == null ? 0 : resueltos(c, id, Tiempo.inicioDia(hoy.minusDays(6))));
            m.put("resueltos_total", id == null ? 0 : resueltos(c, id, null));
            m.put("resueltos_equipo_hoy", resueltos(c, null, Tiempo.inicioDia(hoy)));
            m.put("success", true);
        } catch (SQLException e) {
            System.err.println("[CHATBOT-ANALISTA] pulso: " + e.getMessage());
            m.put("success", false);
            return m;
        }
        List<Map<String, Object>> vigentes = anuncios.vigentesPara(idAdmin);
        int noLeidos = 0;
        Map<String, Object> primero = null;
        for (Map<String, Object> a : vigentes) {
            if (!Boolean.TRUE.equals(a.get("leido"))) { noLeidos++; if (primero == null) primero = a; }
        }
        m.put("anuncios_no_leidos", noLeidos);
        m.put("anuncio_titulo", primero == null ? "" : primero.get("titulo"));
        m.put("anuncio_prioridad", primero == null ? "" : primero.get("prioridad"));
        m.put("mensajes_no_leidos", soporte.noLeidosParaAnalista(idAdmin));
        return m;
    }

    /** Mensaje corto para la notificación emergente periódica. */
    public Map<String, Object> mensajePulso(String usuario, int idAdmin) {
        Map<String, Object> p = pulso(usuario, idAdmin);
        if (!Boolean.TRUE.equals(p.get("success"))) return p;
        int pend = (int) p.get("pendientes");
        int hoy = (int) p.get("resueltos_hoy");
        String frase = FRASES[Math.floorMod(turnoFrase++, FRASES.length)];
        String texto;
        if (pend == 0) {
            texto = "No hay tickets pendientes. Resueltos por ti hoy: " + hoy + ".";
        } else if (hoy == 0) {
            texto = "Quedan " + pend + " tickets pendientes. Aún no resuelves ninguno hoy.";
        } else {
            texto = "Llevas " + hoy + " " + (hoy == 1 ? "ticket resuelto" : "tickets resueltos") + " hoy. Quedan " + pend + " pendientes. " + frase;
        }
        p.put("texto", texto);
        return p;
    }

    // ------------------------------------------------------------------ Conversación
    public Map<String, Object> responder(String mensajeOriginal, String usuario, int idAdmin, ContextoPantalla ctx, String tema) {
        String norm = normalizar(mensajeOriginal);
        if (norm.isEmpty()) return RespuestaChat.texto("Escribe tu pregunta o toca una de las opciones.").build();
        boolean ia = AsistenteIAOpcional.compartido().habilitada();

        // 0) Explicación ampliada con IA (la pide el usuario con un botón)
        if (norm.startsWith("ia ")) return explicarConIA(usuario, ctx, ia).build();

        // 1) Anuncios del superadmin
        if (tiene(norm, "anuncio*", "aviso*", "comunicado*", "novedades del equipo", "noticias del equipo")) return anuncios(idAdmin).build();

        // 2) Hablar con un superadmin
        if (tiene(norm, "hablar con", "contactar", "comunicarme", "comunicar*", "escribir al", "escribirle", "asesor", "superadmin", "super admin", "supervisor",
                "jefe", "ayuda humana", "persona real", "chat con")) {
            return ofrecerChat().build();
        }

        // 3) Consultas de tickets con números
        boolean palabraTicket = tiene(norm, "ticket*", "incidencia*", "falla*", "mensajes", "queja*");
        boolean pideNumeros = tiene(norm, "cuantos", "cuantas", "cuanto*", "pendiente*", "resuelto*", "resolv*", "avance", "progreso", "llevo", "queda*", "resumen");
        boolean pideLista = tiene(norm, "mas antiguo*", "antiguos", "cuales son", "lista", "mostrar tickets", "ver tickets");
        if (palabraTicket && pideLista && !AyudaDashboard.pideAyuda(norm)) return listarPendientes().build();
        if ((palabraTicket && pideNumeros) || tiene(norm, "mi avance", "cuantos he resuelto", "cuantos llevo")) return resumenTickets(usuario, idAdmin).build();

        // 4) Ayuda del dashboard (explicar pantalla, términos, recorrido, navegación)
        Optional<RespuestaChat> ayuda = AyudaDashboard.manejar(norm, ctx, false, tema, ia);
        if (ayuda.isPresent()) return ayuda.get().build();

        // 5) Resto de consultas de tickets
        if (palabraTicket || tiene(norm, "pendiente*", "resuelto*", "avance")) return resumenTickets(usuario, idAdmin).build();

        if (norm.split(" ").length <= 4 && tiene(norm, "hola", "buenas", "buenos dias", "buenas tardes", "hey")) {
            Map<String, Object> p = pulso(usuario, idAdmin);
            String extra = Boolean.TRUE.equals(p.get("success")) ? " Ahora mismo hay " + p.get("pendientes") + " tickets pendientes." : "";
            return RespuestaChat.texto("Hola. Te informo de tus tickets en tiempo real, te explico cada pantalla del dashboard con tus resultados y puedo conectarte con un superadmin." + extra)
                    .chip("¿Cuántos tickets pendientes hay?").chip("Explícame esta pantalla").chip("Guíame por el dashboard").build();
        }
        if (norm.split(" ").length <= 3 && tiene(norm, "gracias", "ok", "listo", "chau", "perfecto")) {
            return RespuestaChat.texto("Para eso estoy.").chip("Explícame esta pantalla").chip("¿Cuántos tickets pendientes hay?").build();
        }

        // 6) IA gratuita de respaldo, con los datos de la pantalla como contexto
        Optional<String> r = AsistenteIAOpcional.compartido().responder("analista", usuario, mensajeOriginal, ctx.comoTexto());
        if (r.isPresent()) {
            return RespuestaChat.texto(r.get()).origen("ia").chip("Explícame esta pantalla").chip("Guíame por el dashboard").build();
        }
        return RespuestaChat.texto("No estoy seguro de haberte entendido. Puedo explicarte la pantalla que tienes abierta, guiarte por el dashboard, informarte de tus tickets o conectarte con un superadmin.")
                .chip("Explícame esta pantalla").chip("Guíame por el dashboard").chip("¿Cuántos tickets pendientes hay?").chip("Hablar con un superadmin").build();
    }

    private RespuestaChat explicarConIA(String usuario, ContextoPantalla ctx, boolean ia) {
        Optional<GuiaDashboard.Ficha> f = GuiaDashboard.ficha(ctx.vista);
        if (ia) {
            String pregunta = "Explícale al analista, de forma clara y con sentido de negocio, qué significan los resultados de esta pant"
                    + "lla (" + f.map(GuiaDashboard.Ficha::nombre).orElse("dashboard") + ") y qué debería revisar o decidir a continuación.";
            Optional<String> r = AsistenteIAOpcional.compartido().responder("analista", usuario, pregunta, ctx.comoTexto());
            if (r.isPresent()) return RespuestaChat.texto(r.get()).origen("ia").tema(f.map(x -> "vista:" + x.id()).orElse(""))
                    .chip("Más detalle").chip("Guíame por el dashboard");
        }
        RespuestaChat base = f.map(x -> AyudaDashboard.explicarVista(x, ctx, false, false))
                .orElse(RespuestaChat.texto("No logré identificar la pestaña abierta."));
        return RespuestaChat.texto("La IA no está disponible en este momento (o no está configurada), así que te la explico con mi guía:\n\n" + base.build().get("texto"))
                .tema(f.map(x -> "vista:" + x.id()).orElse("")).chip("Más detalle").chip("Guíame por el dashboard");
    }

    private RespuestaChat anuncios(int idAdmin) {
        List<Map<String, Object>> lista = anuncios.vigentesPara(idAdmin);
        if (lista.isEmpty()) {
            return RespuestaChat.texto("No hay anuncios vigentes del equipo de administración.").chip("Hablar con un superadmin").chip("¿Cuántos tickets pendientes hay?");
        }
        StringBuilder t = new StringBuilder("**Anuncios del equipo (" + lista.size() + ")**");
        List<Integer> ids = new ArrayList<>();
        int n = 0;
        for (Map<String, Object> a : lista) {
            if (n++ >= 5) break;
            String prio = String.valueOf(a.get("prioridad"));
            String icono = "urgente".equals(prio) ? "🔴" : "importante".equals(prio) ? "🟠" : "📢";
            String msg = String.valueOf(a.get("mensaje"));
            if (msg.length() > 320) msg = msg.substring(0, 320) + "…";
            t.append("\n\n").append(icono).append(" **").append(a.get("titulo")).append("**")
                    .append(Boolean.TRUE.equals(a.get("leido")) ? "" : " · nuevo")
                    .append("\n").append(msg).append("\n— ").append(a.get("autor")).append(", hace ").append(a.get("hace"));
            ids.add((Integer) a.get("id"));
        }
        anuncios.marcarLeidos(idAdmin, ids);   // al mostrarlos en el chat quedan leídos
        return RespuestaChat.texto(t.toString()).chip("Hablar con un superadmin").chip("¿Cuántos tickets pendientes hay?");
    }

    private RespuestaChat ofrecerChat() {
        boolean enLinea = soporte.superadminEnLinea();
        String estado = enLinea
                ? "🟢 Hay un Super Admin en línea ahora; te responderá en cuanto vea tu mensaje."
                : "⚪ No hay ningún Super Admin conectado en este momento. Tu mensaje queda guardado y te aviso aquí apenas respondan.";
        return RespuestaChat.texto("Te conecto con un Super Admin. Escribe tu consulta en el chat que se abre; la conversación queda guardada.\n\n" + estado)
                .auto("hilo", "").accion("💬 Abrir chat con un Super Admin", "hilo", "")
                .chip("Ver anuncios").chip("Explícame esta pantalla");
    }

    private RespuestaChat resumenTickets(String usuario, int idAdmin) {
        Map<String, Object> p = pulso(usuario, idAdmin);
        if (!Boolean.TRUE.equals(p.get("success"))) {
            return RespuestaChat.texto("No pude consultar los tickets en este momento. Intenta de nuevo en unos segundos.");
        }
        StringBuilder t = new StringBuilder();
        t.append("Pendientes ahora: **").append(p.get("pendientes")).append("** (")
                .append(p.get("incidencias_pendientes")).append(" mensajes de clientes y ")
                .append(p.get("fallas_pendientes")).append(" fallas del sistema)");
        if ((int) p.get("en_proceso") > 0) t.append(", más ").append(p.get("en_proceso")).append(" en revisión");
        t.append(".\nResueltos por ti: **").append(p.get("resueltos_hoy")).append("** hoy, **")
                .append(p.get("resueltos_semana")).append("** en los últimos 7 días y **")
                .append(p.get("resueltos_total")).append("** en total registrado.\n")
                .append("El equipo resolvió ").append(p.get("resueltos_equipo_hoy")).append(" hoy.");
        return RespuestaChat.texto(t.toString())
                .accion("🎫 Ir a Incidencias", "vista", "incidencias")
                .chip("Ver tickets más antiguos").chip("Explícame esta pantalla");
    }

    private RespuestaChat listarPendientes() {
        List<String> filas = new ArrayList<>();
        String sql = "SELECT id_incidencia, asunto, fecha_creacion FROM INCIDENCIAS_CONTACTO WHERE estado = 'pendiente' ORDER BY fecha_creacion ASC";
        try (Connection c = DatabaseConfig.getDataSource().getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setMaxRows(5);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String asunto = rs.getString("asunto");
                    filas.add("#" + rs.getInt("id_incidencia") + " · " + (asunto == null ? "Sin asunto" : asunto) + " · hace " + Tiempo.hace(Tiempo.utc(rs, "fecha_creacion")));
                }
            }
        } catch (SQLException e) {
            return RespuestaChat.texto("No pude consultar los tickets en este momento.");
        }
        if (filas.isEmpty()) return RespuestaChat.texto("No hay mensajes de clientes pendientes.").chip("¿Cuántos tickets pendientes hay?");
        return RespuestaChat.texto("Los más antiguos sin resolver:\n" + String.join("\n", filas))
                .accion("🎫 Ir a Incidencias", "vista", "incidencias").chip("¿Cuántos tickets pendientes hay?");
    }

    // ------------------------------------------------------------------ SQL auxiliar
    private static int contar(Connection c, String sql) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    /** Tickets pasados a "resuelto" (por un analista concreto o por todos) desde una fecha (o desde siempre). */
    static int resueltos(Connection c, Integer idAdmin, Timestamp desde) throws SQLException {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM HISTORIAL_ATENCION WHERE estado_nuevo = 'resuelto'");
        if (idAdmin != null) sql.append(" AND id_admin = ?");
        if (desde != null) sql.append(" AND fecha_evento >= ?");
        try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
            int i = 1;
            if (idAdmin != null) ps.setInt(i++, idAdmin);
            if (desde != null) ps.setTimestamp(i, desde);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }
}
