/* ==============================================================================
   CUENTA DE CLIENTE DE LA TIENDA
   - Registro e inicio de sesion (correo + clave). La clave nunca se guarda en el navegador: el servidor devuelve un
     codigo de sesion (token) que se guarda aqui y se manda en la cabecera Authorization de cada pedido.
   - Panel de la persona: resumen, sus pedidos (con el metodo de pago), sus datos y "tus gustos".
   - "Tus gustos": el historial de lo que ve, marca como favorito, agrega y compra (historial_busqueda.js) se guarda
     tambien en la cuenta y se mezcla al iniciar sesion, asi "Para ti" funciona igual en cualquier navegador.
   - Es independiente del acceso del personal de Alicorp (panel interno): son sesiones distintas.
   Todo esta protegido con try/catch: si el almacenamiento esta bloqueado, la tienda sigue funcionando como invitado.
   ============================================================================== */
(function () {
    "use strict";

    const CLAVE_TOKEN = "alicorp_cliente_token";
    const H = window.AlicorpHistorial || null;
    const esc = (t) => String(t == null ? "" : t).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
    const dinero = (n) => "S/ " + Number(n || 0).toLocaleString("es-PE", { minimumFractionDigits: 2, maximumFractionDigits: 2 });

    const METODOS = { contra_entrega: "Pago contra entrega", yape_plin: "Yape / Plin", transferencia: "Transferencia bancaria" };
    const ESTADOS_PAGO = { pendiente_cobro: "Se cobra al entregar", por_verificar: "Pago por verificar", pagado: "Pagado" };
    const ESTADOS_PEDIDO = { pendiente: "Recibido", preparando: "Preparando", enviado: "En camino", entregado: "Entregado" };

    let token = "";
    try { token = window.localStorage.getItem(CLAVE_TOKEN) || ""; } catch (e) { token = ""; }
    let cliente = null;          // { id, nombre, correo, telefono, direccion } cuando hay sesion
    let datosCuenta = null;      // respuesta de /api/cliente/me
    const oyentes = [];          // se avisa al iniciar o cerrar sesion
    let modal = null, caja = null;
    let temporizadorSync = null;

    function guardarToken(t) {
        token = t || "";
        try {
            if (token) window.localStorage.setItem(CLAVE_TOKEN, token);
            else window.localStorage.removeItem(CLAVE_TOKEN);
        } catch (e) { /* sin almacenamiento: la sesion dura hasta cerrar la pestana */ }
    }

    function headers(extra) {
        const h = Object.assign({}, extra || {});
        if (token) h.Authorization = "Bearer " + token;
        return h;
    }

    async function api(url, metodo, cuerpo) {
        const opciones = { method: metodo || "GET", headers: headers(cuerpo ? { "Content-Type": "application/json" } : {}) };
        if (cuerpo) opciones.body = JSON.stringify(cuerpo);
        let r, d;
        try {
            r = await fetch(url, opciones);
            d = await r.json().catch(() => ({}));
        } catch (e) {
            return { ok: false, estado: 0, error: "No se pudo conectar con el servidor. Intenta otra vez." };
        }
        if (!r.ok) {
            if (r.status === 401 && token) { sesionExpirada(); }
            return { ok: false, estado: r.status, error: d.error || "Error del servidor (" + r.status + ")" };
        }
        d.estado = r.status;
        return d;
    }

    function avisarCambio() {
        oyentes.forEach((fn) => { try { fn(cliente); } catch (e) { /* un oyente nunca rompe la cuenta */ } });
        pintarBoton();
    }

    function sesionExpirada() {
        guardarToken("");
        cliente = null; datosCuenta = null;
        avisarCambio();
    }

    // ------------------------------------------------------------------ perfil de gustos <-> cuenta
    function subirPerfil() {
        if (!token || !H) return Promise.resolve();
        return api("/api/cliente/perfil-ia", "PUT", { perfil: H.perfilTexto() });
    }

    // Cada cambio del historial se guarda en la cuenta unos segundos despues (una sola vez aunque haya varios).
    function programarSubida() {
        if (!token) return;
        clearTimeout(temporizadorSync);
        temporizadorSync = setTimeout(subirPerfil, 2500);
    }

    function mezclarPerfilDelServidor(d) {
        if (!H) return;
        // Silenciamos el aviso mientras mezclamos para no subir dos veces; al final se sube el resultado una vez.
        if (d.perfil) H.fusionar(d.perfil);
        if (d.perfil_compras) H.fusionar(d.perfil_compras);
    }

    // ------------------------------------------------------------------ sesion
    async function cargarCuenta() {
        if (!token) return null;
        const d = await api("/api/cliente/me");
        if (!d.ok) return null;
        cliente = d.cliente;
        datosCuenta = d;
        mezclarPerfilDelServidor(d);
        programarSubida();
        avisarCambio();
        return d;
    }

    async function entrar(correo, clave) {
        const d = await api("/api/cliente/login", "POST", { correo: correo, clave: clave });
        if (d.ok) await iniciarConToken(d.token, d.cliente);
        return d;
    }

    async function registrar(datos) {
        const d = await api("/api/cliente/registro", "POST", datos);
        if (d.ok) await iniciarConToken(d.token, d.cliente);
        return d;
    }

    async function iniciarConToken(t, c) {
        guardarToken(t);
        cliente = c;
        datosCuenta = null;
        // Lo que esta persona ya estuvo viendo como invitada pasa a su cuenta, y lo de su cuenta llega a este navegador.
        await cargarCuenta();
        if (!datosCuenta) { avisarCambio(); }
    }

    async function salir() {
        clearTimeout(temporizadorSync);
        // Se guarda lo ultimo en la cuenta y se limpia este navegador (puede ser un equipo compartido).
        try { await subirPerfil(); } catch (e) { /* si falla, igual se cierra la sesion */ }
        try { await api("/api/cliente/logout", "POST", {}); } catch (e) { /* el token se descarta igual */ }
        guardarToken("");
        cliente = null; datosCuenta = null;
        if (H) H.borrarHistorial();
        avisarCambio();
    }

    // ------------------------------------------------------------------ boton del encabezado
    function pintarBoton() {
        const b = document.getElementById("btnCuenta");
        if (!b) return;
        const nombre = cliente ? String(cliente.nombre || "").trim().split(/\s+/)[0] : "";
        const span = b.querySelector("span");
        if (span) span.textContent = cliente ? (nombre || "Mi cuenta") : "Ingresar";
        b.classList.toggle("con-sesion", !!cliente);
        b.setAttribute("aria-label", cliente ? "Abrir mi cuenta" : "Ingresar o crear una cuenta");
    }

    // ------------------------------------------------------------------ ventana
    function asegurarModal() {
        if (modal) return;
        modal = document.createElement("div");
        modal.className = "modal modal-cuenta";
        modal.id = "modalCuenta";
        caja = document.createElement("div");
        caja.className = "caja caja-cuenta";
        caja.setAttribute("role", "dialog");
        caja.setAttribute("aria-modal", "true");
        modal.appendChild(caja);
        document.body.appendChild(modal);
        modal.addEventListener("click", (e) => { if (e.target === modal) cerrar(); });
        document.addEventListener("keydown", (e) => { if (e.key === "Escape" && modal.classList.contains("visible")) cerrar(); });
    }

    function cerrar() { if (modal) modal.classList.remove("visible"); }

    function mostrar(html) {
        asegurarModal();
        caja.innerHTML = html;
        modal.classList.add("visible");
    }

    function mostrarError(id, texto) {
        const e = document.getElementById(id);
        if (!e) return;
        e.textContent = texto;
        e.classList.add("visible");
    }

    /** vista: "entrar" | "registro" | "panel". Si hay sesion siempre se abre el panel. */
    function abrir(vista, precarga) {
        if (cliente) { abrirPanel("resumen"); return; }
        if (vista === "registro") vistaRegistro(precarga); else vistaEntrar(precarga);
    }

    function pestanasEntrada(activa) {
        return `<div class="cuenta-pestanas" role="tablist">
            <button type="button" role="tab" class="${activa === "entrar" ? "act" : ""}" data-ir="entrar">Ya tengo cuenta</button>
            <button type="button" role="tab" class="${activa === "registro" ? "act" : ""}" data-ir="registro">Crear cuenta</button>
        </div>`;
    }

    function enlazarPestanas() {
        caja.querySelectorAll("[data-ir]").forEach((b) => {
            b.onclick = () => { if (b.dataset.ir === "registro") vistaRegistro(); else vistaEntrar(); };
        });
    }

    function vistaEntrar(precarga) {
        precarga = precarga || {};
        mostrar(`
            <h2>Mi cuenta</h2>
            <p class="sub">Entra para ver tus pedidos y recibir recomendaciones según lo que ves y compras.</p>
            ${pestanasEntrada("entrar")}
            <form id="formEntrar" autocomplete="on">
                <label for="eCorreo">Correo electrónico</label>
                <input id="eCorreo" type="email" required maxlength="150" autocomplete="email" placeholder="tucorreo@ejemplo.com" value="${esc(precarga.correo || "")}">
                <label for="eClave">Contraseña</label>
                <input id="eClave" type="password" required maxlength="100" autocomplete="current-password">
                <div class="error" id="errCuenta" role="alert"></div>
                <div class="fila-botones">
                    <button type="button" class="btn-secundario" id="eCerrar">Cerrar</button>
                    <button type="submit" class="btn-grande" id="eEnviar">Entrar</button>
                </div>
            </form>`);
        enlazarPestanas();
        document.getElementById("eCerrar").onclick = cerrar;
        document.getElementById(precarga.correo ? "eClave" : "eCorreo").focus();
        document.getElementById("formEntrar").onsubmit = async (ev) => {
            ev.preventDefault();
            const b = document.getElementById("eEnviar");
            b.disabled = true; b.textContent = "Entrando...";
            const d = await entrar(document.getElementById("eCorreo").value, document.getElementById("eClave").value);
            if (!d.ok) {
                mostrarError("errCuenta", d.error);
                b.disabled = false; b.textContent = "Entrar";
                return;
            }
            abrirPanel("resumen");
        };
    }

    function vistaRegistro(precarga) {
        precarga = precarga || {};
        mostrar(`
            <h2>Crear cuenta</h2>
            <p class="sub">Con tu cuenta ves el estado de tus pedidos y "Para ti" aprende de lo que miras y compras, en cualquier navegador.</p>
            ${pestanasEntrada("registro")}
            <form id="formRegistro" autocomplete="on">
                <label for="rNombre">Nombre completo</label>
                <input id="rNombre" required minlength="2" maxlength="120" autocomplete="name" placeholder="Ej: María Pérez" value="${esc(precarga.nombre || "")}">
                <label for="rCorreo">Correo electrónico</label>
                <input id="rCorreo" type="email" required maxlength="150" autocomplete="email" placeholder="tucorreo@ejemplo.com" value="${esc(precarga.correo || "")}">
                <label for="rTelefono">Teléfono (opcional)</label>
                <input id="rTelefono" maxlength="40" autocomplete="tel" placeholder="999 999 999" value="${esc(precarga.telefono || "")}">
                <label for="rDireccion">Dirección de entrega (opcional)</label>
                <textarea id="rDireccion" rows="2" maxlength="250" autocomplete="street-address" placeholder="Calle, número, distrito">${esc(precarga.direccion || "")}</textarea>
                <label for="rClave">Contraseña</label>
                <input id="rClave" type="password" required minlength="8" maxlength="100" autocomplete="new-password" aria-describedby="ayudaClave">
                <small class="ayuda" id="ayudaClave">Mínimo 8 caracteres, con al menos una letra y un número.</small>
                <div class="error" id="errCuenta" role="alert"></div>
                <div class="fila-botones">
                    <button type="button" class="btn-secundario" id="rCerrar">Cerrar</button>
                    <button type="submit" class="btn-grande" id="rEnviar">Crear mi cuenta</button>
                </div>
            </form>`);
        enlazarPestanas();
        document.getElementById("rCerrar").onclick = cerrar;
        document.getElementById(precarga.nombre ? "rClave" : "rNombre").focus();
        document.getElementById("formRegistro").onsubmit = async (ev) => {
            ev.preventDefault();
            const b = document.getElementById("rEnviar");
            b.disabled = true; b.textContent = "Creando...";
            const d = await registrar({
                nombre: document.getElementById("rNombre").value,
                correo: document.getElementById("rCorreo").value,
                telefono: document.getElementById("rTelefono").value,
                direccion: document.getElementById("rDireccion").value,
                clave: document.getElementById("rClave").value,
            });
            if (!d.ok) {
                mostrarError("errCuenta", d.error);
                b.disabled = false; b.textContent = "Crear mi cuenta";
                return;
            }
            abrirPanel("resumen");
        };
    }

    // ------------------------------------------------------------------ panel
    /** Lee del texto del perfil las claves con mas peso: {c:[...], m:[...]} */
    function gustos() {
        const r = { c: [], m: [] };
        if (!H) return r;
        H.perfilTexto().split("|").forEach((parte) => {
            const x = parte.split(":");
            if (x.length !== 3 || !r[x[0]]) return;
            try { r[x[0]].push(decodeURIComponent(x[1])); } catch (e) { /* clave mal codificada: se ignora */ }
        });
        return r;
    }

    function pestanasPanel(activa) {
        const t = [["resumen", "Resumen"], ["pedidos", "Mis pedidos"], ["datos", "Mis datos"]];
        return `<div class="cuenta-pestanas" role="tablist">${t.map((p) => `<button type="button" role="tab" class="${activa === p[0] ? "act" : ""}" data-p="${p[0]}">${p[1]}</button>`).join("")}</div>`;
    }

    function enlazarPanel() {
        caja.querySelectorAll("[data-p]").forEach((b) => { b.onclick = () => abrirPanel(b.dataset.p); });
        const cerrarBtn = document.getElementById("cCerrarPanel");
        if (cerrarBtn) cerrarBtn.onclick = cerrar;
    }

    async function abrirPanel(pestana) {
        if (!cliente) { vistaEntrar(); return; }
        if (!datosCuenta) await cargarCuenta();
        if (!cliente) { vistaEntrar(); return; }
        if (pestana === "pedidos") return vistaPedidos();
        if (pestana === "datos") return vistaDatos();
        vistaResumen();
    }

    function vistaResumen() {
        const r = (datosCuenta && datosCuenta.resumen) || { pedidos: 0, gastado: 0 };
        const g = gustos();
        const chips = (lista) => lista.slice(0, 5).map((x) => `<span class="chip-gusto">${esc(x)}</span>`).join("");
        const hayGustos = g.c.length || g.m.length;
        mostrar(`
            <h2>Hola, ${esc(String(cliente.nombre).trim().split(/\s+/)[0])}</h2>
            <p class="sub">${esc(cliente.correo)}</p>
            ${pestanasPanel("resumen")}
            <div class="cuenta-cifras">
                <div><b>${Number(r.pedidos).toLocaleString("es-PE")}</b><span>pedidos</span></div>
                <div><b>${dinero(r.gastado)}</b><span>en compras</span></div>
            </div>
            <h3 class="cuenta-sub">Tus gustos</h3>
            ${hayGustos ? `
                <p class="sub">Esto es lo que la tienda aprendió de lo que ves, guardas y compras. Alimenta la sección "Para ti". Tus compras siempre cuentan.</p>
                ${g.c.length ? `<div class="gustos-fila"><small>Categorías</small><div>${chips(g.c)}</div></div>` : ""}
                ${g.m.length ? `<div class="gustos-fila"><small>Marcas</small><div>${chips(g.m)}</div></div>` : ""}
                <button type="button" class="btn-secundario" id="cBorrarGustos">Borrar mis gustos</button>`
                : `<p class="sub">Aún no hay nada. Mira productos, guárdalos en favoritos o cómpralos y aquí verás lo que aprendimos de ti.</p>`}
            <div class="fila-botones">
                <button type="button" class="btn-secundario" id="cCerrarPanel">Cerrar</button>
                <button type="button" class="btn-secundario" id="cSalir">Cerrar sesión</button>
            </div>`);
        enlazarPanel();
        document.getElementById("cSalir").onclick = async () => { await salir(); cerrar(); };
        const bg = document.getElementById("cBorrarGustos");
        if (bg) bg.onclick = async () => {
            bg.disabled = true;
            if (H) H.borrarHistorial();
            clearTimeout(temporizadorSync);
            await subirPerfil();
            vistaResumen();
        };
    }

    async function vistaPedidos() {
        mostrar(`<h2>Mis pedidos</h2>${pestanasPanel("pedidos")}<p class="sub">Cargando...</p>`);
        enlazarPanel();
        const d = await api("/api/cliente/pedidos");
        if (!d.ok) {
            mostrar(`<h2>Mis pedidos</h2>${pestanasPanel("pedidos")}<div class="error visible">${esc(d.error)}</div>
                <div class="fila-botones"><button type="button" class="btn-secundario" id="cCerrarPanel">Cerrar</button></div>`);
            enlazarPanel();
            return;
        }
        const lista = d.pedidos || [];
        const tarjetas = lista.map((p) => {
            const fecha = p.fecha ? new Date(p.fecha).toLocaleDateString("es-PE", { day: "2-digit", month: "short", year: "numeric" }) : "";
            const estado = ESTADOS_PEDIDO[String(p.estado || "").toLowerCase()] || p.estado || "";
            const metodo = METODOS[p.metodo_pago] || (p.metodo_pago ? p.metodo_pago : "");
            const pago = ESTADOS_PAGO[p.estado_pago] || "";
            return `<article class="pedido-cuenta">
                <header><b>Compra N.º ${esc(p.id)}</b><span class="etq-estado">${esc(estado)}</span></header>
                <small>${esc(fecha)}${metodo ? " · " + esc(metodo) : ""}${pago ? " · " + esc(pago) : ""}${p.referencia_pago ? " · Op. " + esc(p.referencia_pago) : ""}</small>
                <ul>${(p.items || []).map((i) => `<li><span>${esc(i.cantidad)} x ${esc(i.producto)}</span><b>${dinero(i.subtotal)}</b></li>`).join("")}</ul>
                <div class="pedido-total"><span>Total</span><b>${dinero(p.total)}</b></div>
            </article>`;
        }).join("");
        mostrar(`
            <h2>Mis pedidos</h2>
            ${pestanasPanel("pedidos")}
            ${lista.length ? `<div class="pedidos-cuenta">${tarjetas}</div>`
                : `<p class="sub">Todavía no tienes pedidos en tu cuenta. Las compras que hagas con la sesión iniciada aparecerán aquí.</p>`}
            <div class="fila-botones"><button type="button" class="btn-secundario" id="cCerrarPanel">Cerrar</button></div>`);
        enlazarPanel();
    }

    function vistaDatos() {
        mostrar(`
            <h2>Mis datos</h2>
            ${pestanasPanel("datos")}
            <form id="formDatos" autocomplete="on">
                <label for="dNombre">Nombre completo</label>
                <input id="dNombre" required minlength="2" maxlength="120" autocomplete="name" value="${esc(cliente.nombre)}">
                <label for="dCorreo">Correo electrónico</label>
                <input id="dCorreo" type="email" value="${esc(cliente.correo)}" disabled>
                <label for="dTelefono">Teléfono</label>
                <input id="dTelefono" maxlength="40" autocomplete="tel" value="${esc(cliente.telefono)}">
                <label for="dDireccion">Dirección de entrega</label>
                <textarea id="dDireccion" rows="2" maxlength="250" autocomplete="street-address">${esc(cliente.direccion)}</textarea>
                <div class="error" id="errCuenta" role="alert"></div>
                <div class="ok-cuenta" id="okCuenta" role="status"></div>
                <div class="fila-botones">
                    <button type="button" class="btn-secundario" id="cCerrarPanel">Cerrar</button>
                    <button type="submit" class="btn-grande" id="dGuardar">Guardar cambios</button>
                </div>
            </form>`);
        enlazarPanel();
        document.getElementById("formDatos").onsubmit = async (ev) => {
            ev.preventDefault();
            const b = document.getElementById("dGuardar");
            b.disabled = true; b.textContent = "Guardando...";
            const d = await api("/api/cliente/me", "PUT", {
                nombre: document.getElementById("dNombre").value,
                telefono: document.getElementById("dTelefono").value,
                direccion: document.getElementById("dDireccion").value,
            });
            b.disabled = false; b.textContent = "Guardar cambios";
            if (!d.ok) { mostrarError("errCuenta", d.error); return; }
            cliente = d.cliente;
            if (datosCuenta) datosCuenta.cliente = d.cliente;
            document.getElementById("errCuenta").classList.remove("visible");
            const ok = document.getElementById("okCuenta");
            ok.textContent = "Datos guardados.";
            ok.classList.add("visible");
            avisarCambio();
        };
    }

    // ------------------------------------------------------------------ arranque
    function iniciar() {
        const b = document.getElementById("btnCuenta");
        if (b) b.onclick = () => abrir("entrar");
        pintarBoton();
        if (H && typeof H.alCambiar === "function") H.alCambiar(programarSubida);
        if (token) cargarCuenta();
    }
    if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", iniciar);
    else iniciar();

    window.AlicorpCuenta = {
        abrir: abrir,
        cerrar: cerrar,
        headers: headers,
        cliente: function () { return cliente; },
        haySesion: function () { return !!cliente; },
        refrescar: cargarCuenta,
        alCambiar: function (fn) { if (typeof fn === "function") oyentes.push(fn); },
        etiquetaMetodo: function (c) { return METODOS[c] || c || ""; },
        etiquetaPago: function (c) { return ESTADOS_PAGO[c] || ""; },
    };
})();
