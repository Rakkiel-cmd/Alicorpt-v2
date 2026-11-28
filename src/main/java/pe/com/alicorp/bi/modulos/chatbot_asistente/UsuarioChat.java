package pe.com.alicorp.bi.modulos.chatbot_asistente;

import io.javalin.http.Context;
import pe.com.alicorp.bi.modulos.acceso_biometria.ServicioSeguridadRelacional;

import java.util.Map;

/** Identificación del usuario en los endpoints del chatbot y de comunicación (sesión del servidor o campo "usuario", como el resto del proyecto). */
final class UsuarioChat {

    private UsuarioChat() {}

    static Map<String, Object> perfilActivo(Context ctx, ServicioSeguridadRelacional seguridad, Object usuarioSolicitado) {
        Object deSesion = ctx.req().getSession(false) != null ? ctx.req().getSession(false).getAttribute("usuario") : null;
        String usuario = deSesion != null ? String.valueOf(deSesion)
                : (usuarioSolicitado != null ? String.valueOf(usuarioSolicitado).trim() : "");
        if (usuario.isBlank()) return null;
        Map<String, Object> perfil = seguridad.obtenerPerfilUsuario3FN(usuario);
        if (perfil == null || !"activo".equalsIgnoreCase(String.valueOf(perfil.get("estado")))) return null;
        return perfil;
    }

    static boolean esSuper(Map<String, Object> perfil) {
        return perfil != null && (Boolean.TRUE.equals(perfil.get("es_superadmin"))
                || "superadmin".equalsIgnoreCase(String.valueOf(perfil.get("rol"))));
    }

    static int idAdmin(Map<String, Object> perfil) {
        return perfil != null && perfil.get("id_admin") instanceof Number n ? n.intValue() : -1;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> cuerpo(Context ctx) {
        try {
            Map<String, Object> m = ctx.bodyAsClass(Map.class);
            return m != null ? m : Map.of();
        } catch (RuntimeException e) {
            return Map.of();
        }
    }

    static String texto(Map<String, Object> body, String clave, int max) {
        Object v = body.get(clave);
        String s = v == null ? "" : String.valueOf(v).trim();
        return s.length() > max ? s.substring(0, max) : s;
    }
}
