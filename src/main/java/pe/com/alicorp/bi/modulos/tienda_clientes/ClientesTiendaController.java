package pe.com.alicorp.bi.modulos.tienda_clientes;

import io.javalin.Javalin;
import io.javalin.http.Context;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Cuentas de cliente de la tienda: registro, inicio de sesion, panel con sus pedidos y su perfil de gustos.
 *
 *  - La clave se guarda con PBKDF2 (nunca en texto plano). La sesion es un token aleatorio que viaja en la
 *    cabecera Authorization: Bearer y se guarda en la base solo como hash SHA-256.
 *  - Es independiente del inicio de sesion del personal (panel): no usa su sesion ni sus rutas privadas.
 *  - El perfil de gustos usa el mismo texto corto que ya arma el navegador (tipo:clave:peso separados por "|").
 *  - Tambien expone los metodos de pago (PagosTienda) para la compra.
 */
@SuppressWarnings("unchecked")
public final class ClientesTiendaController {

    private static final int ITERACIONES = 120_000;
    private static final int DIAS_SESION = 30;
    private static final int MAX_PERFIL = 3500;
    private static final int MAX_INTENTOS = 5;
    private static final long VENTANA_INTENTOS_MS = 10 * 60 * 1000L;
    private static final int MAX_REGISTROS_POR_HORA = 10;
    private static final Pattern CORREO = Pattern.compile("^[^@\\s]{1,64}@[^@\\s]{1,120}\\.[^@\\s]{2,}$");
    private static final Pattern PERFIL_OK = Pattern.compile("^[A-Za-z0-9%._:|!~*'()\\-]*$");
    private static final SecureRandom ALEATORIO = new SecureRandom();

    private static volatile boolean esquemaListo = false;
    private static final Map<String, long[]> INTENTOS = new ConcurrentHashMap<>();   // clave -> {fallos, primerFallo}
    private static final Map<String, long[]> REGISTROS = new ConcurrentHashMap<>();  // ip -> {cantidad, inicio}

    public static final class Cliente {
        public final int id;
        public final String nombre;
        public final String correo;
        public final String telefono;
        public final String direccion;

        Cliente(int id, String nombre, String correo, String telefono, String direccion) {
            this.id = id;
            this.nombre = nombre;
            this.correo = correo;
            this.telefono = telefono;
            this.direccion = direccion;
        }

        Map<String, Object> comoMapa() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("nombre", nombre);
            m.put("correo", correo);
            m.put("telefono", telefono == null ? "" : telefono);
            m.put("direccion", direccion == null ? "" : direccion);
            return m;
        }
    }

    private static DataSource fuente;

    /** true cuando las tablas de clientes y pagos existen y la compra puede guardar el pago. */
    public static boolean pagosDisponibles() {
        return esquemaListo;
    }

    public static void registrar(Javalin app, DataSource ds) {
        fuente = ds;
        asegurarEsquema();

        app.get("/api/tienda/pagos", ctx -> ctx.json(mapa("ok", true, "metodos", PagosTienda.comoLista())));

        app.post("/api/cliente/registro", ctx -> {
            if (!esquemaListo && !asegurarEsquema()) {
                error(ctx, 503, "Las cuentas de cliente no están disponibles ahora. Intenta más tarde.");
                return;
            }
            if (excedeRegistros(ctx.ip())) {
                error(ctx, 429, "Demasiados registros desde este equipo. Intenta más tarde.");
                return;
            }
            Map<String, Object> b = cuerpo(ctx);
            String nombre = texto(b, "nombre", 120);
            String correo = texto(b, "correo", 150).toLowerCase();
            String telefono = texto(b, "telefono", 40);
            String direccion = texto(b, "direccion", 250);
            String clave = String.valueOf(b.getOrDefault("clave", ""));
            if (nombre.length() < 2) {
                error(ctx, 400, "Escribe tu nombre completo.");
                return;
            }
            if (!CORREO.matcher(correo).matches()) {
                error(ctx, 400, "Escribe un correo válido.");
                return;
            }
            String errClave = validarClave(clave);
            if (errClave != null) {
                error(ctx, 400, errClave);
                return;
            }
            String salt = aleatorioHex(16);
            String hash = derivar(clave, salt);
            try (Connection c = fuente.getConnection()) {
                if (existeCorreo(c, correo)) {
                    error(ctx, 409, "Ese correo ya tiene una cuenta. Inicia sesión.");
                    return;
                }
                int id;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO CLIENTES_TIENDA (nombre, correo, telefono, direccion, clave_salt, clave_hash) VALUES (?, ?, ?, ?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, nombre);
                    ps.setString(2, correo);
                    ps.setString(3, telefono);
                    ps.setString(4, direccion);
                    ps.setString(5, salt);
                    ps.setString(6, hash);
                    ps.executeUpdate();
                    try (ResultSet k = ps.getGeneratedKeys()) {
                        k.next();
                        id = k.getInt(1);
                    }
                }
                Cliente cli = new Cliente(id, nombre, correo, telefono, direccion);
                String token = nuevaSesion(c, id);
                ctx.status(201).json(mapa("ok", true, "token", token, "cliente", cli.comoMapa()));
            } catch (SQLException e) {
                if (esDuplicado(e)) {
                    error(ctx, 409, "Ese correo ya tiene una cuenta. Inicia sesión.");
                } else {
                    registrarFallo("registro", e);
                    error(ctx, 500, "No se pudo crear la cuenta. Intenta otra vez.");
                }
            }
        });

        app.post("/api/cliente/login", ctx -> {
            if (!esquemaListo && !asegurarEsquema()) {
                error(ctx, 503, "Las cuentas de cliente no están disponibles ahora. Intenta más tarde.");
                return;
            }
            Map<String, Object> b = cuerpo(ctx);
            String correo = texto(b, "correo", 150).toLowerCase();
            String clave = String.valueOf(b.getOrDefault("clave", ""));
            String llave = correo + "|" + ctx.ip();
            if (bloqueado(llave)) {
                error(ctx, 429, "Demasiados intentos. Espera unos minutos y vuelve a probar.");
                return;
            }
            try (Connection c = fuente.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "SELECT id_cliente, nombre, correo, telefono, direccion, clave_salt, clave_hash FROM CLIENTES_TIENDA WHERE correo = ?")) {
                ps.setString(1, correo);
                try (ResultSet rs = ps.executeQuery()) {
                    boolean ok = false;
                    Cliente cli = null;
                    if (rs.next()) {
                        String esperado = rs.getString("clave_hash");
                        String calculado = derivar(clave, rs.getString("clave_salt"));
                        ok = iguales(esperado, calculado);
                        if (ok) {
                            cli = new Cliente(rs.getInt("id_cliente"), rs.getString("nombre"), rs.getString("correo"),
                                    rs.getString("telefono"), rs.getString("direccion"));
                        }
                    } else {
                        derivar(clave, "00000000000000000000000000000000"); // mismo tiempo de respuesta con o sin cuenta
                    }
                    if (!ok) {
                        anotarFallo(llave);
                        error(ctx, 401, "Correo o clave incorrectos.");
                        return;
                    }
                    INTENTOS.remove(llave);
                    limpiarSesionesVencidas(c);
                    String token = nuevaSesion(c, cli.id);
                    ctx.json(mapa("ok", true, "token", token, "cliente", cli.comoMapa()));
                }
            } catch (SQLException e) {
                registrarFallo("login", e);
                error(ctx, 500, "No se pudo iniciar sesión. Intenta otra vez.");
            }
        });

        app.post("/api/cliente/logout", ctx -> {
            String token = tokenDe(ctx);
            if (token != null && esquemaListo) {
                try (Connection c = fuente.getConnection();
                     PreparedStatement ps = c.prepareStatement("DELETE FROM SESIONES_CLIENTE WHERE token_hash = ?")) {
                    ps.setString(1, sha256(token));
                    ps.executeUpdate();
                } catch (SQLException e) {
                    registrarFallo("logout", e);
                }
            }
            ctx.json(mapa("ok", true));
        });

        app.get("/api/cliente/me", ctx -> {
            Cliente cli = autenticar(ctx);
            if (cli == null) {
                return;
            }
            try (Connection c = fuente.getConnection()) {
                Map<String, Object> r = mapa("ok", true, "cliente", cli.comoMapa());
                r.put("perfil", leerPerfil(c, cli.id));
                r.put("perfil_compras", perfilDeCompras(c, cli.id));
                double gastado = 0;
                int pedidos = 0;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT COUNT(*), COALESCE(SUM(t.total), 0) FROM PEDIDOS_CLIENTE pc INNER JOIN COMPRAS_TIENDA t ON t.id_compra = pc.id_compra WHERE pc.id_cliente = ?")) {
                    ps.setInt(1, cli.id);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            pedidos = rs.getInt(1);
                            gastado = rs.getDouble(2);
                        }
                    }
                }
                r.put("resumen", mapa("pedidos", pedidos, "gastado", Math.round(gastado * 100.0) / 100.0));
                ctx.json(r);
            } catch (SQLException e) {
                registrarFallo("me", e);
                error(ctx, 500, "No se pudo cargar tu cuenta.");
            }
        });

        app.put("/api/cliente/me", ctx -> {
            Cliente cli = autenticar(ctx);
            if (cli == null) {
                return;
            }
            Map<String, Object> b = cuerpo(ctx);
            String nombre = texto(b, "nombre", 120);
            String telefono = texto(b, "telefono", 40);
            String direccion = texto(b, "direccion", 250);
            if (nombre.length() < 2) {
                error(ctx, 400, "Escribe tu nombre completo.");
                return;
            }
            try (Connection c = fuente.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "UPDATE CLIENTES_TIENDA SET nombre = ?, telefono = ?, direccion = ? WHERE id_cliente = ?")) {
                ps.setString(1, nombre);
                ps.setString(2, telefono);
                ps.setString(3, direccion);
                ps.setInt(4, cli.id);
                ps.executeUpdate();
                ctx.json(mapa("ok", true, "cliente", new Cliente(cli.id, nombre, cli.correo, telefono, direccion).comoMapa()));
            } catch (SQLException e) {
                registrarFallo("actualizar", e);
                error(ctx, 500, "No se pudieron guardar tus datos.");
            }
        });

        app.get("/api/cliente/pedidos", ctx -> {
            Cliente cli = autenticar(ctx);
            if (cli == null) {
                return;
            }
            try (Connection c = fuente.getConnection()) {
                ctx.json(mapa("ok", true, "pedidos", pedidosDe(c, cli.id)));
            } catch (SQLException e) {
                registrarFallo("pedidos", e);
                error(ctx, 500, "No se pudieron cargar tus pedidos.");
            }
        });

        app.put("/api/cliente/perfil-ia", ctx -> {
            Cliente cli = autenticar(ctx);
            if (cli == null) {
                return;
            }
            Map<String, Object> b = cuerpo(ctx);
            String perfil = String.valueOf(b.getOrDefault("perfil", "")).trim();
            if (perfil.length() > MAX_PERFIL || !PERFIL_OK.matcher(perfil).matches()) {
                error(ctx, 400, "Perfil no válido.");
                return;
            }
            try (Connection c = fuente.getConnection()) {
                guardarPerfil(c, cli.id, perfil);
                ctx.json(mapa("ok", true));
            } catch (SQLException e) {
                registrarFallo("perfil", e);
                error(ctx, 500, "No se pudo guardar tu perfil.");
            }
        });
    }

    // ------------------------------------------------------------------ esquema

    private static synchronized boolean asegurarEsquema() {
        if (esquemaListo) {
            return true;
        }
        try (Connection c = fuente.getConnection(); Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS CLIENTES_TIENDA ("
                    + "id_cliente INT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, "
                    + "nombre VARCHAR(150) NOT NULL, "
                    + "correo VARCHAR(150) NOT NULL UNIQUE, "
                    + "telefono VARCHAR(40), "
                    + "direccion VARCHAR(250), "
                    + "clave_salt VARCHAR(64) NOT NULL, "
                    + "clave_hash VARCHAR(128) NOT NULL, "
                    + "fecha_registro TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL)");
            st.execute("CREATE TABLE IF NOT EXISTS SESIONES_CLIENTE ("
                    + "token_hash VARCHAR(64) PRIMARY KEY, "
                    + "id_cliente INT NOT NULL, "
                    + "expira TIMESTAMP NOT NULL, "
                    + "CONSTRAINT fk_ses_cliente FOREIGN KEY (id_cliente) REFERENCES CLIENTES_TIENDA (id_cliente) ON DELETE CASCADE)");
            st.execute("CREATE TABLE IF NOT EXISTS PERFIL_IA_CLIENTE ("
                    + "id_cliente INT PRIMARY KEY, "
                    + "perfil VARCHAR(4000) NOT NULL, "
                    + "actualizado TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL, "
                    + "CONSTRAINT fk_perfil_cliente FOREIGN KEY (id_cliente) REFERENCES CLIENTES_TIENDA (id_cliente) ON DELETE CASCADE)");
            PagosTienda.asegurarEsquema(c);
            esquemaListo = true;
            return true;
        } catch (SQLException e) {
            registrarFallo("esquema", e);
            return false;
        }
    }

    // ------------------------------------------------------------------ sesion

    /** Para el controlador de compras: devuelve el cliente de la sesion o null (sin cuenta o sesion vencida). */
    public static Cliente clienteOpcional(Context ctx) {
        String token = tokenDe(ctx);
        if (token == null || !esquemaListo) {
            return null;
        }
        try (Connection c = fuente.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT cl.id_cliente, cl.nombre, cl.correo, cl.telefono, cl.direccion FROM SESIONES_CLIENTE s "
                             + "INNER JOIN CLIENTES_TIENDA cl ON cl.id_cliente = s.id_cliente WHERE s.token_hash = ? AND s.expira > ?")) {
            ps.setString(1, sha256(token));
            ps.setTimestamp(2, Timestamp.from(Instant.now()));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new Cliente(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5));
                }
            }
        } catch (SQLException e) {
            registrarFallo("sesion", e);
        }
        return null;
    }

    private static Cliente autenticar(Context ctx) {
        Cliente cli = clienteOpcional(ctx);
        if (cli == null) {
            error(ctx, 401, "Inicia sesión para ver tu cuenta.");
        }
        return cli;
    }

    private static String tokenDe(Context ctx) {
        String h = ctx.header("Authorization");
        if (h == null || !h.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        String t = h.substring(7).trim();
        return (t.length() < 20 || t.length() > 100) ? null : t;
    }

    private static String nuevaSesion(Connection c, int idCliente) throws SQLException {
        byte[] b = new byte[32];
        ALEATORIO.nextBytes(b);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO SESIONES_CLIENTE (token_hash, id_cliente, expira) VALUES (?, ?, ?)")) {
            ps.setString(1, sha256(token));
            ps.setInt(2, idCliente);
            ps.setTimestamp(3, Timestamp.from(Instant.now().plus(DIAS_SESION, ChronoUnit.DAYS)));
            ps.executeUpdate();
        }
        return token;
    }

    private static void limpiarSesionesVencidas(Connection c) {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM SESIONES_CLIENTE WHERE expira < ?")) {
            ps.setTimestamp(1, Timestamp.from(Instant.now()));
            ps.executeUpdate();
        } catch (SQLException e) {
            registrarFallo("limpiar", e);
        }
    }

    // ------------------------------------------------------------------ datos del cliente

    private static boolean existeCorreo(Connection c, String correo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM CLIENTES_TIENDA WHERE correo = ?")) {
            ps.setString(1, correo);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static String leerPerfil(Connection c, int idCliente) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT perfil FROM PERFIL_IA_CLIENTE WHERE id_cliente = ?")) {
            ps.setInt(1, idCliente);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : "";
            }
        }
    }

    private static void guardarPerfil(Connection c, int idCliente, String perfil) throws SQLException {
        try (PreparedStatement up = c.prepareStatement("UPDATE PERFIL_IA_CLIENTE SET perfil = ?, actualizado = ? WHERE id_cliente = ?")) {
            up.setString(1, perfil);
            up.setTimestamp(2, Timestamp.from(Instant.now()));
            up.setInt(3, idCliente);
            if (up.executeUpdate() > 0) {
                return;
            }
        }
        try (PreparedStatement ins = c.prepareStatement("INSERT INTO PERFIL_IA_CLIENTE (id_cliente, perfil, actualizado) VALUES (?, ?, ?)")) {
            ins.setInt(1, idCliente);
            ins.setString(2, perfil);
            ins.setTimestamp(3, Timestamp.from(Instant.now()));
            ins.executeUpdate();
        }
    }

    /** Gustos que salen de lo que la persona ya compro con su cuenta, en el mismo formato del perfil del navegador. */
    private static String perfilDeCompras(Connection c, int idCliente) {
        Map<String, Double> cat = new LinkedHashMap<>();
        Map<String, Double> marca = new LinkedHashMap<>();
        Map<String, Double> sku = new LinkedHashMap<>();
        String sql = "SELECT cp.nombre_categoria, p.marca, p.sku_codigo, COUNT(*) FROM PEDIDOS_CLIENTE pc "
                + "INNER JOIN COMPRAS_TIENDA_DETALLE d ON d.id_compra = pc.id_compra "
                + "INNER JOIN PRODUCTOS p ON p.id_producto = d.id_producto "
                + "LEFT JOIN CATEGORIAS_PRODUCTO cp ON cp.id_categoria = p.id_categoria "
                + "WHERE pc.id_cliente = ? GROUP BY cp.nombre_categoria, p.marca, p.sku_codigo";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, idCliente);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    double peso = 5.0 * rs.getInt(4);
                    sumar(cat, rs.getString(1), peso);
                    sumar(marca, rs.getString(2), peso);
                    sumar(sku, rs.getString(3), peso);
                }
            }
        } catch (SQLException e) {
            registrarFallo("perfil_compras", e);
            return "";
        }
        List<String> partes = new ArrayList<>();
        emitir(partes, "c", cat, 8);
        emitir(partes, "m", marca, 8);
        emitir(partes, "s", sku, 12);
        return String.join("|", partes);
    }

    private static void sumar(Map<String, Double> m, String clave, double peso) {
        if (clave == null || clave.trim().isEmpty()) {
            return;
        }
        m.merge(clave.trim(), peso, (a, b) -> a + b);
    }

    private static void emitir(List<String> partes, String tipo, Map<String, Double> m, int max) {
        List<Map.Entry<String, Double>> orden = new ArrayList<>(m.entrySet());
        orden.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        int n = 0;
        for (Map.Entry<String, Double> e : orden) {
            if (n++ >= max) {
                break;
            }
            // formato igual al del navegador: la clave va codificada como encodeURIComponent
            partes.add(tipo + ":" + codificar(e.getKey()) + ":" + String.format(java.util.Locale.ROOT, "%.2f", e.getValue()));
        }
    }

    /** Igual que encodeURIComponent de JavaScript, para que el servidor y el navegador hablen el mismo formato. */
    private static String codificar(String s) {
        StringBuilder sb = new StringBuilder();
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
            int v = b & 0xFF;
            char ch = (char) v;
            boolean libre = (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9')
                    || ch == '-' || ch == '_' || ch == '.' || ch == '!' || ch == '~' || ch == '*' || ch == '\'' || ch == '(' || ch == ')';
            if (libre && v < 128) {
                sb.append(ch);
            } else {
                sb.append('%').append(String.format("%02X", v));
            }
        }
        return sb.toString();
    }

    private static List<Map<String, Object>> pedidosDe(Connection c, int idCliente) throws SQLException {
        List<Map<String, Object>> pedidos = new ArrayList<>();
        Map<Integer, Map<String, Object>> porId = new LinkedHashMap<>();
        String sql = "SELECT t.id_compra, t.total, t.estado, t.fecha_compra, pg.metodo, pg.estado_pago, pg.referencia "
                + "FROM PEDIDOS_CLIENTE pc INNER JOIN COMPRAS_TIENDA t ON t.id_compra = pc.id_compra "
                + "LEFT JOIN PAGOS_TIENDA pg ON pg.id_compra = t.id_compra "
                + "WHERE pc.id_cliente = ? ORDER BY t.fecha_compra DESC, t.id_compra DESC";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, idCliente);
            ps.setMaxRows(50);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> p = new LinkedHashMap<>();
                    p.put("id", rs.getInt(1));
                    p.put("total", rs.getDouble(2));
                    p.put("estado", rs.getString(3));
                    Timestamp f = rs.getTimestamp(4);
                    p.put("fecha", f == null ? "" : f.toInstant().toString());
                    p.put("metodo_pago", rs.getString(5));
                    p.put("estado_pago", rs.getString(6));
                    p.put("referencia_pago", rs.getString(7));
                    p.put("items", new ArrayList<Map<String, Object>>());
                    porId.put(rs.getInt(1), p);
                    pedidos.add(p);
                }
            }
        }
        if (pedidos.isEmpty()) {
            return pedidos;
        }
        String det = "SELECT d.id_compra, p.nombre_producto, d.cantidad, d.subtotal FROM PEDIDOS_CLIENTE pc "
                + "INNER JOIN COMPRAS_TIENDA_DETALLE d ON d.id_compra = pc.id_compra "
                + "INNER JOIN PRODUCTOS p ON p.id_producto = d.id_producto WHERE pc.id_cliente = ? ORDER BY d.id_compra";
        try (PreparedStatement ps = c.prepareStatement(det)) {
            ps.setInt(1, idCliente);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> p = porId.get(rs.getInt(1));
                    if (p == null) {
                        continue;
                    }
                    List<Map<String, Object>> items = (List<Map<String, Object>>) p.get("items");
                    items.add(mapa("producto", rs.getString(2), "cantidad", rs.getInt(3), "subtotal", rs.getDouble(4)));
                }
            }
        }
        return pedidos;
    }

    // ------------------------------------------------------------------ claves y limites

    private static String validarClave(String clave) {
        if (clave == null || clave.length() < 8) {
            return "La clave debe tener al menos 8 caracteres.";
        }
        if (clave.length() > 100) {
            return "La clave es demasiado larga.";
        }
        boolean letra = false;
        boolean numero = false;
        for (int i = 0; i < clave.length(); i++) {
            char ch = clave.charAt(i);
            if (Character.isLetter(ch)) {
                letra = true;
            } else if (Character.isDigit(ch)) {
                numero = true;
            }
        }
        return (letra && numero) ? null : "La clave debe tener letras y números.";
    }

    private static String derivar(String clave, String saltHex) {
        try {
            PBEKeySpec spec = new PBEKeySpec(clave.toCharArray(), desdeHex(saltHex), ITERACIONES, 256);
            byte[] h = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return aHex(h);
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo procesar la clave", e);
        }
    }

    private static boolean iguales(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean bloqueado(String llave) {
        long[] v = INTENTOS.get(llave);
        if (v == null) {
            return false;
        }
        if (System.currentTimeMillis() - v[1] > VENTANA_INTENTOS_MS) {
            INTENTOS.remove(llave);
            return false;
        }
        return v[0] >= MAX_INTENTOS;
    }

    private static void anotarFallo(String llave) {
        if (INTENTOS.size() > 5000) {
            INTENTOS.clear();
        }
        long ahora = System.currentTimeMillis();
        INTENTOS.merge(llave, new long[]{1, ahora}, (viejo, nuevo) ->
                (ahora - viejo[1] > VENTANA_INTENTOS_MS) ? nuevo : new long[]{viejo[0] + 1, viejo[1]});
    }

    private static boolean excedeRegistros(String ip) {
        if (REGISTROS.size() > 5000) {
            REGISTROS.clear();
        }
        long ahora = System.currentTimeMillis();
        long[] v = REGISTROS.merge(String.valueOf(ip), new long[]{1, ahora}, (viejo, nuevo) ->
                (ahora - viejo[1] > 3_600_000L) ? nuevo : new long[]{viejo[0] + 1, viejo[1]});
        return v[0] > MAX_REGISTROS_POR_HORA;
    }

    // ------------------------------------------------------------------ utilidades

    private static Map<String, Object> cuerpo(Context ctx) {
        try {
            Map<String, Object> b = ctx.bodyAsClass(Map.class);
            return b == null ? new LinkedHashMap<>() : b;
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private static String texto(Map<String, Object> b, String clave, int max) {
        Object o = b.get(clave);
        String s = o == null ? "" : String.valueOf(o).trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static void error(Context ctx, int codigo, String mensaje) {
        ctx.status(codigo).json(mapa("ok", false, "error", mensaje));
    }

    static Map<String, Object> mapa(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    private static boolean esDuplicado(SQLException e) {
        String estado = e.getSQLState();
        return "23505".equals(estado) || "23000".equals(estado) || (e.getMessage() != null && e.getMessage().toLowerCase().contains("unique"));
    }

    private static void registrarFallo(String donde, Exception e) {
        System.err.println("[!] Cuentas de cliente (" + donde + "): " + e.getMessage());
    }

    private static String sha256(String s) {
        try {
            return aHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String aleatorioHex(int bytes) {
        byte[] b = new byte[bytes];
        ALEATORIO.nextBytes(b);
        return aHex(b);
    }

    private static String aHex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) {
            sb.append(String.format("%02x", x));
        }
        return sb.toString();
    }

    private static byte[] desdeHex(String h) {
        byte[] b = new byte[h.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        }
        return b;
    }

    private ClientesTiendaController() {
    }
}
