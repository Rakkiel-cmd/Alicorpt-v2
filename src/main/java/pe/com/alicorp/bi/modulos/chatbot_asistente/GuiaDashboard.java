package pe.com.alicorp.bi.modulos.chatbot_asistente;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static pe.com.alicorp.bi.modulos.chatbot_asistente.MotorIntenciones.normalizar;
import static pe.com.alicorp.bi.modulos.chatbot_asistente.MotorIntenciones.tiene;
import static pe.com.alicorp.bi.modulos.chatbot_asistente.MotorIntenciones.tieneAprox;

/**
 * Fuente única de conocimiento sobre las pestañas del dashboard. La usan el chatbot de analista y el de superadmin:
 * qué es cada pestaña, qué mirar, cómo leerla, cómo interpretar SUS cifras actuales y un recorrido guiado.
 */
public final class GuiaDashboard {

    private GuiaDashboard() {}

    public record Ficha(String id, String nombre, boolean soloSuper, String proposito, List<String> queMirar,
                        List<String> comoLeer, String siguiente) {}

    private static final Map<String, Ficha> FICHAS = new LinkedHashMap<>();
    private static final Map<String, String[]> ALIAS = new LinkedHashMap<>();

    private static void ficha(String id, String nombre, boolean soloSuper, String proposito, String[] mirar, String[] leer, String sig, String... alias) {
        FICHAS.put(id, new Ficha(id, nombre, soloSuper, proposito, List.of(mirar), List.of(leer), sig));
        ALIAS.put(id, alias);
    }

    static {
        ficha("inicio", "Resumen Ejecutivo", false,
            "Es la portada del dashboard: indicadores comerciales del canal e-commerce en vivo y accesos directos a cada módulo analítico.",
            new String[]{"Los indicadores de la parte superior para tomar el pulso del canal.",
                "Las tarjetas de módulos (Portafolio y Stock, Pronóstico Lineal, Simulador Neuronal, Predicción sobre Catálogo Real, Catálogo 3FN en Vivo y Motor Neuronal) que te llevan a cada análisis."},
            new String[]{"Empieza aquí para decidir adónde entrar: si te preocupa stock y rotación → Portafolio; si quieres anticipar ventas → Pronóstico o Simulador."},
            "productos", "inicio", "resumen", "resumen ejecutivo", "portada", "home", "principal");
        ficha("productos", "Portafolio y Stock", false,
            "Muestra la rotación histórica, el volumen por SKU y la cobertura de inventario del catálogo.",
            new String[]{"Las tarjetas superiores: los SKU que más facturan, con unidades vendidas, precio promedio y participación.",
                "«Unidades Vendidas por Producto» y «Facturación por Tienda»: qué se vende más y dónde.",
                "«Stock Disponible por Producto (Top 12)» y «Distribución de SKUs por Nivel de Stock»: qué está bajo o sobrado.",
                "«Valorización de Inventario por Categoría» y la tabla «Desglose Operativo del Catálogo»."},
            new String[]{"Un SKU con alta participación y poco stock está en riesgo de quiebre; con mucho stock y poca venta es capital inmovilizado.",
                "Usa los filtros Todos / Alimentos / Cuidado del hogar para comparar categorías."},
            "compras", "productos", "portafolio", "stock", "inventario", "catalogo", "skus");
        ficha("compras", "Órdenes Web", false,
            "Resume los pedidos hechos en la tienda virtual y avisa de productos que conviene reponer.",
            new String[]{"«Órdenes Registradas» y «Monto Acumulado»: volumen y valor de las compras.",
                "«Radar inteligente de abastecimiento»: alertas de reposición.",
                "«Registro de Pedidos E-Commerce»: el detalle de cada pedido."},
            new String[]{"Monto ÷ órdenes te da el ticket promedio.", "Las alertas del radar indican qué reponer primero."},
            "prediccion", "compras", "pedidos", "ordenes", "orden", "ecommerce", "e commerce");
        ficha("prediccion", "Pronóstico Lineal", false,
            "Es una regresión que estima la venta promedio proyectada a partir del historial y mide qué tan bien se ajusta a los datos.",
            new String[]{"La cifra grande «Venta Promedio Proyectada»: es la estimación del modelo.",
                "Media, Mediana, Desviación Estándar y Varianza: cómo se comportan las ventas reales.",
                "«Error Cuadrático (MSE)» y «Precisión (R²)»: qué tan confiable es el modelo.",
                "Los gráficos: ventas por mes, tienda y producto, dispersión real vs. estimado e importancia de variables."},
            new String[]{"R² alto y error bajo = pronóstico confiable.",
                "Si la desviación es alta frente a la media, las ventas son irregulares y el pronóstico tendrá más margen de error.",
                "Mientras una cifra diga «--» el modelo aún está procesando."},
            "keras", "prediccion", "pronostico", "regresion", "lineal", "proyeccion");
        ficha("keras", "Simulador Neuronal", false,
            "Una red neuronal proyecta la demanda de cualquier SKU del catálogo al cambiar precio y condiciones, y la compara con un competidor.",
            new String[]{"«Precisión (R²)» y «Error Absoluto (MAE)»: calidad de la red.",
                "«Parámetros de Simulación»: aquí cambias precio, stock u otras condiciones y ejecutas.",
                "«Demanda Comparativa por SKU» y los gráficos de ventas e histórico.",
                "«Análisis de Margen y Cuota: Alicorp vs. Competidor» y «Ganancia Neta Alicorp»."},
            new String[]{"Cambia un parámetro a la vez para ver su efecto aislado.", "Compara la demanda simulada con el histórico antes de decidir un precio."},
            "segmentacion", "keras", "simulador", "neuronal", "red neuronal", "dl4j", "demanda");
        ficha("segmentacion", "Segmentación K-Means", false,
            "Agrupa los productos por precio, stock y volumen de venta en segmentos de comportamiento parecido.",
            new String[]{"«Segmentos Activos» e «Índice Silueta»: cuántos grupos hay y qué tan separados están.",
                "«Explora el número de segmentos»: cambia K y recalcula.",
                "«Mapa de Clusters: Ventas vs. Stock»: cada color es un segmento.",
                "«Perfil Operativo por Segmento» y «Acciones inteligentes de reposición»."},
            new String[]{"Silueta mayor a 0.5 indica grupos claros; menor a 0.25, prueba otro K.",
                "Los productos con ventas altas y poco stock suelen necesitar reposición inmediata."},
            "reporte", "segmentacion", "clusters", "cluster", "kmeans", "k means", "segmentos");
        ficha("reporte", "Reporte de Cierre", false,
            "Proyecta el cierre del periodo y compara la proyección con las ventas reales por producto.",
            new String[]{"«Facturación Proyectada», «Margen Promedio Proyectado» y «SKU con Mayor Riesgo».",
                "«Ventas por Producto: Proyección vs. Real» y «Detalle de Variaciones».",
                "Los accesos a «Proyección de Cierre Futuro» y «Comparativa de Periodos»."},
            new String[]{"Una variación grande entre proyección y real marca productos que el modelo no capta bien.", "El SKU de mayor riesgo es el primero en revisar."},
            "estadistica", "reporte", "cierre", "cierre mensual", "informe");
        ficha("estadistica", "Estadística y Riesgo de Inventario", false,
            "Muestra la dispersión de las ventas, el cumplimiento de metas y el riesgo de quiebre de stock por tienda.",
            new String[]{"Media, Mediana, Desviación, Varianza y Muestra de las transacciones.",
                "«Simulación de Umbrales Operativos»: fijas una meta y se calcula la probabilidad de superarla.",
                "«Riesgo de Quiebre de Stock por Tienda»."},
            new String[]{"Si media y mediana son muy distintas, hay ventas extremas que distorsionan el promedio.",
                "Una probabilidad de cumplimiento baja indica que la meta es exigente para el comportamiento histórico."},
            "incidencias", "estadistica", "estadisticas", "riesgo", "riesgo estadistico", "quiebre");
        ficha("estrategia", "Estrategia Comercial", true,
            "Genera recomendaciones comerciales con un modelo Smile ML, mostrando la traza de cada decisión y su validación.",
            new String[]{"«Acciones Recomendadas y Traza de Decisión»: qué hacer con cada producto y por qué.",
                "«Métricas de Validación Cruzada (5-Fold CV)» y «Matriz de Confusión»: confiabilidad del modelo.",
                "«Smile ML vs. Reglas Estáticas»: cuánto mejora el modelo frente a reglas fijas."},
            new String[]{"Revisa primero las métricas de validación: si son bajas, las recomendaciones valen menos.", "La traza explica qué datos llevaron a cada acción."},
            "administracion", "estrategia", "estrategia comercial", "recomendaciones");
        ficha("incidencias", "Incidencias", false,
            "Es la bandeja de mensajes de clientes y fallas web con su estado de atención.",
            new String[]{"«Total Incidencias», «En Espera» y «Revisadas»: carga y avance de atención.",
                "La tabla de mensajes: márcalos como revisados al atenderlos (queda registrado quién y cuándo).",
                "El panel de fallas web y su escaneo."},
            new String[]{"Atiende primero los más antiguos.", "Tu asistente te dice cuántos tickets quedan en tiempo real."},
            "perfil", "incidencias", "tickets", "quejas", "mensajes de clientes", "fallas");
        ficha("administracion", "Administración y Gestión de Equipo", true,
            "Reúne el directorio de colaboradores, la productividad del equipo, los anuncios para analistas y la auditoría.",
            new String[]{"Directorio: ascender, degradar (solicita doble aprobación), suspender, reactivar o actualizar el correo.",
                "Bloque «Anuncios para el Equipo Analista»: publicas avisos que los analistas reciben en su asistente.",
                "Productividad del equipo: tiempo activo y tickets resueltos por persona.",
                "Auditoría: historial de acciones sensibles."},
            new String[]{"Degradar a un Super Admin no es inmediato: otro Super Admin debe aprobarlo en Seguridad, y el afectado no participa (se necesitan al menos 3 Super Admin).",
                "En los anuncios, «leído por X de Y» indica cuántos analistas ya lo vieron."},
            "seguridad", "administracion", "gestion de equipo", "equipo", "colaboradores", "directorio", "anuncios", "productividad");
        ficha("seguridad", "Seguridad y Llaves de Acceso", true,
            "Controla la llave secreta de acceso, las aprobaciones pendientes y las sesiones en vivo.",
            new String[]{"«Llave Secreta Activa»: el enlace seguro que usa el personal para llegar al login.",
                "«Rotación de Llave» y «Solicitudes de Rotación Pendientes»: un Super Admin solicita y otro aprueba.",
                "«Solicitudes de Degradación Pendientes» y el bloque «Degradar Rol»: misma doble aprobación.",
                "«Monitor de Sesiones y Biometría en Vivo»: quién está conectado y si tiene rostro registrado."},
            new String[]{"Toda acción sensible requiere un segundo Super Admin distinto de quien la pide.", "Para degradar a un Super Admin, ni quien solicita ni quien aprueba puede ser el afectado (mínimo 3 Super Admin). Las solicitudes caducan a las 24 h."},
            "perfil", "seguridad", "llave", "llaves", "rotacion", "sesiones", "monitor", "biometria");
        ficha("perfil", "Mi Perfil y Seguridad", false,
            "Aquí actualizas tus credenciales y registras o renuevas tu huella facial 128-D.",
            new String[]{"Tus datos de usuario y el estado de tu biometría.", "Las opciones para cambiar usuario/contraseña y volver a registrar el rostro."},
            new String[]{"Sin rostro registrado, el resto del dashboard permanece bloqueado."},
            "inicio", "perfil", "mi perfil", "credenciales", "contrasena", "huella", "rostro");
    }

    public static Optional<Ficha> ficha(String vista) { return Optional.ofNullable(FICHAS.get(vista)); }

    public static List<Ficha> fichasVisibles(boolean esSuper) {
        List<Ficha> l = new ArrayList<>();
        for (Ficha f : FICHAS.values()) if (esSuper || !f.soloSuper()) l.add(f);
        return l;
    }

    /** Orden del recorrido guiado. */
    public static List<Ficha> recorrido(boolean esSuper) {
        List<String> orden = new ArrayList<>(List.of("inicio", "productos", "compras", "prediccion", "keras", "segmentacion", "reporte", "estadistica", "incidencias"));
        if (esSuper) orden.addAll(List.of("estrategia", "administracion", "seguridad"));
        orden.add("perfil");
        List<Ficha> l = new ArrayList<>();
        for (String id : orden) l.add(FICHAS.get(id));
        return l;
    }

    /** Pestaña a la que se refiere la frase (por nombre o sinónimo), respetando qué pestañas ve cada rol. */
    public static Optional<Ficha> buscarPorAlias(String norm, boolean esSuper) {
        Ficha mejor = null;
        int mejorLargo = 0;
        for (Map.Entry<String, String[]> e : ALIAS.entrySet()) {
            Ficha f = FICHAS.get(e.getKey());
            if (f.soloSuper() && !esSuper) continue;
            for (String a : e.getValue()) {
                boolean hit = a.contains(" ") ? tiene(norm, a) : tieneAprox(norm, a);
                if (hit && a.length() > mejorLargo) { mejor = f; mejorLargo = a.length(); }
            }
        }
        return Optional.ofNullable(mejor);
    }

    // ------------------------------------------------------------------------------------------------ Lectura de cifras
    static String interpretarR2(double v) {
        if (v > 1.5) v = v / 100.0;
        String p = Num.pct(v);
        if (v >= 0.85) return "R² " + p + ": ajuste muy alto; el modelo explica casi toda la variación de las ventas.";
        if (v >= 0.70) return "R² " + p + ": ajuste bueno; explica buena parte de la variación, aunque queda algo que el modelo no captura.";
        if (v >= 0.50) return "R² " + p + ": ajuste moderado; úsalo como referencia, no como valor exacto.";
        return "R² " + p + ": ajuste bajo; el modelo explica poco, toma sus predicciones con cautela.";
    }

    private static Double mediaVenta(ContextoPantalla ctx) {
        Double m = ctx.numero("media de venta");
        if (m != null) return m;
        for (Map.Entry<String, String> e : ctx.datos.entrySet()) {
            String k = normalizar(e.getKey());
            if ((k.equals("media") || k.startsWith("media ")) && !k.startsWith("mediana") && ContextoPantalla.tieneValor(e.getValue())) return Num.parse(e.getValue());
        }
        return null;
    }

    private static Double mediana(ContextoPantalla ctx) {
        return ctx.numero("mediana");
    }

    /** Interpretación puntual de un término con la cifra que haya en pantalla (null si no hay qué interpretar). */
    static String interpretarTermino(String id, ContextoPantalla ctx) {
        switch (id) {
            case "r2": { Double v = ctx.numero("r2", "precision"); return v == null ? null : interpretarR2(v); }
            case "mse": {
                Double mse = ctx.numero("mse", "error cuadratico");
                if (mse == null || mse < 0) return null;
                double rmse = Math.sqrt(mse);
                Double media = mediaVenta(ctx);
                String r = "Su raíz (RMSE) es ≈ " + Num.soles(rmse) + ": en promedio el modelo se desvía ese monto por predicción";
                return media != null && media > 0 ? r + " (≈ " + Num.pct(rmse / media) + " de la venta media)." : r + ".";
            }
            case "mae": { Double v = ctx.numero("mae", "error absoluto"); return v == null ? null : "En promedio la predicción se aleja " + Num.soles(v) + " de la venta real."; }
            case "desviacion": {
                Double d = ctx.numero("desviacion"), m = mediaVenta(ctx);
                if (d == null || m == null || m <= 0) return null;
                double cv = d / m;
                return "Equivale a " + Num.pct(cv) + " de la media: " + (cv < 0.3 ? "ventas bastante homogéneas." : cv < 0.7 ? "dispersión moderada." : "ventas muy dispersas e irregulares.");
            }
            case "media": case "mediana": {
                Double m = mediaVenta(ctx), md = mediana(ctx);
                if (m == null || md == null || md <= 0) return null;
                if (m > md * 1.2) return "La media (" + Num.soles(m) + ") supera a la mediana (" + Num.soles(md) + "): unas pocas ventas altas jalan el promedio hacia arriba.";
                if (m < md * 0.8) return "La media (" + Num.soles(m) + ") es menor que la mediana (" + Num.soles(md) + "): hay ventas muy bajas que bajan el promedio.";
                return "Media (" + Num.soles(m) + ") y mediana (" + Num.soles(md) + ") son parecidas: las ventas están equilibradas.";
            }
            case "silueta": {
                Double s = ctx.numero("silueta");
                if (s == null) return null;
                String t = s >= 0.7 ? "segmentos muy bien definidos" : s >= 0.5 ? "segmentos claros y razonablemente separados" : s >= 0.25 ? "segmentos que se solapan algo; prueba otro número de grupos" : "segmentación débil; los grupos casi no se distinguen";
                return "Silueta " + String.format(java.util.Locale.US, "%.2f", s) + ": " + t + ".";
            }
            default: return null;
        }
    }

    /** Frases interpretadas sobre las cifras, gráficos y tablas visibles. */
    public static List<String> lecturas(String vista, ContextoPantalla ctx) {
        List<String> out = new ArrayList<>();
        Set<String> usadas = new HashSet<>();

        String hero = ctx.valor("venta promedio proyectada");
        if (hero != null) { out.add("El modelo proyecta una venta promedio de **" + hero + "**."); usadas.add("venta promedio proyectada"); }

        Double r2 = ctx.numero("r2", "precision");
        if (r2 != null) { out.add(interpretarR2(r2)); usadas.add("r2"); usadas.add("precision"); }
        String errMse = interpretarTermino("mse", ctx);
        if (errMse != null) { out.add("Error cuadrático: " + ctx.valor("mse", "error cuadratico") + ". " + errMse); usadas.add("mse"); usadas.add("error cuadratico"); }
        String errMae = interpretarTermino("mae", ctx);
        if (errMae != null) { out.add(errMae); usadas.add("mae"); usadas.add("error absoluto"); }
        String disp = interpretarTermino("desviacion", ctx);
        if (disp != null) { out.add("Desviación " + ctx.valor("desviacion") + ". " + disp); usadas.add("desviacion"); }
        String mm = interpretarTermino("media", ctx);
        if (mm != null) { out.add(mm); usadas.add("media"); usadas.add("mediana"); }
        Double prob = ctx.numero("prob");
        if (prob != null) out.add("Probabilidad de superar la meta: " + ctx.valor("prob") + (prob < 0.3 ? " (poco probable)." : prob < 0.6 ? " (posible)." : " (probable)."));
        if (prob != null) usadas.add("prob");
        String sil = interpretarTermino("silueta", ctx);
        if (sil != null) { out.add(sil); usadas.add("silueta"); }
        Double seg = ctx.numero("segmentos activos");
        if (seg != null) { out.add("Hay **" + (int) Math.round(seg) + " segmentos** activos."); usadas.add("segmentos"); }

        Double total = ctx.numero("total incidencias"), espera = ctx.numero("en espera"), rev = ctx.numero("revisadas");
        if (total != null && espera != null && total > 0) {
            out.add("De " + (int) Math.round(total) + " incidencias, **" + (int) Math.round(espera) + " siguen en espera** (" + Num.pct(espera / total) + ")"
                    + (rev != null ? " y " + (int) Math.round(rev) + " ya fueron revisadas." : "."));
            usadas.add("total incidencias"); usadas.add("en espera"); usadas.add("revisadas");
        }
        Double ord = ctx.numero("ordenes registradas"), monto = ctx.numero("monto acumulado");
        if (ord != null && monto != null && ord > 0) {
            out.add("Hay " + (int) Math.round(ord) + " órdenes por " + Num.soles(monto) + " en total: ticket promedio ≈ " + Num.soles(monto / ord) + ".");
            usadas.add("ordenes registradas"); usadas.add("monto acumulado");
        }
        String fact = ctx.valor("facturacion proyectada"), margen = ctx.valor("margen promedio");
        if (fact != null) { out.add("Facturación proyectada: **" + fact + "**" + (margen != null ? " con margen promedio " + margen + "." : ".")); usadas.add("facturacion proyectada"); usadas.add("margen promedio"); }
        String riesgo = ctx.valor("mayor riesgo");
        if (riesgo != null) { out.add("El SKU con mayor riesgo es **" + riesgo + "**: revísalo primero."); usadas.add("mayor riesgo"); }

        // Otras cifras visibles que no tienen regla propia
        int extra = 0;
        for (Map.Entry<String, String> e : ctx.datos.entrySet()) {
            if (!ContextoPantalla.tieneValor(e.getValue()) || extra >= 4) continue;
            String k = normalizar(e.getKey());
            boolean ya = usadas.stream().anyMatch(k::contains);
            if (!ya) { out.add(e.getKey() + ": **" + e.getValue() + "**."); extra++; }
        }

        int g = 0;
        for (ContextoPantalla.Grafico gr : ctx.graficos) {
            if (g++ >= 3) break;
            List<Map.Entry<String, Double>> ord2 = new ArrayList<>(gr.serie());
            ord2.sort(Comparator.comparingDouble((Map.Entry<String, Double> x) -> x.getValue()).reversed());
            double suma = ord2.stream().mapToDouble(Map.Entry::getValue).sum();
            if (ord2.size() < 2 || suma <= 0) continue;
            var top = ord2.get(0);
            String linea = "En «" + gr.titulo() + "», **" + top.getKey() + "** lidera con " + Num.fmt(top.getValue()) + " (" + Num.pct(top.getValue() / suma) + " del total)";
            if (ord2.size() >= 3) linea += "; el menor es " + ord2.get(ord2.size() - 1).getKey() + " con " + Num.fmt(ord2.get(ord2.size() - 1).getValue());
            out.add(linea + ".");
        }
        int t = 0;
        for (ContextoPantalla.Tabla tb : ctx.tablas) {
            if (t++ >= 2 || tb.total() <= 0) continue;
            out.add("Tabla «" + tb.titulo() + "»: " + tb.total() + " filas" + (tb.columnas().isEmpty() ? "." : " (columnas: " + String.join(", ", tb.columnas().subList(0, Math.min(5, tb.columnas().size()))) + ")."));
        }
        return out;
    }
}
