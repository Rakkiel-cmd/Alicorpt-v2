package pe.com.alicorp.bi.modulos.chatbot_asistente;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static pe.com.alicorp.bi.modulos.chatbot_asistente.MotorIntenciones.tiene;
import static pe.com.alicorp.bi.modulos.chatbot_asistente.MotorIntenciones.tieneAprox;

/**
 * Ayuda sobre el dashboard compartida por el chatbot de analista y el de superadmin: explicar pantalla con las cifras reales,
 * explicar términos, recorrido guiado, navegación entre pestañas y seguimientos («más detalle», «un ejemplo»).
 */
public final class AyudaDashboard {

    private AyudaDashboard() {}

    /** ¿El mensaje es claramente una petición de ayuda sobre el dashboard (y no una consulta de datos)? */
    public static boolean pideAyuda(String norm) {
        return TOUR.matcher(norm).matches()
                || tiene(norm, "explica*", "explicame", "que es", "que son", "que significa", "como funciona", "para que sirve", "guiame", "guia*", "recorrido",
                "tour", "tutorial", "llevame", "lleva*", "ir a", "ve a", "abre", "abrir", "muestrame", "pestana", "pestanas", "no entiendo", "interpreta*",
                "esta pantalla", "que veo", "que modulos", "que secciones", "terminar recorrido", "como se usa", "como leo", "que puedo hacer");
    }

    private static final Pattern TOUR = Pattern.compile("^tour (\\d{1,2})$");

    public static Optional<RespuestaChat> manejar(String norm, ContextoPantalla ctx, boolean esSuper, String tema, boolean iaDisponible) {
        // 1) Recorrido guiado
        Matcher m = TOUR.matcher(norm);
        if (m.matches()) return Optional.of(paso(Integer.parseInt(m.group(1)), esSuper));
        if (tiene(norm, "terminar recorrido", "salir del recorrido", "terminar tour", "cerrar recorrido")) {
            return Optional.of(RespuestaChat.texto("Listo, terminamos el recorrido. Cuando quieras retomarlo, escribe «Guíame por el dashboard». Pregúntame lo que necesites de cualquier pantalla.")
                    .chip("Explícame esta pantalla").chip("Guíame por el dashboard"));
        }
        if (tiene(norm, "guiame", "guia*", "recorrido", "tour", "tutorial", "paso a paso", "ensename el dashboard", "como funciona el dashboard", "como se usa el dashboard", "por donde empiezo")
                && !tiene(norm, "ticket*", "pendiente*")) {
            return Optional.of(paso(0, esSuper));
        }

        // 2) Seguimientos sobre el tema anterior
        String[] palabras = norm.isEmpty() ? new String[0] : norm.split(" ");
        if (tema != null && !tema.isBlank() && palabras.length <= 6
                && tiene(norm, "mas detalle", "detalle", "amplia*", "profundiza*", "y eso", "no entendi", "no entiendo", "explicame mejor", "ejemplo", "un ejemplo")) {
            if (tema.startsWith("term:")) {
                Optional<ExplicadorDashboard.Concepto> c = ExplicadorDashboard.porId(tema.substring(5));
                if (c.isPresent()) {
                    return Optional.of(RespuestaChat.texto(ExplicadorDashboard.explicar(c.get(), ctx, true)).tema(tema)
                            .chip("Explícame esta pantalla").chip("Guíame por el dashboard"));
                }
            } else if (tema.startsWith("vista:")) {
                Optional<GuiaDashboard.Ficha> f = GuiaDashboard.ficha(tema.substring(6));
                if (f.isPresent()) return Optional.of(detalle(f.get(), esSuper));
            }
        }

        // 3) Navegar a una pestaña
        Optional<GuiaDashboard.Ficha> destino = GuiaDashboard.buscarPorAlias(norm, esSuper);
        boolean pideExplicar = tiene(norm, "explica*", "explicame", "que es", "como funciona", "para que sirve", "que muestra", "como se usa", "como leo", "interpreta*");
        if (tiene(norm, "ir a", "ve a", "vamos a", "llevame", "lleva*", "abre", "abrir", "abreme", "muestrame", "mostrar", "quiero ver", "entrar a", "entra a", "pestana", "cambia a", "navega*", "dirigeme")
                && !pideExplicar) {
            if (destino.isPresent()) {
                GuiaDashboard.Ficha f = destino.get();
                return Optional.of(RespuestaChat.texto("Te llevo a **" + f.nombre() + "**. " + f.proposito()).tema("vista:" + f.id())
                        .auto("vista", f.id()).chip("Explícame esta pantalla").chip("Más detalle"));
            }
            Optional<GuiaDashboard.Ficha> prohibida = GuiaDashboard.buscarPorAlias(norm, true);
            if (prohibida.isPresent()) {
                return Optional.of(RespuestaChat.texto("La pestaña **" + prohibida.get().nombre() + "** es exclusiva para Super Admin; no está disponible con tu rol.")
                        .chip("¿Qué pestañas puedo usar?"));
            }
        }
        if (tiene(norm, "que pestanas", "que modulos", "que secciones", "que puedo usar", "menu", "indice", "que hay en el dashboard")) {
            RespuestaChat r = RespuestaChat.texto("Estas son las pestañas que puedes usar. Toca una para ir a ella:");
            for (GuiaDashboard.Ficha f : GuiaDashboard.fichasVisibles(esSuper)) r.accion(f.nombre(), "vista", f.id());
            return Optional.of(r.chip("Guíame por el dashboard"));
        }

        // 4) Explicar un término del glosario
        Optional<ExplicadorDashboard.Concepto> concepto = ExplicadorDashboard.buscar(norm);
        boolean terminoDeVista = concepto.isPresent() && destino.isPresent() && java.util.Set.of("regresion", "neuronal", "kmeans").contains(concepto.get().id())
                && tiene(norm, "pestana", "pantalla", "modulo", "seccion", "lineal", "simulador", "segmentacion", "cierre");
        if (concepto.isPresent() && !terminoDeVista && ExplicadorDashboard.pideDefinicion(norm, concepto.get())) {
            ExplicadorDashboard.Concepto c = concepto.get();
            return Optional.of(RespuestaChat.texto(ExplicadorDashboard.explicar(c, ctx, false)).tema("term:" + c.id())
                    .chip("Dame un ejemplo").chip("Explícame esta pantalla"));
        }

        // 5) Explicar una pestaña (la que se menciona o la que está abierta)
        boolean pideAyudaPantalla = pideExplicar || tiene(norm, "esta pantalla", "que veo", "que significa esto", "resultado*", "resultados", "grafico*", "cifras", "numeros",
                "analisis", "no entiendo", "interpreta*", "lectura", "que quiere decir", "como voy", "como va");
        if (pideAyudaPantalla) {
            Optional<GuiaDashboard.Ficha> f = destino.isPresent() && !destino.get().id().equals(ctx.vista) ? destino : GuiaDashboard.ficha(ctx.vista);
            boolean esLaActual = f.isPresent() && f.get().id().equals(ctx.vista);
            if (f.isPresent()) return Optional.of(explicarVista(f.get(), esLaActual ? ctx : ContextoPantalla.vacio(), esSuper, iaDisponible, esLaActual));
            return Optional.of(RespuestaChat.texto("No logré identificar qué pestaña tienes abierta. Dime cuál quieres que te explique (por ejemplo «explícame el pronóstico») o usa el recorrido guiado.")
                    .chip("Guíame por el dashboard").chip("¿Qué pestañas puedo usar?"));
        }
        if (tiene(norm, "que puedo hacer", "como se usa", "como uso", "como funciona", "para que sirve esta", "que hago aqui", "que hago aca")) {
            Optional<GuiaDashboard.Ficha> f = GuiaDashboard.ficha(ctx.vista);
            if (f.isPresent()) return Optional.of(detalle(f.get(), esSuper));
        }
        return Optional.empty();
    }

    // ------------------------------------------------------------------------------------------------ Composición
    static RespuestaChat explicarVista(GuiaDashboard.Ficha f, ContextoPantalla ctx, boolean esSuper, boolean iaDisponible) {
        return explicarVista(f, ctx, esSuper, iaDisponible, true);
    }

    static RespuestaChat explicarVista(GuiaDashboard.Ficha f, ContextoPantalla ctx, boolean esSuper, boolean iaDisponible, boolean esLaActual) {
        StringBuilder t = new StringBuilder("**" + f.nombre() + "** — " + f.proposito());
        List<String> lecturas = ctx.hayDatos() ? GuiaDashboard.lecturas(f.id(), ctx) : List.of();
        if (!lecturas.isEmpty()) {
            t.append("\n\n**Lo que muestran tus resultados ahora**");
            for (String l : lecturas.subList(0, Math.min(6, lecturas.size()))) t.append("\n• ").append(l);
        } else {
            t.append("\n\n**Qué mirar aquí**");
            for (String q : f.queMirar().subList(0, Math.min(3, f.queMirar().size()))) t.append("\n• ").append(q);
            t.append(esLaActual
                    ? "\n\n_Aún no veo cifras cargadas en pantalla; puede estar procesando o falta ejecutar el módulo. Cuando aparezcan, vuelve a pedirme la explicación y la leo con tus números._"
                    : "\n\n_Abre esta pestaña y vuelve a pedirme la explicación: así leo sus resultados reales y te los interpreto._");
        }
        t.append("\n\n**Cómo leerlo**");
        for (String c : f.comoLeer().subList(0, Math.min(2, f.comoLeer().size()))) t.append("\n• ").append(c);

        RespuestaChat r = RespuestaChat.texto(t.toString()).tema("vista:" + f.id());
        if (!esLaActual) r.accion("Ir a " + f.nombre(), "vista", f.id());
        GuiaDashboard.ficha(f.siguiente()).ifPresent(s -> {
            if (esLaActual && (!s.soloSuper() || esSuper)) r.accion("Ir a " + s.nombre(), "vista", s.id());
        });
        r.chip("Más detalle");
        switch (f.id()) {
            case "prediccion" -> r.chip("¿Qué es el R²?");
            case "keras" -> r.chip("¿Qué es el MAE?");
            case "segmentacion" -> r.chip("¿Qué es la silueta?");
            case "estadistica" -> r.chip("¿Qué es la desviación estándar?");
            case "incidencias" -> r.chip("¿Cuántos tickets pendientes hay?");
            default -> { }
        }
        r.chip("Guíame por el dashboard");
        if (iaDisponible) r.chip("✨ Explícamelo con IA", "ia explicame esta pantalla");
        return r;
    }

    static RespuestaChat detalle(GuiaDashboard.Ficha f, boolean esSuper) {
        StringBuilder t = new StringBuilder("**" + f.nombre() + "** en detalle\n\n**Qué mirar**");
        for (String q : f.queMirar()) t.append("\n• ").append(q);
        t.append("\n\n**Cómo leerlo**");
        for (String c : f.comoLeer()) t.append("\n• ").append(c);
        RespuestaChat r = RespuestaChat.texto(t.toString()).tema("vista:" + f.id());
        GuiaDashboard.ficha(f.siguiente()).ifPresent(s -> {
            if (!s.soloSuper() || esSuper) r.accion("Ir a " + s.nombre(), "vista", s.id());
        });
        return r.chip("Explícame esta pantalla").chip("Guíame por el dashboard");
    }

    static RespuestaChat paso(int n, boolean esSuper) {
        List<GuiaDashboard.Ficha> ruta = GuiaDashboard.recorrido(esSuper);
        n = Math.max(0, Math.min(n, ruta.size() - 1));
        GuiaDashboard.Ficha f = ruta.get(n);
        StringBuilder t = new StringBuilder("**Paso " + (n + 1) + " de " + ruta.size() + " · " + f.nombre() + "**\n" + f.proposito());
        t.append("\n\n**Empieza mirando**\n• ").append(f.queMirar().get(0));
        if (f.queMirar().size() > 1) t.append("\n• ").append(f.queMirar().get(1));
        RespuestaChat r = RespuestaChat.texto(t.toString()).tema("vista:" + f.id()).auto("vista", f.id());
        List<String[]> chips = new ArrayList<>();
        if (n < ruta.size() - 1) chips.add(new String[]{"Siguiente ▶", "tour " + (n + 1)});
        if (n > 0) chips.add(new String[]{"◀ Anterior", "tour " + (n - 1)});
        chips.add(new String[]{"Más detalle", "mas detalle"});
        chips.add(new String[]{n < ruta.size() - 1 ? "Terminar recorrido" : "Finalizar recorrido", "terminar recorrido"});
        for (String[] c : chips) r.chip(c[0], c[1]);
        return r;
    }
}
