package pe.com.alicorp.bi.modulos.chatbot_asistente;

import java.util.Locale;

/** Lectura y formato de cifras tal como se muestran en el dashboard ("S/. 163,531.44", "77.98%", "13,065"). */
final class Num {

    private Num() {}

    /** Devuelve el valor numérico; un porcentaje ("78%") se devuelve como fracción (0.78). null si no hay número. */
    static Double parse(String texto) {
        if (texto == null) return null;
        boolean pct = texto.contains("%");
        String s = texto.replaceAll("[^0-9.,\\-]", "").replaceAll("^[.,]+", "").replaceAll("[.,]+$", "");   // «S/. 85.20» deja un punto inicial
        if (s.isEmpty() || s.equals("-") || s.equals(".") || s.equals(",")) return null;
        int c = s.lastIndexOf(','), p = s.lastIndexOf('.');
        if (c >= 0 && p >= 0) {
            s = c > p ? s.replace(".", "").replace(',', '.') : s.replace(",", "");
        } else if (c >= 0) {
            boolean miles = s.indexOf(',') == c && s.length() - c - 1 == 3 && c > 0;
            s = miles || s.indexOf(',') != c ? s.replace(",", "") : s.replace(',', '.');
        } else if (p >= 0 && s.indexOf('.') != p) {
            s = s.replace(".", "");
        }
        try {
            double v = Double.parseDouble(s);
            return pct ? v / 100.0 : v;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String fmt(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.005) return String.format(Locale.US, "%,.0f", v);
        return String.format(Locale.US, "%,.2f", v);
    }

    static String soles(double v) { return "S/ " + fmt(v); }

    static String pct(double fraccion) { return String.format(Locale.US, "%.1f %%", fraccion * 100.0).replace(".0 %", " %"); }
}
