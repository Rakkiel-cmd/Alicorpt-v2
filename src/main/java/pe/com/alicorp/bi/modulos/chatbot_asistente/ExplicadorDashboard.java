package pe.com.alicorp.bi.modulos.chatbot_asistente;

import java.util.Optional;

import static pe.com.alicorp.bi.modulos.chatbot_asistente.MotorIntenciones.normalizar;
import static pe.com.alicorp.bi.modulos.chatbot_asistente.MotorIntenciones.tiene;
import static pe.com.alicorp.bi.modulos.chatbot_asistente.MotorIntenciones.tieneAprox;

/**
 * Glosario del dashboard: explica cada término y, si el valor está en pantalla, lo interpreta con las cifras reales.
 * Las cifras siempre salen de lo que el usuario ve; aquí solo se interpretan.
 */
public final class ExplicadorDashboard {

    private ExplicadorDashboard() {}

    public record Concepto(String id, String[] claves, String[] etiquetas, String explicacion, String ejemplo) {}

    static final Concepto[] GLOSARIO = {
        new Concepto("r2", new String[]{"r2", "r 2", "coeficiente de determinacion", "precision del modelo", "precision"}, new String[]{"r2", "precision"},
            "El **R²** indica qué parte de la variación de las ventas logra explicar el modelo. Va de 0 % a 100 %: cerca de 100 % el modelo calza muy bien con los datos históricos; cerca de 0 %, casi no explica nada.",
            "Un R² de 78 % significa que el modelo explica unas 78 de cada 100 unidades de variación de la venta; el 22 % restante depende de factores que el modelo no ve (promociones, clima, competencia…)."),
        new Concepto("mse", new String[]{"mse", "rmse", "error cuadratico", "error medio cuadratico"}, new String[]{"mse", "rmse"},
            "El **MSE (error cuadrático medio)** mide cuánto se equivoca el modelo al predecir, elevando cada error al cuadrado para castigar más los grandes. Mientras más bajo, mejor. Su raíz cuadrada (RMSE) está en soles y es más fácil de leer.",
            "Si el MSE es 1 210, el RMSE es ≈ 34.8: en promedio el modelo se desvía unos S/ 35 por predicción."),
        new Concepto("mae", new String[]{"mae", "error absoluto", "error medio absoluto", "margen de error"}, new String[]{"mae", "error absoluto"},
            "El **MAE (error absoluto medio)** es cuánto se equivoca el modelo, en promedio, en las mismas unidades de la venta (soles). Es el error más fácil de interpretar: más bajo es mejor.",
            "Un MAE de S/ 18.40 significa que, en promedio, la predicción se aleja S/ 18.40 de la venta real."),
        new Concepto("media", new String[]{"media", "promedio"}, new String[]{"media", "promedio"},
            "La **media** es el promedio de las ventas: suma de todos los valores entre la cantidad de registros. Los valores extremos la desplazan con facilidad.",
            "Si vendes 10, 10 y 100, la media es 40, aunque casi todas las ventas fueron de 10."),
        new Concepto("mediana", new String[]{"mediana", "percentil 50"}, new String[]{"mediana"},
            "La **mediana** es el valor del medio cuando se ordenan las ventas. Si es bastante menor que la media, unas pocas ventas muy altas están jalando el promedio.",
            "Con ventas 10, 10 y 100 la mediana es 10: describe mejor la venta típica que la media (40)."),
        new Concepto("desviacion", new String[]{"desviacion", "desviacion estandar", "dispersion"}, new String[]{"desviacion"},
            "La **desviación estándar** indica cuánto se alejan las ventas de su promedio. Alta: ventas muy dispersas e impredecibles; baja: ventas parecidas entre sí.",
            "Con media S/ 50 y desviación S/ 10, la mayoría de las ventas cae entre S/ 40 y S/ 60."),
        new Concepto("varianza", new String[]{"varianza"}, new String[]{"varianza"},
            "La **varianza** es la desviación estándar elevada al cuadrado. Mide la dispersión, pero en unidades al cuadrado, por eso se suele leer mejor la desviación.",
            "Desviación 10 ⇒ varianza 100."),
        new Concepto("correlacion", new String[]{"correlacion"}, new String[]{"correlacion"},
            "La **correlación** mide qué tan ligadas están dos variables, de -1 a 1: cerca de 1 suben juntas; cerca de -1, una sube y la otra baja; cerca de 0, no se relacionan. Correlación no implica causa.",
            "Si el precio y las unidades vendidas tienen correlación -0.7, al subir el precio tienden a bajar las ventas."),
        new Concepto("outlier", new String[]{"outlier", "outliers", "atipico", "atipicos", "valores extremos", "anomalia", "anomalias"}, new String[]{"outlier", "atipico"},
            "Un **valor atípico (outlier)** es un dato muy alejado del resto, por ejemplo una venta excepcionalmente alta o baja. Conviene revisarlo: puede ser un error de registro o un evento real.",
            "Una venta de S/ 5 000 cuando todas las demás están bajo S/ 300 es un atípico."),
        new Concepto("kmeans", new String[]{"kmeans", "k means", "cluster", "clusters", "segmento", "segmentos", "segmentacion", "centroide", "centroides"}, new String[]{"cluster", "segmento", "k-means"},
            "**K-Means** agrupa los datos en K segmentos (clusters) de comportamiento parecido, sin etiquetas previas. Cada grupo tiene un centroide (su punto promedio). Sirve para tratar distinto a productos de alta rotación, de baja rotación, etc.",
            "Con K = 3 podrías obtener: productos de alto volumen y poco stock, de volumen medio y de stock sobrado."),
        new Concepto("silueta", new String[]{"silueta", "indice silueta", "silhouette"}, new String[]{"silueta"},
            "El **índice de silueta** mide qué tan bien separados y cohesionados están los clusters, de -1 a 1. Sobre 0.5 los grupos están claros; entre 0.25 y 0.5 se solapan algo; bajo 0.25, la segmentación es débil.",
            "Con silueta 0.62 los segmentos son razonablemente distintos; con 0.18 conviene probar otro número de segmentos."),
        new Concepto("neuronal", new String[]{"keras", "red neuronal", "redes neuronales", "neurona", "neuronas", "dl4j", "deep learning", "neuronal"}, new String[]{"neuronal", "keras"},
            "La **red neuronal** es un modelo con capas de neuronas que aprende relaciones no lineales entre precio, stock, tienda, etc. y la venta. Suele capturar patrones más complejos que la regresión lineal, a costa de ser más difícil de explicar.",
            "En el simulador cambias precio o stock y la red estima la demanda esperada para ese escenario."),
        new Concepto("epocas", new String[]{"epoca", "epocas", "entrenamiento"}, new String[]{"epoca"},
            "Una **época** es una pasada completa de la red por todos los datos de entrenamiento. Más épocas permiten aprender más, pero demasiadas pueden causar sobreajuste.",
            "Con 50 épocas la red ve 50 veces todo el conjunto de entrenamiento."),
        new Concepto("sobreajuste", new String[]{"sobreajuste", "overfitting"}, new String[]{},
            "El **sobreajuste** ocurre cuando el modelo memoriza el histórico y falla con datos nuevos: ajusta perfecto lo conocido pero predice mal lo que no vio.",
            "Un R² de 99 % en entrenamiento y de 60 % en prueba es señal de sobreajuste."),
        new Concepto("regresion", new String[]{"regresion", "regresion lineal", "pronostico", "prediccion", "proyeccion"}, new String[]{"prediccion", "pronostico"},
            "La **regresión** busca una fórmula que relacione variables (precio, stock, tienda…) con la venta. El pronóstico es la venta que esa fórmula estima para las condiciones indicadas: es una estimación, no una garantía.",
            "Si la regresión estima S/ 120 de venta promedio, lo esperable es ver ventas alrededor de ese valor, con el margen de error del modelo."),
        new Concepto("importancia", new String[]{"importancia de variables", "variables importantes", "random forest", "bosque aleatorio"}, new String[]{"importancia"},
            "La **importancia de variables** muestra cuánto pesa cada dato (precio, stock, temperatura…) en las decisiones del modelo. Las de mayor porcentaje son las que más influyen en el resultado.",
            "Si «precio» pesa 40 % y «stock» 10 %, mover el precio cambia la predicción mucho más que mover el stock."),
        new Concepto("percentil", new String[]{"percentil", "percentiles", "cuartil", "cuartiles"}, new String[]{"percentil", "cuartil"},
            "Un **percentil** indica el valor bajo el cual queda cierto porcentaje de los datos. El percentil 90 deja por debajo al 90 % de las ventas; los cuartiles dividen los datos en cuatro partes iguales.",
            "Si el percentil 90 es S/ 300, solo 1 de cada 10 ventas supera los S/ 300."),
        new Concepto("quiebre", new String[]{"quiebre", "quiebre de stock", "desabastecimiento", "stock critico"}, new String[]{"quiebre"},
            "El **riesgo de quiebre de stock** estima la probabilidad de que un producto se agote en una tienda antes de reponerlo, según su venta habitual y su inventario.",
            "Riesgo 80 % en una tienda: es muy probable que el producto se agote allí si no se repone pronto."),
        new Concepto("validacion", new String[]{"validacion cruzada", "cross validation", "5 fold", "kfold", "matriz de confusion", "confusion"}, new String[]{"validacion", "confusion"},
            "La **validación cruzada (5-Fold)** prueba el modelo en 5 repartos distintos de los datos para comprobar que acierta también con datos que no usó al aprender. La **matriz de confusión** cuenta aciertos y errores de cada clase.",
            "Si el acierto es parecido en los 5 repartos, el modelo es estable; si varía mucho, es poco confiable."),
        new Concepto("ticket", new String[]{"ticket", "tickets", "incidencia", "incidencias", "falla web", "fallas"}, new String[]{},
            "Un **ticket** es un mensaje de un cliente (Contacto) o una falla detectada en la web. Pasa por **pendiente → en revisión → resuelto**; al marcarlo como resuelto queda registrado quién lo hizo y cuándo.",
            "En Incidencias, «En Espera» son los tickets pendientes y «Revisadas» los ya atendidos."),
        new Concepto("doble", new String[]{"doble aprobacion", "doble confirmacion", "rotacion de llave", "degradacion"}, new String[]{},
            "La **doble aprobación** exige que un Super Admin solicite una acción sensible (cambiar la llave o degradar a otro Super Admin) y que OTRO Super Admin la apruebe. Para degradar, el afectado no participa: dos Super Admin confirman y el tercero es degradado. Hasta entonces no cambia nada.",
            "Ana solicita degradar a Luis; el cambio solo ocurre cuando Carlos (un tercer Super Admin, distinto de Ana y de Luis) lo aprueba con su contraseña."),
    };

    public static Optional<Concepto> buscar(String norm) {
        // Un término largo/específico gana a uno genérico: se prueba primero por coincidencia exacta y luego aproximada.
        for (Concepto c : GLOSARIO) if (tiene(norm, c.claves())) return Optional.of(c);
        for (Concepto c : GLOSARIO) if (tieneAprox(norm, c.claves())) return Optional.of(c);
        return Optional.empty();
    }

    public static Optional<Concepto> porId(String id) {
        for (Concepto c : GLOSARIO) if (c.id().equals(id)) return Optional.of(c);
        return Optional.empty();
    }

    private static final java.util.Set<String> AMBIGUOS = java.util.Set.of("ticket", "doble", "media", "regresion");

    /** ¿La frase pide explícitamente definir/explicar un término? */
    public static boolean pideDefinicionExplicita(String norm) {
        return tiene(norm, "que es", "que son", "que significa", "significa", "explica*", "explicame", "para que sirve", "como se interpreta",
                "que quiere decir", "no entiendo", "definicion", "como leo", "como se lee", "interpreta*", "que mide", "a que se refiere");
    }

    /** Frases cortas como «silueta» o «r2» también cuentan, salvo palabras ambiguas (ticket, media…) que exigen pedirlo explícitamente. */
    public static boolean pideDefinicion(String norm, Concepto c) {
        return pideDefinicionExplicita(norm) || (norm.split(" ").length <= 3 && !AMBIGUOS.contains(c.id()));
    }

    public static String explicar(Concepto c, ContextoPantalla ctx, boolean conEjemplo) {
        StringBuilder r = new StringBuilder(c.explicacion());
        if (conEjemplo && c.ejemplo() != null) r.append("\n\n**Ejemplo:** ").append(c.ejemplo());
        String valor = ctx == null ? null : ctx.valor(c.etiquetas());
        if (valor != null) {
            String etiqueta = null;
            for (var e : ctx.datos.entrySet()) {
                if (valor.equals(e.getValue()) && ContextoPantalla.tieneValor(e.getValue())) { etiqueta = e.getKey(); break; }
            }
            r.append("\n\n**En tu pantalla:** ").append(etiqueta != null ? etiqueta + " = " : "").append(valor).append('.');
            String lectura = GuiaDashboard.interpretarTermino(c.id(), ctx);
            if (lectura != null) r.append(' ').append(lectura);
        }
        return r.toString();
    }

    /** Compatibilidad: explicación directa de un término dicho en una frase. */
    public static Optional<String> explicarConcepto(String norm, ContextoPantalla ctx) {
        return buscar(norm).filter(c -> pideDefinicion(norm, c)).map(c -> explicar(c, ctx, false));
    }

    static String etiquetaNormal(String s) { return normalizar(s); }
}
