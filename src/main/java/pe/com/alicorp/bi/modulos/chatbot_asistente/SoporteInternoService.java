package pe.com.alicorp.bi.modulos.chatbot_asistente;

import pe.com.alicorp.bi.config.DatabaseConfig;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Mensajería entre analistas y superadmin a través del chatbot. Cada analista tiene UN hilo; todos los
 * superadmin ven los hilos como bandeja compartida. Se sincroniza por consulta periódica (sin WebSockets).
 */
public class SoporteInternoService {

    public boolean enviar(int idHilo, int idAutor, boolean deAnalista, String texto) {
        if (!EsquemaComunicacion.asegurar() || idHilo < 0 || idAutor < 0) return false;
        String t = texto == null ? "" : texto.trim();
        if (t.isEmpty()) return false;
        if (t.length() > 600) t = t.substring(0, 600);
        try (Connection c = DatabaseConfig.getDataSource().getConnection()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO MENSAJES_INTERNOS (id_hilo, id_autor, de_analista, texto) VALUES (?, ?, ?, ?)")) {
                ps.setInt(1, idHilo);
                ps.setInt(2, idAutor);
                ps.setInt(3, deAnalista ? 1 : 0);
                ps.setString(4, t);
                ps.executeUpdate();
            }
            if (!deAnalista) {   // el superadmin que responde ya vio lo que el analista escribió antes
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE MENSAJES_INTERNOS SET leido = 1 WHERE id_hilo = ? AND de_analista = 1 AND leido = 0")) {
                    ps.setInt(1, idHilo);
                    ps.executeUpdate();
                }
            }
            return true;
        } catch (SQLException e) {
            System.err.println("[SOPORTE] enviar: " + e.getMessage());
            return false;
        }
    }

    /** Mensajes del hilo posteriores a "desdeId". Al leerlos, quedan marcados como leídos para quien consulta. */
    public List<Map<String, Object>> mensajes(int idHilo, int desdeId, boolean lectorEsAnalista, int idLector) {
        List<Map<String, Object>> lista = new ArrayList<>();
        if (!EsquemaComunicacion.asegurar() || idHilo < 0) return lista;
        String sql = """
            SELECT m.id_mensaje, m.id_autor, m.de_analista, m.texto, m.created_at, a.nombre_completo AS autor
            FROM MENSAJES_INTERNOS m
            INNER JOIN ADMINISTRADORES a ON a.id_admin = m.id_autor
            WHERE m.id_hilo = ? AND m.id_mensaje > ?
            ORDER BY m.id_mensaje ASC
            """;
        try (Connection c = DatabaseConfig.getDataSource().getConnection()) {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, idHilo);
                ps.setInt(2, Math.max(0, desdeId));
                ps.setMaxRows(100);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Timestamp creado = Tiempo.utc(rs, "created_at");
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("id", rs.getInt("id_mensaje"));
                        m.put("texto", rs.getString("texto"));
                        m.put("autor", rs.getString("autor"));
                        m.put("propio", rs.getInt("id_autor") == idLector);
                        m.put("de_analista", rs.getInt("de_analista") == 1);
                        m.put("creado_en", Tiempo.iso(creado));
                        lista.add(m);
                    }
                }
            }
            if (!lista.isEmpty()) {
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE MENSAJES_INTERNOS SET leido = 1 WHERE id_hilo = ? AND de_analista = ? AND leido = 0")) {
                    ps.setInt(1, idHilo);
                    ps.setInt(2, lectorEsAnalista ? 0 : 1);   // el analista lee lo del superadmin; el superadmin lee lo del analista
                    ps.executeUpdate();
                }
            }
        } catch (SQLException e) {
            System.err.println("[SOPORTE] mensajes: " + e.getMessage());
        }
        return lista;
    }

    public int noLeidosParaAnalista(int idHilo) {
        return contar("SELECT COUNT(*) FROM MENSAJES_INTERNOS WHERE id_hilo = ? AND de_analista = 0 AND leido = 0", idHilo);
    }

    public int noLeidosParaSuperadmin() {
        return contar("SELECT COUNT(*) FROM MENSAJES_INTERNOS WHERE de_analista = 1 AND leido = 0", -1);
    }

    private int contar(String sql, int param) {
        if (!EsquemaComunicacion.asegurar()) return 0;
        try (Connection c = DatabaseConfig.getDataSource().getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            if (param >= 0) ps.setInt(1, param);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getInt(1) : 0; }
        } catch (SQLException e) {
            return 0;
        }
    }

    /** Bandeja del superadmin: un renglón por analista con conversación. */
    public List<Map<String, Object>> hilos() {
        List<Map<String, Object>> lista = new ArrayList<>();
        if (!EsquemaComunicacion.asegurar()) return lista;
        String sql = """
            SELECT m.id_hilo, a.nombre_completo, a.usuario, MAX(m.id_mensaje) AS ultimo,
                   SUM(CASE WHEN m.de_analista = 1 AND m.leido = 0 THEN 1 ELSE 0 END) AS no_leidos
            FROM MENSAJES_INTERNOS m
            INNER JOIN ADMINISTRADORES a ON a.id_admin = m.id_hilo
            GROUP BY m.id_hilo, a.nombre_completo, a.usuario
            ORDER BY MAX(m.id_mensaje) DESC
            """;
        try (Connection c = DatabaseConfig.getDataSource().getConnection()) {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setMaxRows(12);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> h = new LinkedHashMap<>();
                        h.put("id_hilo", rs.getInt("id_hilo"));
                        h.put("nombre", rs.getString("nombre_completo"));
                        h.put("usuario", rs.getString("usuario"));
                        h.put("ultimo", rs.getInt("ultimo"));
                        h.put("no_leidos", rs.getInt("no_leidos"));
                        lista.add(h);
                    }
                }
            }
            for (Map<String, Object> h : lista) {
                try (PreparedStatement ps = c.prepareStatement("SELECT texto, created_at FROM MENSAJES_INTERNOS WHERE id_mensaje = ?")) {
                    ps.setInt(1, (Integer) h.get("ultimo"));
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            String t = rs.getString("texto");
                            h.put("vista_previa", t.length() > 60 ? t.substring(0, 60) + "…" : t);
                            h.put("hace", Tiempo.hace(Tiempo.utc(rs, "created_at")));
                        }
                    }
                }
            }
        } catch (SQLException e) {
            System.err.println("[SOPORTE] hilos: " + e.getMessage());
        }
        return lista;
    }

    /** ¿Hay algún superadmin con latido en los últimos 60 s? (mismo criterio que el monitor de sesiones). */
    public boolean superadminEnLinea() {
        String sql = """
            SELECT MAX(act.ultimo_latido) AS l
            FROM ACTIVIDAD_USUARIOS act
            INNER JOIN ADMINISTRADORES a ON a.id_admin = act.id_admin
            INNER JOIN ROLES_SEGURIDAD r ON r.id_rol = a.id_rol
            INNER JOIN ESTADOS_USUARIO e ON e.id_estado = a.id_estado
            WHERE r.codigo_rol = 'superadmin' AND e.codigo_estado = 'activo'
            """;
        try (Connection c = DatabaseConfig.getDataSource().getConnection();
             PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                Timestamp l = Tiempo.utc(rs, "l");
                if (l != null) {
                    long diff = System.currentTimeMillis() - l.getTime();
                    return diff >= -5000 && diff <= 60000;
                }
            }
        } catch (SQLException e) {
            System.err.println("[SOPORTE] superadminEnLinea: " + e.getMessage());
        }
        return false;
    }
}
