package pe.com.alicorp.bi.modulos.chatbot_asistente;

import io.javalin.Javalin;
import pe.com.alicorp.bi.modulos.acceso_biometria.ServicioSeguridadRelacional;
import pe.com.alicorp.bi.modulos.tienda_buscador_ia.ServicioBuscadorIA;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Endpoints REST de los tres chatbots (no son agentes: responden y consultan, no ejecutan acciones).
 *   POST /api/chatbot/cliente           → público (tienda y portal)
 *   POST /api/chatbot/contexto          → rol del usuario logueado (decide qué chatbot se muestra en el dashboard)
 *   POST /api/chatbot/analista          → analistas y superadmins activos
 *   GET  /api/chatbot/analista/pulso    → conteos, anuncios y mensajes sin leer para las notificaciones emergentes
 *   POST /api/chatbot/admin             → solo superadmin activo
 *   GET  /api/chatbot/admin/pulso       → mensajes de analistas y aprobaciones pendientes (solo superadmin)
 * El usuario se toma de la sesión del servidor y, si no hay, del campo "usuario" (mismo criterio que el resto del proyecto).
 */
public final class ChatbotController {

    private ChatbotController() {}

    public static void registrar(Javalin app, ServicioBuscadorIA buscador, ServicioSeguridadRelacional seguridad,
                                 AnunciosService anuncios, DegradacionService degradacion, SoporteInternoService soporte) {
        ChatbotClienteService cliente = new ChatbotClienteService(buscador);
        ChatbotAnalistaService analista = new ChatbotAnalistaService(anuncios, soporte);
        ChatbotAdminService admin = new ChatbotAdminService(anuncios, degradacion, soporte);

        app.post("/api/chatbot/cliente", ctx -> {
            Map<String, Object> body = UsuarioChat.cuerpo(ctx);
            ctx.json(cliente.responder(UsuarioChat.texto(body, "mensaje", 400), ctx.ip()));
        });

        app.post("/api/chatbot/contexto", ctx -> {
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, UsuarioChat.cuerpo(ctx).get("usuario"));
            if (perfil == null) {
                ctx.status(401).json(Map.of("success", false, "message", "Sin sesión activa."));
                return;
            }
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("success", true);
            r.put("usuario", perfil.get("usuario"));
            r.put("nombre", perfil.get("nombre_completo"));
            r.put("rol", UsuarioChat.esSuper(perfil) ? "admin" : "analista");
            r.put("ia_habilitada", AsistenteIAOpcional.compartido().habilitada());
            r.put("chips_analista", ChatbotAnalistaService.chipsIniciales());
            r.put("chips_admin", ChatbotAdminService.chipsIniciales());
            ctx.json(r);
        });

        app.post("/api/chatbot/analista", ctx -> {
            Map<String, Object> body = UsuarioChat.cuerpo(ctx);
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, body.get("usuario"));
            if (perfil == null) { sinAcceso(ctx); return; }
            ctx.json(analista.responder(UsuarioChat.texto(body, "mensaje", 400), String.valueOf(perfil.get("usuario")),
                    UsuarioChat.idAdmin(perfil), ContextoPantalla.desde(body), UsuarioChat.texto(body, "tema", 60)));
        });

        app.get("/api/chatbot/analista/pulso", ctx -> {
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, ctx.queryParam("usuario"));
            if (perfil == null) { sinAcceso(ctx); return; }
            ctx.json(analista.mensajePulso(String.valueOf(perfil.get("usuario")), UsuarioChat.idAdmin(perfil)));
        });

        app.post("/api/chatbot/admin", ctx -> {
            Map<String, Object> body = UsuarioChat.cuerpo(ctx);
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, body.get("usuario"));
            if (!UsuarioChat.esSuper(perfil)) { sinAcceso(ctx); return; }
            ctx.json(admin.responder(UsuarioChat.texto(body, "mensaje", 400), String.valueOf(perfil.get("usuario")),
                    ContextoPantalla.desde(body), UsuarioChat.texto(body, "tema", 60)));
        });

        app.get("/api/chatbot/admin/pulso", ctx -> {
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, ctx.queryParam("usuario"));
            if (!UsuarioChat.esSuper(perfil)) { sinAcceso(ctx); return; }
            ctx.json(admin.pulso(String.valueOf(perfil.get("usuario"))));
        });
    }

    private static void sinAcceso(io.javalin.http.Context ctx) {
        ctx.status(403).json(Map.of("success", false, "message", "No tienes acceso a este asistente."));
    }
}
