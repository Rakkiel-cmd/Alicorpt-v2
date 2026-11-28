/* Chatbots del dashboard (después del login): decide por rol cuál mostrar.
   - Analista   → asistente de tickets, avisos emergentes, anuncios del superadmin, chat con un superadmin y guía del dashboard.
   - Superadmin → centro de mando: resúmenes del equipo (solo lectura), aprobaciones pendientes, mensajes de analistas y guía del dashboard. */
(function () {
    'use strict';
    if (window.__achDash) return; window.__achDash = true;

    const leer = (k) => { try { return localStorage.getItem(k); } catch (e) { return null; } };
    const guardar = (k, v) => { try { localStorage.setItem(k, v); } catch (e) { /* sin almacenamiento */ } };
    const json = async (url, opciones) => { const r = await fetch(url, opciones); let d = null; try { d = await r.json(); } catch (e) { d = null; } return { ok: r.ok, datos: d }; };
    const post = (url, cuerpo) => json(url, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(cuerpo) });
    const txt = (n) => (n && n.textContent ? n.textContent.replace(/\s+/g, ' ').trim() : '');

    function usuarioActual() {
        try {
            const g = sessionStorage.getItem('usuario_activo') || localStorage.getItem('usuario_activo');
            if (g) { const p = JSON.parse(g); if (p && p.usuario) return p.usuario; }
        } catch (e) { /* JSON inválido */ }
        const u = leer('ultimo_usuario');
        if (u) return u;
        try { if (typeof sesionUsuario !== 'undefined' && sesionUsuario.usuario) return sesionUsuario.usuario; } catch (e) { /* aún no definido */ }
        return '';
    }

    /** Cambia de pestaña. Admite ancla: «administracion#bloqueAnunciosEquipo» baja hasta ese bloque. */
    function irAVista(valor) {
        const [vista, ancla] = String(valor || '').split('#');
        try {
            if (typeof mostrarVista === 'function') {
                mostrarVista(vista);
                if (ancla) setTimeout(() => { const b = document.getElementById(ancla); if (b) b.scrollIntoView({ behavior: 'smooth', block: 'center' }); }, 600);
                return true;
            }
        } catch (e) { /* ignorar */ }
        return false;
    }

    // ---------------------------------------------------------------- Lectura de la pantalla abierta (cifras, gráficos y tablas)
    function parLabelValor(c) {
        if (c.classList.contains('hero-banner')) return [txt(c.querySelector('span')), txt(c.querySelector('h2'))];   // «Venta Promedio Proyectada» / «S/. 91.40»
        let etiqueta = txt(c.querySelector('h4, h5, .lbl, .label, .titulo')) || txt(c.querySelector('span, small')), valor = txt(c.querySelector('.num, p, h2, strong, b, .valor'));
        if (!etiqueta || !valor || etiqueta === valor) {
            const lineas = (c.innerText || '').split('\n').map((x) => x.trim()).filter(Boolean);
            const conNumero = lineas.find((x) => /\d/.test(x)), sinNumero = lineas.find((x) => !/\d/.test(x) && x.length > 2);
            etiqueta = etiqueta && etiqueta !== valor ? etiqueta : (sinNumero || lineas[0] || '');
            valor = valor && valor !== etiqueta ? valor : (conNumero || lineas[1] || '');
        }
        return [etiqueta, valor];
    }

    function tituloCercano(nodo) {
        let p = nodo.parentElement;
        for (let i = 0; i < 6 && p; i++, p = p.parentElement) {
            const h = p.querySelector('h3, h4, h5');
            if (h && txt(h)) return txt(h).slice(0, 80);
        }
        return 'Gráfico';
    }

    function capturarPantalla() {
        const v = document.querySelector('.vista.active');
        const salida = { vista: '', datos: {}, graficos: [], tablas: [] };
        if (!v) return salida;
        salida.vista = (v.id || '').replace('vista-', '');
        v.querySelectorAll('.metric-card, .hero-banner, .stat, .estrat-kpi, .falla-kpi-box, .kpi-card').forEach((c) => {
            if (Object.keys(salida.datos).length >= 30) return;
            const [e, val] = parLabelValor(c);
            if (e && val && e !== val && e.length < 70 && !(e in salida.datos)) salida.datos[e] = val.slice(0, 60);
        });
        try {
            if (window.Chart && Chart.getChart) {
                v.querySelectorAll('canvas').forEach((cv) => {
                    if (salida.graficos.length >= 6) return;
                    const ch = Chart.getChart(cv);
                    if (!ch || !ch.data || !ch.data.datasets || !ch.data.datasets.length) return;
                    const ds = ch.data.datasets[0], labels = ch.data.labels || [];
                    if (!Array.isArray(ds.data) || !ds.data.length || typeof ds.data[0] !== 'number') return;
                    const serie = ds.data.slice(0, 12).map((n, i) => ({ k: String(labels[i] != null ? labels[i] : 'Punto ' + (i + 1)).slice(0, 40), v: Number(n) })).filter((p) => isFinite(p.v));
                    let titulo = tituloCercano(cv);
                    if (ch.data.datasets.length > 1 && ds.label) titulo += ' (' + String(ds.label).slice(0, 30) + ')';
                    if (serie.length) salida.graficos.push({ titulo, serie });
                });
            }
        } catch (e) { /* Chart.js no disponible */ }
        v.querySelectorAll('table').forEach((t) => {
            if (salida.tablas.length >= 4) return;
            const filas = [...t.querySelectorAll('tbody tr')].filter((tr) => tr.children.length > 1);
            if (!filas.length) return;
            salida.tablas.push({
                titulo: tituloCercano(t),
                columnas: [...t.querySelectorAll('thead th')].map((th) => txt(th).slice(0, 30)).slice(0, 8),
                filas: filas.slice(0, 5).map((tr) => [...tr.children].map((td) => txt(td).slice(0, 36)).slice(0, 8)),
                total: filas.length
            });
        });
        return salida;
    }

    // ---------------------------------------------------------------- Notificaciones emergentes
    let contenedor = null;
    function toast(texto, titulo, alClick, opciones) {
        const o = opciones || {};
        if (!contenedor) { contenedor = document.createElement('div'); contenedor.className = 'ach-toasts ' + (o.tema || 'ach-analista'); document.body.appendChild(contenedor); }
        while (contenedor.children.length >= 3) contenedor.firstChild.remove();
        const t = document.createElement('div'); t.className = 'ach-toast' + (o.urgente ? ' urgente' : ''); t.setAttribute('role', 'status');
        t.innerHTML = '<div class="ach-t-ico">' + AlicorpChat.ICONOS[o.icono || 'ticket'] + '</div><div><b>' + AlicorpChat.esc(titulo || 'Asistente') + '</b><span>' + AlicorpChat.esc(texto) + '</span></div>';
        if (alClick) t.addEventListener('click', () => { alClick(); t.remove(); });
        contenedor.appendChild(t);
        requestAnimationFrame(() => requestAnimationFrame(() => t.classList.add('in')));
        setTimeout(() => { t.classList.add('out'); setTimeout(() => t.remove(), 1300); }, o.ms || 8000);   // se desvanece solo
    }

    function avisoEscritorio(titulo, texto) {
        if (!('Notification' in window) || Notification.permission !== 'granted') return false;
        try { const n = new Notification(titulo, { body: texto, tag: 'alicorp-asistente' }); setTimeout(() => n.close(), 8000); return true; } catch (e) { return false; }
    }

    // ---------------------------------------------------------------- Analista
    function montarAnalista(ctx, usuario) {
        let chat = null, previoPend = null, previoAnuncios = null, previoMsgs = null, ultimoAviso = Date.now();
        let minutos = parseInt(leer('ach_aviso_min') || '5', 10); if (![0, 3, 5, 10].includes(minutos)) minutos = 5;
        const q = (extra) => '?usuario=' + encodeURIComponent(usuario) + (extra || '');

        async function abrirConversacion() {
            let enLinea = false;
            try { const e = await json('/api/chatbot/hilo/estado' + q()); enLinea = !!(e.datos && e.datos.superadmin_en_linea); } catch (err) { /* sin estado */ }
            chat.conversar({
                titulo: 'Chat con Super Admin',
                subtitulo: enLinea ? 'Super Admin en línea' : 'Te responderán al conectarse',
                placeholder: 'Escribe tu mensaje al Super Admin…',
                intro: enLinea ? 'Hay un Super Admin en línea. Escribe tu consulta.' : 'No hay Super Admin conectado ahora; tu mensaje queda guardado y te avisaré cuando respondan.',
                cargar: async (desde) => { const r = await json('/api/chatbot/hilo/mensajes' + q('&desde=' + desde)); return (r.datos && r.datos.mensajes) || []; },
                enviar: async (texto) => (await post('/api/chatbot/hilo/enviar', { usuario, texto })).ok,
                intervaloMs: 6000
            });
        }

        chat = AlicorpChat.crear({
            rol: 'analista', endpoint: '/api/chatbot/analista', titulo: 'Asistente de tickets', subtitulo: 'Estado en tiempo real',
            icono: 'ticket', placeholder: 'Pregunta por tickets o resultados…', voz: false, recordarAbierto: true,
            bienvenida: 'Hola' + (ctx.nombre ? ', ' + String(ctx.nombre).split(' ')[0] : '') + '. Te informo cuántos tickets quedan y cuántos resolviste, te explico cada pantalla del dashboard con tus resultados, te aviso de los anuncios del equipo y puedo conectarte con un Super Admin. Toca una opción o escríbeme.',
            menu: [
                { titulo: '🎫 Mis tickets', items: ['¿Cuántos tickets pendientes hay?', '¿Cuántos he resuelto hoy?', 'Ver tickets más antiguos', { etiqueta: '🎫 Ir a Incidencias', accion: 'vista', valor: 'incidencias' }] },
                { titulo: '📊 Entender el dashboard', items: ['Explícame esta pantalla', 'Guíame por el dashboard', '¿Qué pestañas puedo usar?', '¿Qué es el R²?', '¿Qué es K-Means?', '¿Qué es la desviación estándar?'] },
                { etiqueta: '📢 Ver anuncios del equipo', mensaje: 'Ver anuncios' },
                { etiqueta: '💬 Hablar con un superadmin', accion: 'hilo', valor: '' }
            ],
            cuerpo: (mensaje, estado) => { const p = capturarPantalla(); return { mensaje, usuario, vista: p.vista, contexto: { datos: p.datos, graficos: p.graficos, tablas: p.tablas }, tema: (estado && estado.tema) || '' }; },
            onAccion: (accion, valor) => {
                if (accion === 'vista') return irAVista(valor);
                if (accion === 'hilo') { abrirConversacion(); return true; }
                return false;
            },
            extraCabecera: (herr) => {
                const reloj = document.createElement('button'); reloj.type = 'button'; reloj.className = 'ach-hbtn';
                const campana = document.createElement('button'); campana.type = 'button'; campana.className = 'ach-hbtn'; campana.textContent = '🔔';
                const pintarReloj = () => { reloj.textContent = minutos ? minutos + 'm' : '⏸'; reloj.style.fontSize = '11px'; reloj.style.fontWeight = '800';
                    reloj.title = minutos ? 'Avance cada ' + minutos + ' min (clic para cambiar)' : 'Avisos periódicos desactivados (clic para activar)'; };
                const pintarCampana = () => { const ok = 'Notification' in window && Notification.permission === 'granted';
                    campana.classList.toggle('activo', ok); campana.title = ok ? 'Avisos de escritorio activados' : 'Activar avisos de escritorio cuando la pestaña esté en segundo plano'; };
                reloj.addEventListener('click', () => {
                    const ciclo = [3, 5, 10, 0]; minutos = ciclo[(ciclo.indexOf(minutos) + 1) % ciclo.length];
                    guardar('ach_aviso_min', String(minutos)); ultimoAviso = Date.now(); pintarReloj();
                    toast(minutos ? 'Te avisaré tu avance cada ' + minutos + ' minutos.' : 'Avisos periódicos desactivados.', 'Asistente de tickets');
                });
                campana.addEventListener('click', () => {
                    if (!('Notification' in window)) { toast('Tu navegador no admite avisos de escritorio.', 'Asistente de tickets'); return; }
                    if (Notification.permission === 'granted') { toast('Los avisos de escritorio ya están activados.', 'Asistente de tickets'); return; }
                    Notification.requestPermission().then(pintarCampana);
                });
                pintarReloj(); pintarCampana(); herr.appendChild(reloj); herr.appendChild(campana);
            }
        });

        async function latir() {
            const r = await json('/api/chatbot/analista/pulso' + q()).catch(() => null);
            const d = r && r.ok ? r.datos : null;
            if (!d || d.success === false) return;
            const oculto = document.hidden;
            const avisar = (texto, titulo, alClick, opciones) => {
                ultimoAviso = Date.now();
                if (oculto) avisoEscritorio(titulo, texto); else toast(texto, titulo, alClick, opciones);
            };
            const total = (d.anuncios_no_leidos || 0) + (d.mensajes_no_leidos || 0);
            const abrirAnuncios = () => { chat.abrir(); chat.enviar('Ver anuncios'); };

            // Anuncios del superadmin
            const nuevosAnun = previoAnuncios === null ? d.anuncios_no_leidos : d.anuncios_no_leidos - previoAnuncios;
            if (nuevosAnun > 0) {
                const urgente = d.anuncio_prioridad === 'urgente';
                avisar(nuevosAnun === 1 ? '«' + d.anuncio_titulo + '»' : nuevosAnun + ' anuncios nuevos sin leer.', urgente ? '🔴 Anuncio urgente' : 'Anuncio del equipo', abrirAnuncios,
                    { urgente, ms: urgente ? 14000 : 9000 });
            }
            // Respuestas de un superadmin (si el chat está abierto en conversación, el sondeo ya las muestra)
            const nuevosMsgs = previoMsgs === null ? d.mensajes_no_leidos : d.mensajes_no_leidos - previoMsgs;
            if (nuevosMsgs > 0 && !(chat.estaAbierto() && chat.enConversacion())) {
                avisar('Un Super Admin te respondió en el chat.', 'Mensaje del Super Admin', () => { chat.abrir(); abrirConversacion(); }, { ms: 9000 });
            }
            // Tickets nuevos y avance periódico
            if (nuevosAnun <= 0 && nuevosMsgs <= 0) {
                if (previoPend !== null && d.pendientes > previoPend) {
                    const n = d.pendientes - previoPend;
                    avisar((n === 1 ? 'Entró 1 ticket nuevo.' : 'Entraron ' + n + ' tickets nuevos.') + ' Pendientes: ' + d.pendientes + '.', 'Ticket nuevo', () => chat.abrir());
                } else if (minutos > 0 && Date.now() - ultimoAviso >= minutos * 60000) {
                    avisar(d.texto, 'Tu avance', () => chat.abrir());
                }
            }
            if (total > 0 || (previoPend !== null && d.pendientes > previoPend)) chat.avisar(total);
            previoPend = d.pendientes; previoAnuncios = d.anuncios_no_leidos; previoMsgs = d.mensajes_no_leidos;
        }
        latir(); setInterval(latir, 40000);
    }

    // ---------------------------------------------------------------- Administrador
    function montarAdmin(ctx, usuario) {
        let chat = null, previo = null;
        const q = (extra) => '?usuario=' + encodeURIComponent(usuario) + (extra || '');

        function abrirConversacion(idHilo, nombre) {
            chat.conversar({
                titulo: 'Chat con ' + nombre,
                subtitulo: 'Analista · conversación guardada',
                placeholder: 'Responder a ' + nombre.split(' ')[0] + '…',
                intro: 'Conversación con ' + nombre + '. Tus respuestas le llegan como notificación en su asistente.',
                cargar: async (desde) => { const r = await json('/api/chatbot/hilo/mensajes' + q('&hilo=' + idHilo + '&desde=' + desde)); return (r.datos && r.datos.mensajes) || []; },
                enviar: async (texto) => (await post('/api/chatbot/hilo/enviar', { usuario, texto, hilo: idHilo })).ok,
                intervaloMs: 5000,
                alSalir: () => chat.enviar('Mensajes de analistas')
            });
        }

        // Lo usa el menú «Acciones ▾» del directorio de colaboradores («💬 Enviar mensaje»)
        window.AlicorpAsistente = {
            abrirChatCon: async (usuarioAnalista, nombre) => {
                const r = await json('/api/chatbot/hilo/resolver' + q('&analista=' + encodeURIComponent(usuarioAnalista))).catch(() => null);
                const d = r && r.datos;
                if (!r || !r.ok || !d || !d.success) { toast((d && d.message) || 'No se pudo abrir el chat con ese colaborador.', 'Centro de mando', null, { tema: 'ach-admin', icono: 'radar' }); return; }
                chat.abrir();
                abrirConversacion(d.id_hilo, d.nombre || nombre || usuarioAnalista);
            }
        };

        chat = AlicorpChat.crear({
            rol: 'admin', endpoint: '/api/chatbot/admin', titulo: 'Centro de mando', subtitulo: 'Resumen del equipo',
            icono: 'radar', placeholder: 'Consulta: resumen, latidos, llaves…', voz: false, recordarAbierto: true,
            bienvenida: 'Centro de mando listo. Resumo el día, el último latido y el avance de cada analista, las aprobaciones pendientes (llave y degradaciones), los anuncios y los mensajes de analistas; y te explico cada pantalla del dashboard. Consulto y resumo; las acciones las haces tú en cada pestaña.',
            menu: [
                { titulo: '📋 Resumen y alertas', items: ['Resumen de hoy', 'Alertas pendientes', 'Avance de los analistas', 'Último latido del equipo'] },
                { titulo: '✅ Aprobaciones', items: ['Aprobaciones pendientes', { etiqueta: '🔐 Ir a Seguridad', accion: 'vista', valor: 'seguridad#tablaDegradacion' }] },
                { titulo: '💬 Equipo analista', items: ['Mensajes de analistas', 'Anuncios publicados', { etiqueta: '👥 Ir a Gestión de Equipo', accion: 'vista', valor: 'administracion' }] },
                { titulo: '📊 Entender el dashboard', items: ['Explícame esta pantalla', 'Guíame por el dashboard', '¿Qué pestañas puedo usar?', '¿Qué es el R²?'] }
            ],
            cuerpo: (mensaje, estado) => { const p = capturarPantalla(); return { mensaje, usuario, vista: p.vista, contexto: { datos: p.datos, graficos: p.graficos, tablas: p.tablas }, tema: (estado && estado.tema) || '' }; },
            onAccion: (accion, valor) => {
                if (accion === 'vista') return irAVista(valor);
                if (accion === 'hilo') { const [id, ...resto] = String(valor).split('|'); abrirConversacion(parseInt(id, 10), resto.join('|') || 'analista'); return true; }
                return false;
            }
        });

        async function latir() {
            const r = await json('/api/chatbot/admin/pulso' + q()).catch(() => null);
            const d = r && r.ok ? r.datos : null;
            if (!d || d.success === false) return;
            const apro = (d.degradaciones_pendientes || 0) + (d.llaves_pendientes || 0), msgs = d.mensajes_no_leidos || 0;
            const opc = { tema: 'ach-admin', icono: 'radar', ms: 9000 };
            const mostrar = (texto, titulo, alClick) => { if (document.hidden) avisoEscritorio(titulo, texto); else toast(texto, titulo, alClick, opc); };
            const nuevosMsgs = previo === null ? msgs : msgs - previo.msgs;
            const nuevasApro = previo === null ? apro : apro - previo.apro;
            if (nuevosMsgs > 0 && !(chat.estaAbierto() && chat.enConversacion())) {
                mostrar(nuevosMsgs === 1 ? 'Un analista te escribió.' : msgs + ' mensajes de analistas sin leer.', 'Mensajes de analistas', () => { chat.abrir(); chat.enviar('Mensajes de analistas'); });
            } else if (nuevasApro > 0) {
                mostrar(apro + ' aprobación(es) pendiente(s): llave o degradación de rol.', 'Aprobaciones pendientes', () => { chat.abrir(); chat.enviar('Aprobaciones pendientes'); });
            }
            if (msgs + apro > 0) chat.avisar(msgs + apro);
            previo = { msgs, apro };
        }
        latir(); setInterval(latir, 40000);
    }

    async function iniciar() {
        const usuario = usuarioActual();
        let ctx;
        try {
            const r = await post('/api/chatbot/contexto', { usuario });
            if (!r.ok) return; ctx = r.datos;
        } catch (e) { return; }
        if (!ctx || !ctx.success) return;
        const u = ctx.usuario || usuario;
        if (ctx.rol === 'admin') montarAdmin(ctx, u); else montarAnalista(ctx, u);
    }
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', () => setTimeout(iniciar, 1200));
    else setTimeout(iniciar, 1200);
})();
