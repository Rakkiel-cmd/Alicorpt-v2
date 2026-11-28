package pe.com.alicorp.bi.modulos.chatbot_asistente;

import pe.com.alicorp.bi.config.DatabaseConfig;
import pe.com.alicorp.bi.modulos.acceso_biometria.ServicioSeguridadRelacional;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Anuncios que escribe un superadmin para el personal analista. Se leen a través del chatbot de analista. */
public class AnunciosService {

    private static final Set<String> PRIORIDADES = Set.of("normal", "importante", "urgente");
    private final ServicioSeguridadRelacional seguridad;

    public AnunciosService(ServicioSeguridadRelacional seguridad) {
        this.seguridad = seguridad;
    }

    /** @return null si se publicó; si no, el motivo del rechazo. */
    public String publicar(String autor, String titulo, String mensaje, String prioridad, int diasVigencia) {
        if (!EsquemaComunicacion.asegurar()) return "No se pudo preparar la base de datos de anuncios.";
        Map<String, Object> perfil = seguridad.obtenerPerfilUsuario3FN(autor);
        if (!UsuarioChat.esSuper(perfil)) return "Solo un Super Admin puede publicar anuncios.";
        titulo = titulo == null ? "" : titulo.trim();
        mensaje = mensaje == null ? "" : mensaje.trim();
        if (titulo.length() < 3) return "Escribe un título de al menos 3 caracteres.";
        if (mensaje.length() < 5) return "Escribe el mensaje del anuncio.";
        if (titulo.length() > 120) titulo = titulo.substring(0, 120);
        if (mensaje.length() > 1500) mensaje = mensaje.substring(0, 1500);
        String prio = prioridad == null ? "normal" : prioridad.trim().toLowerCase();
        if (!PRIORIDADES.contains(prio)) prio = "normal";
        int dias = Math.max(0, Math.min(diasVigencia, 365));
        String sql = "INSERT INTO ANUNCIOS_PERSONAL (titulo, mensaje, prioridad, id_autor, dias_vigencia) VALUES (?, ?, ?, ?, ?)";
        try (Connection c = DatabaseConfig.getDataSource().getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, titulo);
            ps.setString(2, mensaje);
            ps.setString(3, prio);
            ps.setInt(4, UsuarioChat.idAdmin(perfil));
            ps.setInt(5, dias);
            ps.executeUpdate();
        } catch (SQLException e) {
            return "No se pudo publicar: " + e.getMessage();
        }
        seguridad.registrarAuditoria3FN(autor, null, "ANUNCIO_PUBLICADO", prio + " · " + titulo);
        return null;
    }

    public String retirar(String usuario, int idAnuncio) {
        if (!EsquemaComunicacion.asegurar()) return "Base de datos no disponible.";
        Map<String, Object> perfil = seguridad.obtenerPerfilUsuario3FN(usuario);
        if (!UsuarioChat.esSuper(perfil)) return "Solo un Super Admin puede retirar anuncios.";
        try (Connection c = DatabaseConfig.getDataSource().getConnection();
             PreparedStatement ps = c.prepareStatement("UPDATE ANUNCIOS_PERSONAL SET activo = 0 WHERE id_anuncio = ?")) {
            ps.setInt(1, idAnuncio);
            ps.executeUpdate();
        } catch (SQLException e) {
            return e.getMessage();
        }
        seguridad.registrarAuditoria3FN(usuario, null, "ANUNCIO_RETIRADO", "Anuncio #" + idAnuncio);
        return null;
    }

    private static boolean vigente(Timestamp creado, int dias) {
        if (dias <= 0 || creado == null) return true;
        return creado.toInstant().plusSeconds(dias * 86400L).isAfter(Instant.now());
    }

    /** Anuncios vigentes con la marca de leído para ese analista. */
    public List<Map<String, Object>> vigentesPara(int idAdmin) {
        List<Map<String, Object>> lista = new ArrayList<>();
        if (!EsquemaComunicacion.asegurar() || idAdmin < 0) return lista;
        String sql = """
            SELECT a.id_anuncio, a.titulo, a.mensaje, a.prioridad, a.dias_vigencia, a.created_at, au.nombre_completo AS autor,
                   CASE WHEN l.id_admin IS NULL THEN 0 ELSE 1 END AS leido
            FROM ANUNCIOS_PERSONAL a
            INNER JOIN ADMINISTRADORES au ON au.id_admin = a.id_autor
            LEFT JOIN ANUNCIOS_LECTURAS l ON l.id_anuncio = a.id_anuncio AND l.id_admin = ?
            WHERE a.activo = 1
            ORDER BY a.created_at DESC
            """;
        try (Connection c = DatabaseConfig.getDataSource().getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, idAdmin);
            ps.setMaxRows(40);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next() && lista.size() < 15) {
                    Timestamp creado = Tiempo.utc(rs, "created_at");
                    if (!vigente(creado, rs.getInt("dias_vigencia"))) continue;
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getInt("id_anuncio"));
                    m.put("titulo", rs.getString("titulo"));
                    m.put("mensaje", rs.getString("mensaje"));
                    m.put("prioridad", rs.getString("prioridad"));
                    m.put("autor", rs.getString("autor"));
                    m.put("creado_en", Tiempo.iso(creado));
                    m.put("hace", Tiempo.hace(creado));
                    m.put("leido", rs.getInt("leido") == 1);
                    lista.add(m);
                }
            }
        } catch (SQLException e) {
            System.err.println("[ANUNCIOS] vigentesPara: " + e.getMessage());
        }
        return lista;
    }

    public int noLeidos(int idAdmin) {
        int n = 0;
        for (Map<String, Object> a : vigentesPara(idAdmin)) if (!Boolean.TRUE.equals(a.get("leido"))) n++;
        return n;
    }

    public void marcarLeidos(int idAdmin, List<Integer> ids) {
        if (!EsquemaComunicacion.asegurar() || idAdmin < 0 || ids.isEmpty()) return;
        try (Connection c = DatabaseConfig.getDataSource().getConnection()) {
            for (int id : ids) {
                boolean existe;
                try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM ANUNCIOS_LECTURAS WHERE id_anuncio = ? AND id_admin = ?")) {
                    ps.setInt(1, id);
                    ps.setInt(2, idAdmin);
                    try (ResultSet rs = ps.executeQuery()) { existe = rs.next() && rs.getInt(1) > 0; }
                }
                if (existe) continue;
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO ANUNCIOS_LECTURAS (id_anuncio, id_admin) VALUES (?, ?)")) {
                    ps.setInt(1, id);
                    ps.setInt(2, idAdmin);
                    ps.executeUpdate();
                } catch (SQLException ignorarDuplicado) { /* dos lecturas simultáneas: ya quedó registrada */ }
            }
        } catch (SQLException e) {
            System.err.println("[ANUNCIOS] marcarLeidos: " + e.getMessage());
        }
    }

    /** Vista del superadmin: todos los anuncios no retirados con cuántos analistas ya los leyeron. */
    public Map<String, Object> listarParaSuperadmin() {
        Map<String, Object> r = new LinkedHashMap<>();
        List<Map<String, Object>> lista = new ArrayList<>();
        int totalAnalistas = 0;
        if (EsquemaComunicacion.asegurar()) {
            String sql = """
                SELECT a.id_anuncio, a.titulo, a.mensaje, a.prioridad, a.dias_vigencia, a.created_at, au.nombre_completo AS autor,
                       (SELECT COUNT(*) FROM ANUNCIOS_LECTURAS l
                          INNER JOIN ADMINISTRADORES r2 ON r2.id_admin = l.id_admin
                          INNER JOIN ROLES_SEGURIDAD ro ON ro.id_rol = r2.id_rol
                        WHERE l.id_anuncio = a.id_anuncio AND ro.codigo_rol = 'analista') AS lecturas
                FROM ANUNCIOS_PERSONAL a
                INNER JOIN ADMINISTRADORES au ON au.id_admin = a.id_autor
                WHERE a.activo = 1
                ORDER BY a.created_at DESC
                """;
            try (Connection c = DatabaseConfig.getDataSource().getConnection()) {
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setMaxRows(30);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            Timestamp creado = Tiempo.utc(rs, "created_at");
                            int dias = rs.getInt("dias_vigencia");
                            Map<String, Object> m = new LinkedHashMap<>();
                            m.put("id", rs.getInt("id_anuncio"));
                            m.put("titulo", rs.getString("titulo"));
                            m.put("mensaje", rs.getString("mensaje"));
                            m.put("prioridad", rs.getString("prioridad"));
                            m.put("autor", rs.getString("autor"));
                            m.put("creado_en", Tiempo.iso(creado));
                            m.put("dias_vigencia", dias);
                            m.put("vigente", vigente(creado, dias));
                            m.put("lecturas", rs.getInt("lecturas"));
                            lista.add(m);
                        }
                    }
                }
                String sqlTotal = """
                    SELECT COUNT(*) FROM ADMINISTRADORES a
                    INNER JOIN ROLES_SEGURIDAD r ON r.id_rol = a.id_rol
                    INNER JOIN ESTADOS_USUARIO e ON e.id_estado = a.id_estado
                    WHERE r.codigo_rol = 'analista' AND e.codigo_estado = 'activo'
                    """;
                try (PreparedStatement ps = c.prepareStatement(sqlTotal); ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) totalAnalistas = rs.getInt(1);
                }
            } catch (SQLException e) {
                System.err.println("[ANUNCIOS] listarParaSuperadmin: " + e.getMessage());
            }
        }
        r.put("anuncios", lista);
        r.put("total_analistas", totalAnalistas);
        return r;
    }
}
