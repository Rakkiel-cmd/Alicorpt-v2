package pe.com.alicorp.bi.modulos.chatbot_asistente;

import io.javalin.Javalin;
import io.javalin.http.Context;
import pe.com.alicorp.bi.modulos.acceso_biometria.ServicioSeguridadRelacional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Comunicación interna del equipo:
 *  - Anuncios del superadmin para analistas (bloque en Gestión de Equipo + notificación en el chatbot de analista).
 *  - Degradación de superadmin con doble aprobación (bloque en Seguridad, junto a las solicitudes de llave).
 *  - Hilos de mensajes analista ↔ superadmin (se usan desde el chatbot).
 */
public final class EquipoComunicacionController {

    private EquipoComunicacionController() {}

    public static void registrar(Javalin app, ServicioSeguridadRelacional seguridad, AnunciosService anuncios,
                                 DegradacionService degradacion, SoporteInternoService soporte) {

        // ------------------------------------------------------------ ANUNCIOS
        app.get("/api/anuncios/mios", ctx -> {
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, ctx.queryParam("usuario"));
            if (perfil == null) { denegar(ctx, 401, "Sin sesión activa."); return; }
            List<Map<String, Object>> lista = anuncios.vigentesPara(UsuarioChat.idAdmin(perfil));
            long noLeidos = lista.stream().filter(a -> !Boolean.TRUE.equals(a.get("leido"))).count();
            ctx.json(Map.of("success", true, "anuncios", lista, "no_leidos", noLeidos));
        });

        app.post("/api/anuncios/leer", ctx -> {
            Map<String, Object> body = UsuarioChat.cuerpo(ctx);
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, body.get("usuario"));
            if (perfil == null) { denegar(ctx, 401, "Sin sesión activa."); return; }
            List<Integer> ids = new ArrayList<>();
            if (body.get("ids") instanceof List<?> l) {
                for (Object o : l) if (o instanceof Number n) ids.add(n.intValue());
            }
            anuncios.marcarLeidos(UsuarioChat.idAdmin(perfil), ids);
            ctx.json(Map.of("success", true));
        });

        app.get("/api/superadmin/anuncios", ctx -> {
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, ctx.queryParam("usuario"));
            if (!UsuarioChat.esSuper(perfil)) { denegar(ctx, 403, "Exclusivo para Super Administradores."); return; }
            Map<String, Object> r = new LinkedHashMap<>(anuncios.listarParaSuperadmin());
            r.put("success", true);
            ctx.json(r);
        });

        app.post("/api/superadmin/anuncios", ctx -> {
            Map<String, Object> body = UsuarioChat.cuerpo(ctx);
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, body.get("usuario"));
            if (!UsuarioChat.esSuper(perfil)) { denegar(ctx, 403, "Exclusivo para Super Administradores."); return; }
            int dias = 0;
            try { dias = Integer.parseInt(String.valueOf(body.getOrDefault("dias", "0")).trim()); } catch (NumberFormatException ignored) {}
            String err = anuncios.publicar(String.valueOf(perfil.get("usuario")), UsuarioChat.texto(body, "titulo", 120),
                    UsuarioChat.texto(body, "mensaje", 1500), UsuarioChat.texto(body, "prioridad", 12), dias);
            if (err != null) { denegar(ctx, 400, err); return; }
            ctx.json(Map.of("success", true, "message", "Anuncio publicado. Los analistas lo recibirán en su asistente."));
        });

        app.post("/api/superadmin/anuncios/retirar", ctx -> {
            Map<String, Object> body = UsuarioChat.cuerpo(ctx);
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, body.get("usuario"));
            if (!UsuarioChat.esSuper(perfil)) { denegar(ctx, 403, "Exclusivo para Super Administradores."); return; }
            int id = 0;
            try { id = Integer.parseInt(String.valueOf(body.getOrDefault("id", "0")).trim()); } catch (NumberFormatException ignored) {}
            String err = anuncios.retirar(String.valueOf(perfil.get("usuario")), id);
            if (err != null) { denegar(ctx, 400, err); return; }
            ctx.json(Map.of("success", true, "message", "Anuncio retirado."));
        });

        // ------------------------------------------------------------ DEGRADACIÓN (doble aprobación)
        app.get("/api/superadmin/degradacion/solicitudes", ctx -> {
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, ctx.queryParam("usuario"));
            if (!UsuarioChat.esSuper(perfil)) { denegar(ctx, 403, "Exclusivo para Super Administradores."); return; }
            ctx.json(Map.of("success", true, "solicitudes", degradacion.listar()));
        });

        app.post("/api/superadmin/degradacion/solicitar", ctx -> {
            Map<String, Object> body = UsuarioChat.cuerpo(ctx);
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, body.get("usuario"));
            if (!UsuarioChat.esSuper(perfil)) { denegar(ctx, 403, "No autorizado."); return; }
            String pass = String.valueOf(body.getOrDefault("password", ""));
            if (pass.isEmpty()) { denegar(ctx, 400, "Ingresa tu contraseña para confirmar."); return; }
            if (!ServicioSeguridadRelacional.verificarPassword(pass, perfil.get("password_hash"))) {
                denegar(ctx, 401, "Contraseña de Super Admin incorrecta."); return;
            }
            String err = degradacion.solicitar(String.valueOf(perfil.get("usuario")), UsuarioChat.texto(body, "objetivo", 60),
                    UsuarioChat.texto(body, "motivo", 300));
            if (err != null) { denegar(ctx, 400, err); return; }
            ctx.json(Map.of("success", true, "message", "Solicitud creada. Otro Super Admin debe aprobarla; hasta entonces no cambia ningún rol."));
        });

        app.post("/api/superadmin/degradacion/aprobar", ctx -> resolver(ctx, seguridad, degradacion, true));
        app.post("/api/superadmin/degradacion/rechazar", ctx -> resolver(ctx, seguridad, degradacion, false));

        // ------------------------------------------------------------ HILOS analista ↔ superadmin
        app.get("/api/chatbot/hilo/estado", ctx -> {
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, ctx.queryParam("usuario"));
            if (perfil == null) { denegar(ctx, 401, "Sin sesión activa."); return; }
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("success", true);
            r.put("superadmin_en_linea", soporte.superadminEnLinea());
            r.put("no_leidos", UsuarioChat.esSuper(perfil) ? soporte.noLeidosParaSuperadmin() : soporte.noLeidosParaAnalista(UsuarioChat.idAdmin(perfil)));
            ctx.json(r);
        });

        app.get("/api/chatbot/hilo/lista", ctx -> {
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, ctx.queryParam("usuario"));
            if (!UsuarioChat.esSuper(perfil)) { denegar(ctx, 403, "Exclusivo para Super Administradores."); return; }
            ctx.json(Map.of("success", true, "hilos", soporte.hilos()));
        });

        // El superadmin inicia/retoma la conversación con un analista desde el directorio de colaboradores
        app.get("/api/chatbot/hilo/resolver", ctx -> {
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, ctx.queryParam("usuario"));
            if (!UsuarioChat.esSuper(perfil)) { denegar(ctx, 403, "Exclusivo para Super Administradores."); return; }
            String objetivo = ctx.queryParam("analista") == null ? "" : ctx.queryParam("analista").trim();
            Map<String, Object> analista = objetivo.isEmpty() ? null : seguridad.obtenerPerfilUsuario3FN(objetivo);
            if (analista == null) { denegar(ctx, 404, "El colaborador no existe."); return; }
            if (UsuarioChat.esSuper(analista)) { denegar(ctx, 400, "El chat es entre un analista y un Super Admin; elige a un analista."); return; }
            if (!"activo".equalsIgnoreCase(String.valueOf(analista.get("estado")))) { denegar(ctx, 400, "La cuenta de @" + analista.get("usuario") + " está suspendida y no puede leer mensajes."); return; }
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("success", true);
            r.put("id_hilo", UsuarioChat.idAdmin(analista));
            r.put("nombre", analista.get("nombre_completo"));
            ctx.json(r);
        });

        app.get("/api/chatbot/hilo/mensajes", ctx -> {
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, ctx.queryParam("usuario"));
            if (perfil == null) { denegar(ctx, 401, "Sin sesión activa."); return; }
            boolean esSuper = UsuarioChat.esSuper(perfil);
            int idLector = UsuarioChat.idAdmin(perfil);
            int hilo = esSuper ? entero(ctx.queryParam("hilo")) : idLector;   // un analista solo ve su propio hilo
            int desde = entero(ctx.queryParam("desde"));
            ctx.json(Map.of("success", true, "mensajes", soporte.mensajes(hilo, desde, !esSuper, idLector)));
        });

        app.post("/api/chatbot/hilo/enviar", ctx -> {
            Map<String, Object> body = UsuarioChat.cuerpo(ctx);
            Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, body.get("usuario"));
            if (perfil == null) { denegar(ctx, 401, "Sin sesión activa."); return; }
            boolean esSuper = UsuarioChat.esSuper(perfil);
            int idAutor = UsuarioChat.idAdmin(perfil);
            int hilo = esSuper ? entero(String.valueOf(body.getOrDefault("hilo", "-1"))) : idAutor;
            boolean ok = soporte.enviar(hilo, idAutor, !esSuper, UsuarioChat.texto(body, "texto", 600));
            ctx.status(ok ? 200 : 400).json(Map.of("success", ok, "message", ok ? "Enviado." : "No se pudo enviar el mensaje."));
        });
    }

    private static void resolver(Context ctx, ServicioSeguridadRelacional seguridad, DegradacionService degradacion, boolean aprobar) {
        Map<String, Object> body = UsuarioChat.cuerpo(ctx);
        Map<String, Object> perfil = UsuarioChat.perfilActivo(ctx, seguridad, body.get("usuario"));
        if (!UsuarioChat.esSuper(perfil)) { denegar(ctx, 403, "Exclusivo para Super Administradores."); return; }
        if (aprobar) {
            String pass = String.valueOf(body.getOrDefault("password", ""));
            if (pass.isEmpty()) { denegar(ctx, 400, "Ingresa tu contraseña para confirmar."); return; }
            if (!ServicioSeguridadRelacional.verificarPassword(pass, perfil.get("password_hash"))) {
                denegar(ctx, 401, "Contraseña de confirmación incorrecta."); return;
            }
        }
        String err = degradacion.resolver(entero(String.valueOf(body.getOrDefault("id", "0"))), String.valueOf(perfil.get("usuario")), aprobar);
        if (err != null) { denegar(ctx, 400, err); return; }
        ctx.json(Map.of("success", true, "message", aprobar ? "Degradación aprobada: el rol cambió a Analista." : "Solicitud rechazada."));
    }

    private static int entero(String s) {
        try { return Integer.parseInt(s == null ? "" : s.trim()); } catch (NumberFormatException e) { return -1; }
    }

    private static void denegar(Context ctx, int status, String mensaje) {
        ctx.status(status).json(Map.of("success", false, "message", mensaje));
    }
}
