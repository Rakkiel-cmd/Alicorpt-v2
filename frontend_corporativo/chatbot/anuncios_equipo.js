/* Bloque «Anuncios para el Equipo Analista» (Administración → Gestión de Equipo). Solo lo ven y escriben los Super Admin.
   Los analistas reciben cada anuncio como notificación en su asistente y lo leen en el chat. */
(function () {
    'use strict';
    if (window.__achAnuncios) return; window.__achAnuncios = true;

    const $ = (id) => document.getElementById(id);
    const esc = (s) => String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

    function usuario() {
        try { if (typeof sesionUsuario !== 'undefined' && sesionUsuario.usuario) return sesionUsuario.usuario; } catch (e) { /* aún no definido */ }
        try { const g = sessionStorage.getItem('usuario_activo') || localStorage.getItem('usuario_activo'); if (g) return (JSON.parse(g) || {}).usuario || ''; } catch (e) { /* sin sesión */ }
        return '';
    }
    function esSuper() { try { return typeof esSuperAdminActivo !== 'undefined' && esSuperAdminActivo === true; } catch (e) { return false; } }

    function estado(msg, ok) {
        const st = $('statusAnuncios'); if (!st) return;
        st.style.color = ok ? '#10b981' : '#ef4444'; st.style.fontWeight = '600'; st.textContent = msg || '';
        if (msg) setTimeout(() => { if (st.textContent === msg) st.textContent = ''; }, 6000);
    }

    const BADGE = {
        urgente: '<span style="color:#ef4444;font-weight:700;">🔴 Urgente</span>',
        importante: '<span style="color:#f59e0b;font-weight:700;">🟠 Importante</span>',
        normal: '<span style="color:var(--text-muted);font-weight:600;">Normal</span>'
    };

    let reintentos = 0;
    async function cargar() {
        const tbody = $('tablaAnunciosBody'); const bloque = $('bloqueAnunciosEquipo');
        if (!tbody || !bloque) return;
        if (!esSuper()) { if (reintentos++ < 8) setTimeout(cargar, 1500); return; }   // el perfil del usuario carga de forma asíncrona
        reintentos = 0;
        try {
            const r = await fetch('/api/superadmin/anuncios?usuario=' + encodeURIComponent(usuario()));
            const d = await r.json();
            if (!r.ok || !d.success) { tbody.innerHTML = '<tr><td colspan="5">' + esc(d.message || 'No se pudo consultar.') + '</td></tr>'; return; }
            const lista = d.anuncios || [], total = d.total_analistas || 0;
            tbody.innerHTML = lista.length ? lista.map((a) => {
                const fecha = a.creado_en ? new Date(a.creado_en).toLocaleString('es-PE') : '—';
                const cad = a.vigente ? (a.dias_vigencia > 0 ? a.dias_vigencia + ' d de vigencia' : 'Sin caducidad') : 'Caducado';
                const corto = String(a.mensaje || '').length > 140 ? String(a.mensaje).slice(0, 140) + '…' : (a.mensaje || '');
                return '<tr><td style="white-space:nowrap;">' + esc(fecha) + '<br><span style="font-size:11px;color:var(--text-muted);">por ' + esc(a.autor) + '</span></td>'
                    + '<td><b>' + esc(a.titulo) + '</b><br><span style="font-size:12.5px;color:var(--text-muted);" title="' + esc(a.mensaje) + '">' + esc(corto) + '</span></td>'
                    + '<td>' + (BADGE[a.prioridad] || BADGE.normal) + '<br><span style="font-size:11px;color:var(--text-muted);">' + esc(cad) + '</span></td>'
                    + '<td><b>' + esc(a.lecturas) + '</b> de ' + esc(total) + ' analistas</td>'
                    + '<td><button type="button" class="btn-timer-historial" data-anun-retirar="' + esc(a.id) + '" style="color:#ef4444;border-color:rgba(239,68,68,0.4);">Retirar</button></td></tr>';
            }).join('') : '<tr><td colspan="5">Aún no hay anuncios publicados.</td></tr>';
        } catch (e) { tbody.innerHTML = '<tr><td colspan="5">Error de conexión.</td></tr>'; }
    }

    async function publicar() {
        const titulo = ($('anunTitulo').value || '').trim(), mensaje = ($('anunMensaje').value || '').trim();
        if (titulo.length < 3) { estado('Escribe un título de al menos 3 caracteres.', false); $('anunTitulo').focus(); return; }
        if (mensaje.length < 5) { estado('Escribe el mensaje del anuncio.', false); $('anunMensaje').focus(); return; }
        const btn = $('btnAnunPublicar'); btn.disabled = true;
        try {
            const r = await fetch('/api/superadmin/anuncios', { method: 'POST', headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ usuario: usuario(), titulo, mensaje, prioridad: $('anunPrioridad').value, dias: $('anunDias').value }) });
            const d = await r.json();
            if (r.ok && d.success) {
                estado(d.message || 'Anuncio publicado.', true);
                $('anunTitulo').value = ''; $('anunMensaje').value = ''; $('anunPrioridad').value = 'normal'; actualizarContador();
                cargar();
            } else estado(d.message || 'No se pudo publicar.', false);
        } catch (e) { estado('Error de conexión.', false); }
        btn.disabled = false;
    }

    async function retirar(id) {
        if (!confirm('¿Retirar este anuncio? Los analistas dejarán de verlo.')) return;
        try {
            const r = await fetch('/api/superadmin/anuncios/retirar', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ usuario: usuario(), id: Number(id) }) });
            const d = await r.json();
            estado(d.message || (r.ok ? 'Anuncio retirado.' : 'No se pudo retirar.'), r.ok && d.success);
            cargar();
        } catch (e) { estado('Error de conexión.', false); }
    }

    function actualizarContador() {
        const m = $('anunMensaje'), c = $('anunContador'); if (m && c) c.textContent = (m.value || '').length + ' / 1500';
    }

    function iniciar() {
        const bloque = $('bloqueAnunciosEquipo'); if (!bloque) return;
        $('btnAnunPublicar').addEventListener('click', publicar);
        $('btnAnunRecargar').addEventListener('click', cargar);
        $('anunMensaje').addEventListener('input', actualizarContador);
        bloque.addEventListener('click', (e) => { const b = e.target.closest('[data-anun-retirar]'); if (b) retirar(b.dataset.anunRetirar); });
        // Se carga al abrir la pestaña (y se refresca cada minuto mientras está abierta)
        const vista = $('vista-administracion');
        if (vista) {
            const alCambiar = () => { if (vista.classList.contains('active')) cargar(); };
            new MutationObserver(alCambiar).observe(vista, { attributes: true, attributeFilter: ['class'] });
            setInterval(() => { if (vista.classList.contains('active')) cargar(); }, 60000);
            alCambiar();
        }
    }
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', iniciar); else iniciar();
})();
