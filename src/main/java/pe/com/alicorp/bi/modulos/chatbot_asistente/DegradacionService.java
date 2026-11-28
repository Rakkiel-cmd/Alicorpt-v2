package pe.com.alicorp.bi.modulos.chatbot_asistente;

import pe.com.alicorp.bi.config.DatabaseConfig;
import pe.com.alicorp.bi.modulos.acceso_biometria.ServicioSeguridadRelacional;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Degradar a un Super Admin exige DOBLE CONFIRMACIÓN de dos Super Admin DISTINTOS al afectado:
 * uno solicita y otro aprueba (o rechaza). Hasta entonces el rol no cambia.
 * Reglas: ni quien solicita ni quien aprueba/rechaza puede ser el afectado, por lo que se necesitan al menos 3 Super Admin activos
 * (dos confirman y uno es degradado); la solicitud caduca a las 24 h.
 */
public class DegradacionService {

    private static final Duration CADUCIDAD = Duration.ofHours(24);
    static final int MINIMO_SUPERADMINS = 3;
    private final ServicioSeguridadRelacional seguridad;

    public DegradacionService(ServicioSeguridadRelacional seguridad) {
        this.seguridad = seguridad;
    }

    private static boolean caducada(Timestamp creado) {
        return creado != null && creado.toInstant().plus(CADUCIDAD).isBefore(Instant.now());
    }

    private int superadminsActivos(Connection c) throws SQLException {
        String sql = """
            SELECT COUNT(*) FROM ADMINISTRADORES a
            INNER JOIN ROLES_SEGURIDAD r ON r.id_rol = a.id_rol
            INNER JOIN ESTADOS_USUARIO e ON e.id_estado = a.id_estado
            WHERE r.codigo_rol = 'superadmin' AND e.codigo_estado = 'activo'
            """;
        try (PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    /** @return null si la solicitud quedó registrada; si no, el motivo. */
    public String solicitar(String solicitante, String objetivo, String motivo) {
        if (!EsquemaComunicacion.asegurar()) return "No se pudo preparar la base de datos.";
        Map<String, Object> sol = seguridad.obtenerPerfilUsuario3FN(solicitante);
        if (!UsuarioChat.esSuper(sol)) return "No autorizado.";
        Map<String, Object> obj = objetivo == null || objetivo.isBlank() ? null : seguridad.obtenerPerfilUsuario3FN(objetivo.trim());
        if (obj == null) return "El colaborador indicado no existe.";
        if (!"superadmin".equalsIgnoreCase(String.valueOf(obj.get("rol")))) return "@" + obj.get("usuario") + " ya es Analista.";
        int idSol = UsuarioChat.idAdmin(sol), idObj = UsuarioChat.idAdmin(obj);
        if (idSol == idObj) return "No puedes solicitar tu propia degradación; pídelo a otro Super Admin.";
        String m = motivo == null ? "" : motivo.trim();
        if (m.length() > 300) m = m.substring(0, 300);
        try (Connection c = DatabaseConfig.getDataSource().getConnection()) {
            if (superadminsActivos(c) < MINIMO_SUPERADMINS) {
                return "Para degradar a un Super Admin se necesitan al menos " + MINIMO_SUPERADMINS
                        + " Super Admin activos: dos lo confirman y el tercero es el degradado. Ahora hay menos.";
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT created_at FROM SOLICITUDES_DEGRADACION WHERE id_objetivo = ? AND estado_solicitud = 'pendiente'")) {
                ps.setInt(1, idObj);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) if (!caducada(Tiempo.utc(rs, "created_at"))) return "Ya hay una solicitud pendiente para @" + obj.get("usuario") + ".";
                }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO SOLICITUDES_DEGRADACION (id_objetivo, id_solicitante, motivo) VALUES (?, ?, ?)")) {
                ps.setInt(1, idObj);
                ps.setInt(2, idSol);
                if (m.isEmpty()) ps.setNull(3, java.sql.Types.VARCHAR); else ps.setString(3, m);
                ps.executeUpdate();
            }
        } catch (SQLException e) {
            return "No se pudo registrar la solicitud: " + e.getMessage();
        }
        seguridad.registrarAuditoria3FN(solicitante, String.valueOf(obj.get("usuario")), "SOLICITUD_DEGRADACION",
                "Pendiente de aprobación de otro Super Admin" + (m.isEmpty() ? "" : " · Motivo: " + m));
        return null;
    }

    public List<Map<String, Object>> listar() {
        List<Map<String, Object>> lista = new ArrayList<>();
        if (!EsquemaComunicacion.asegurar()) return lista;
        String sql = """
            SELECT s.id_solicitud, o.usuario AS objetivo, o.nombre_completo AS objetivo_nombre, sol.usuario AS solicitante,
                   ap.usuario AS aprobador, s.motivo, s.estado_solicitud, s.created_at
            FROM SOLICITUDES_DEGRADACION s
            INNER JOIN ADMINISTRADORES o   ON o.id_admin   = s.id_objetivo
            INNER JOIN ADMINISTRADORES sol ON sol.id_admin = s.id_solicitante
            LEFT  JOIN ADMINISTRADORES ap  ON ap.id_admin  = s.id_aprobador
            ORDER BY s.created_at DESC
            """;
        try (Connection c = DatabaseConfig.getDataSource().getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setMaxRows(20);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Timestamp creado = Tiempo.utc(rs, "created_at");
                    String est = rs.getString("estado_solicitud");
                    String ui = "aprobada".equalsIgnoreCase(est) ? "aprobado" : "rechazada".equalsIgnoreCase(est) ? "rechazado" : "pendiente";
                    if ("pendiente".equals(ui) && caducada(creado)) ui = "expirado";
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getInt("id_solicitud"));
                    m.put("objetivo", rs.getString("objetivo"));
                    m.put("objetivo_nombre", rs.getString("objetivo_nombre"));
                    m.put("solicitado_por", rs.getString("solicitante"));
                    m.put("aprobado_por", rs.getString("aprobador"));
                    m.put("motivo", rs.getString("motivo") == null ? "" : rs.getString("motivo"));
                    m.put("estado", ui);
                    m.put("creado_en", Tiempo.iso(creado));
                    lista.add(m);
                }
            }
        } catch (SQLException e) {
            System.err.println("[DEGRADACION] listar: " + e.getMessage());
        }
        return lista;
    }

    /** Solicitudes pendientes (no caducadas) que ese superadmin puede resolver: ni las que pidió él mismo ni las que lo tienen a él como afectado. */
    public int pendientesParaAprobar(String usuarioSuper) {
        int n = 0;
        for (Map<String, Object> s : listar()) {
            if ("pendiente".equals(s.get("estado")) && !String.valueOf(s.get("solicitado_por")).equalsIgnoreCase(usuarioSuper)
                    && !String.valueOf(s.get("objetivo")).equalsIgnoreCase(usuarioSuper)) n++;
        }
        return n;
    }

    public int pendientesTotal() {
        int n = 0;
        for (Map<String, Object> s : listar()) if ("pendiente".equals(s.get("estado"))) n++;
        return n;
    }

    /** @return null si se resolvió; si no, el motivo. */
    public String resolver(int idSolicitud, String aprobador, boolean aprobar) {
        if (!EsquemaComunicacion.asegurar()) return "No se pudo preparar la base de datos.";
        Map<String, Object> ap = seguridad.obtenerPerfilUsuario3FN(aprobador);
        if (!UsuarioChat.esSuper(ap)) return "No autorizado.";
        int idAp = UsuarioChat.idAdmin(ap);
        try (Connection c = DatabaseConfig.getDataSource().getConnection()) {
            int idObj = -1, idSol = -1;
            Timestamp creado = null;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT id_objetivo, id_solicitante, created_at FROM SOLICITUDES_DEGRADACION WHERE id_solicitud = ? AND estado_solicitud = 'pendiente'")) {
                ps.setInt(1, idSolicitud);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) { idObj = rs.getInt(1); idSol = rs.getInt(2); creado = Tiempo.utc(rs, "created_at"); }
                }
            }
            if (idObj < 0) return "Solicitud no encontrada o ya procesada.";
            String usrObj = nombreUsuario(c, idObj), usrSol = nombreUsuario(c, idSol);

            if (aprobar && caducada(creado)) {
                cerrar(c, idSolicitud, idAp, "rechazada");
                return "La solicitud expiró (24 h). Genera una nueva.";
            }
            if (idAp == idObj) return "El colaborador afectado no participa en la decisión: no puede aprobar ni rechazar su propia degradación.";
            if (aprobar) {
                if (idAp == idSol) return "Otro SuperAdmin distinto debe aprobar esta solicitud (doble confirmación).";
                if (superadminsActivos(c) < MINIMO_SUPERADMINS) {
                    return "Ya no hay suficientes Super Admin activos (se necesitan " + MINIMO_SUPERADMINS + ") para aprobar esta degradación.";
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE ADMINISTRADORES SET id_rol = (SELECT id_rol FROM ROLES_SEGURIDAD WHERE codigo_rol = 'analista') WHERE id_admin = ?")) {
                    ps.setInt(1, idObj);
                    ps.executeUpdate();
                }
                cerrar(c, idSolicitud, idAp, "aprobada");
                seguridad.registrarAuditoria3FN(aprobador, usrObj, "DEGRADACION_ROL",
                        "Rol cambiado a analista (solicitó @" + usrSol + ", aprobó @" + aprobador + ")");
            } else {
                cerrar(c, idSolicitud, idAp, "rechazada");
                seguridad.registrarAuditoria3FN(aprobador, usrObj, "RECHAZO_DEGRADACION", "Solicitud de @" + usrSol + " rechazada");
            }
            return null;
        } catch (SQLException e) {
            return e.getMessage();
        }
    }

    private static void cerrar(Connection c, int id, int idAp, String estado) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE SOLICITUDES_DEGRADACION SET estado_solicitud = ?, id_aprobador = ?, resolved_at = CURRENT_TIMESTAMP WHERE id_solicitud = ?")) {
            ps.setString(1, estado);
            ps.setInt(2, idAp);
            ps.setInt(3, id);
            ps.executeUpdate();
        }
    }

    private static String nombreUsuario(Connection c, int idAdmin) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT usuario FROM ADMINISTRADORES WHERE id_admin = ?")) {
            ps.setInt(1, idAdmin);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getString(1) : "?"; }
        }
    }
}
