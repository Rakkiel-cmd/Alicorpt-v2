package pe.com.alicorp.bi.modulos.chatbot_asistente;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lo que el analista/superadmin tiene en pantalla: pestaña activa, tarjetas de cifras, gráficos y tablas.
 * Lo envía el navegador; el servidor solo lo INTERPRETA (nunca inventa valores).
 */
public final class ContextoPantalla {

    public record Grafico(String titulo, List<Map.Entry<String, Double>> serie) {}
    public record Tabla(String titulo, List<String> columnas, List<List<String>> filas, int total) {}

    public final String vista;
    public final Map<String, String> datos = new LinkedHashMap<>();
    public final List<Grafico> graficos = new ArrayList<>();
    public final List<Tabla> tablas = new ArrayList<>();

    public ContextoPantalla(String vista) {
        this.vista = vista == null ? "" : vista.trim().toLowerCase();
    }

    public static ContextoPantalla vacio() { return new ContextoPantalla(""); }

    public boolean hayDatos() {
        return datos.values().stream().anyMatch(ContextoPantalla::tieneValor) || !graficos.isEmpty() || !tablas.isEmpty();
    }

    /** Un valor "--" o vacío significa que el módulo aún no cargó/ejecutó. */
    public static boolean tieneValor(String v) {
        return v != null && !v.isBlank() && !v.contains("--") && !v.equals("–");
    }

    @SuppressWarnings("unchecked")
    public static ContextoPantalla desde(Map<String, Object> body) {
        ContextoPantalla c = new ContextoPantalla(String.valueOf(body.getOrDefault("vista", "")));
        Object ctxRaw = body.get("contexto");
        if (!(ctxRaw instanceof Map<?, ?> m)) return c;
        Map<String, Object> ctx = (Map<String, Object>) m;
        if (ctx.get("datos") instanceof Map<?, ?> d) {
            for (Map.Entry<?, ?> e : d.entrySet()) {
                if (c.datos.size() >= 40) break;
                c.datos.put(recorta(e.getKey(), 70), recorta(e.getValue(), 70));
            }
        }
        if (ctx.get("graficos") instanceof List<?> gl) {
            for (Object o : gl) {
                if (c.graficos.size() >= 8 || !(o instanceof Map<?, ?> g)) continue;
                List<Map.Entry<String, Double>> serie = new ArrayList<>();
                if (g.get("serie") instanceof List<?> sl) {
                    for (Object p : sl) {
                        if (serie.size() >= 15 || !(p instanceof Map<?, ?> pm)) continue;
                        Object v = pm.get("v");
                        if (v instanceof Number n) serie.add(Map.entry(recorta(pm.get("k"), 40), n.doubleValue()));
                    }
                }
                if (!serie.isEmpty()) c.graficos.add(new Grafico(recorta(g.get("titulo"), 80), serie));
            }
        }
        if (ctx.get("tablas") instanceof List<?> tl) {
            for (Object o : tl) {
                if (c.tablas.size() >= 5 || !(o instanceof Map<?, ?> t)) continue;
                List<String> cols = new ArrayList<>();
                if (t.get("columnas") instanceof List<?> cl) for (Object x : cl) if (cols.size() < 10) cols.add(recorta(x, 40));
                List<List<String>> filas = new ArrayList<>();
                if (t.get("filas") instanceof List<?> fl) {
                    for (Object f : fl) {
                        if (filas.size() >= 5 || !(f instanceof List<?> fila)) continue;
                        List<String> celdas = new ArrayList<>();
                        for (Object x : fila) if (celdas.size() < 10) celdas.add(recorta(x, 40));
                        filas.add(celdas);
                    }
                }
                int total = t.get("total") instanceof Number n ? n.intValue() : filas.size();
                c.tablas.add(new Tabla(recorta(t.get("titulo"), 80), cols, filas, total));
            }
        }
        return c;
    }

    private static String recorta(Object o, int max) {
        String s = o == null ? "" : String.valueOf(o).replaceAll("\\s+", " ").trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    /** Primer dato cuya etiqueta (normalizada) contenga alguna de las pistas y que ya tenga valor. */
    public String valor(String... pistas) {
        for (Map.Entry<String, String> e : datos.entrySet()) {
            String k = MotorIntenciones.normalizar(e.getKey());
            for (String p : pistas) {
                if (k.contains(p) && tieneValor(e.getValue())) return e.getValue();
            }
        }
        return null;
    }

    public Double numero(String... pistas) {
        String v = valor(pistas);
        return v == null ? null : Num.parse(v);
    }

    /** Texto compacto para dárselo a la IA como contexto (solo datos visibles). */
    public String comoTexto() {
        StringBuilder sb = new StringBuilder();
        sb.append("Pestaña activa: ").append(vista.isEmpty() ? "desconocida" : vista).append('\n');
        datos.forEach((k, v) -> { if (tieneValor(v)) sb.append("- ").append(k).append(": ").append(v).append('\n'); });
        for (Grafico g : graficos) {
            sb.append("Gráfico «").append(g.titulo()).append("»: ");
            g.serie().forEach(p -> sb.append(p.getKey()).append('=').append(Num.fmt(p.getValue())).append("; "));
            sb.append('\n');
        }
        for (Tabla t : tablas) {
            sb.append("Tabla «").append(t.titulo()).append("» (").append(t.total()).append(" filas) columnas: ").append(String.join(" | ", t.columnas())).append('\n');
            for (List<String> f : t.filas()) sb.append("  ").append(String.join(" | ", f)).append('\n');
        }
        return sb.toString();
    }
}
