/* Seguridad y Llaves: «Solicitudes de Degradación Pendientes» (junto a las de la llave) y bloque para solicitar la degradación de un Super Admin.
   Doble aprobación: solicita un Super Admin y aprueba OTRO distinto con su contraseña; el afectado no participa (mínimo 3 Super Admin). */
(function () {
    'use strict';
    if (window.__achDegradacion) return; window.__achDegradacion = true;

    const $ = (id) => document.getElementById(id);
    const esc = (s) => String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
    let pendienteAprobar = null;

    function usuario() {
        try { if (typeof sesionUsuario !== 'undefined' && sesionUsuario.usuario) return sesionUsuario.usuario; } catch (e) { /* aún no definido */ }
        try { const g = sessionStorage.getItem('usuario_activo') || localStorage.getItem('usuario_activo'); if (g) return (JSON.parse(g) || {}).usuario || ''; } catch (e) { /* sin sesión */ }
        return '';
    }
    function esSuper() { try { return typeof esSuperAdminActivo !== 'undefined' && esSuperAdminActivo === true; } catch (e) { return false; } }

    function mensaje(id, texto, ok) {
        const el = $(id); if (!el) return;
        el.style.color = ok ? '#10b981' : '#ef4444'; el.style.fontWeight = '600'; el.textContent = texto || '';
        if (texto) setTimeout(() => { if (el.textContent === texto) el.textContent = ''; }, 7000);
    }

    async function llamar(url, cuerpo) {
        const r = await fetch(url, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(Object.assign({ usuario: usuario() }, cuerpo)) });
        let d = {}; try { d = await r.json(); } catch (e) { d = {}; }
        return { ok: r.ok && d.success, mensaje: d.message || '' };
    }

    let reintentos = 0;
    function esperarPerfil(fn) { if (reintentos++ < 8) setTimeout(fn, 1500); }
    async function cargarObjetivos() {
        const sel = $('selDegradarObjetivo'); if (!sel) return;
        if (!esSuper()) { esperarPerfil(cargarObjetivos); return; }
        try {
            const r = await fetch('/api/superadmin/usuarios?usuario=' + encodeURIComponent(usuario())); const d = await r.json();
            const yo = String(usuario()).toLowerCase();
            const supers = (d.usuarios || []).filter((u) => String(u.rol || u.codigo_rol).toLowerCase() === 'superadmin' && String(u.usuario).toLowerCase() !== yo);
            sel.innerHTML = supers.length
                ? '<option value="">Selecciona un Super Admin…</option>' + supers.map((u) => '<option value="' + esc(u.usuario) + '">' + esc(u.nombre_completo || u.usuario) + ' (@' + esc(u.usuario) + ')</option>').join('')
                : '<option value="">No hay otros Super Admin</option>';
        } catch (e) { sel.innerHTML = '<option value="">No se pudo cargar</option>'; }
    }

    async function cargarSolicitudes() {
        const tbody = $('tablaDegradacionBody'); if (!tbody) return;
        if (!esSuper()) { esperarPerfil(cargarSolicitudes); return; }
        try {
            const r = await fetch('/api/superadmin/degradacion/solicitudes?usuario=' + encodeURIComponent(usuario())); const d = await r.json();
            if (!r.ok || !d.success) { tbody.innerHTML = '<tr><td colspan="5">' + esc(d.message || 'No se pudo consultar.') + '</td></tr>'; return; }
            const yo = String(usuario()).toLowerCase();
            const lista = d.solicitudes || [];
            tbody.innerHTML = lista.length ? lista.map((x) => {
                const propia = String(x.solicitado_por).toLowerCase() === yo;
                const afectado = String(x.objetivo).toLowerCase() === yo;   // el afectado no participa en la decisión
                const fecha = x.creado_en ? new Date(x.creado_en).toLocaleString('es-PE') : '—';
                const badge = { pendiente: '<span style="color:#f59e0b;font-weight:700;">⏳ Pendiente</span>', aprobado: '<span style="color:#10b981;font-weight:700;">✅ Aprobada</span>',
                    rechazado: '<span style="color:#ef4444;font-weight:700;">❌ Rechazada</span>', expirado: '<span style="color:var(--text-muted);font-weight:700;">⌛ Expirada</span>' }[x.estado] || esc(x.estado);
                let accion = '';
                if (x.estado === 'pendiente' && afectado) {
                    accion = '<span style="color:#f59e0b;font-size:12.5px;font-weight:600;">⏳ Tu rol está en revisión (no participas en la decisión)</span>';
                } else if (x.estado === 'pendiente') {
                    accion = (propia ? '<span style="color:#f59e0b;font-size:12.5px;font-weight:600;">⏳ Esperando a otro Super Admin</span> '
                            : '<button class="btn-timer-historial" data-deg-action="aprobar" data-id="' + esc(x.id) + '" data-obj="' + esc(x.objetivo) + '" style="color:#10b981;border-color:rgba(16,185,129,0.4);">Aprobar</button> ')
                        + '<button class="btn-timer-historial" data-deg-action="rechazar" data-id="' + esc(x.id) + '" style="color:#ef4444;border-color:rgba(239,68,68,0.4);">' + (propia ? 'Cancelar' : 'Rechazar') + '</button>';
                } else if (x.estado === 'aprobado') accion = '<span style="color:#10b981;font-size:12px;">Aprobada por @' + esc(x.aprobado_por || 'otro Super Admin') + '</span>';
                else if (x.estado === 'rechazado') accion = '<span style="color:#ef4444;font-size:12px;">Rechazada' + (x.aprobado_por ? ' por @' + esc(x.aprobado_por) : '') + '</span>';
                else accion = '<span style="color:var(--text-muted);font-size:12px;">Venció a las 24 h</span>';
                const motivo = x.motivo ? '<br><span style="font-size:11.5px;color:var(--text-muted);">Motivo: ' + esc(x.motivo) + '</span>' : '';
                return '<tr><td>@' + esc(x.objetivo) + '<br><span style="font-size:11.5px;color:var(--text-muted);">' + esc(x.objetivo_nombre) + '</span></td><td>@' + esc(x.solicitado_por) + motivo
                    + '</td><td>' + esc(fecha) + '</td><td>' + badge + '</td><td>' + accion + '</td></tr>';
            }).join('') : '<tr><td colspan="5">No hay solicitudes de degradación.</td></tr>';
        } catch (e) { tbody.innerHTML = '<tr><td colspan="5">Error de conexión.</td></tr>'; }
    }

    async function solicitar() {
        const objetivo = $('selDegradarObjetivo').value, pass = $('txtDegradarPass').value, motivo = ($('txtDegradarMotivo').value || '').trim();
        if (!objetivo) { mensaje('statusDegradacionForm', 'Selecciona al Super Admin que quieres degradar.', false); return; }
        if (!pass) { mensaje('statusDegradacionForm', 'Ingresa tu contraseña para confirmar.', false); $('txtDegradarPass').focus(); return; }
        if (!confirm('¿Solicitar bajar a @' + objetivo + ' a Analista? No cambiará nada hasta que otro Super Admin lo apruebe.')) return;
        const btn = $('btnSolicitarDegradacion'); btn.disabled = true;
        try {
            const r = await llamar('/api/superadmin/degradacion/solicitar', { objetivo, motivo, password: pass });
            mensaje('statusDegradacionForm', r.mensaje || (r.ok ? 'Solicitud creada.' : 'No se pudo crear la solicitud.'), r.ok);
            if (r.ok) { $('txtDegradarPass').value = ''; $('txtDegradarMotivo').value = ''; $('selDegradarObjetivo').value = ''; cargarSolicitudes(); }
        } catch (e) { mensaje('statusDegradacionForm', 'Error de conexión.', false); }
        btn.disabled = false;
    }

    async function rechazar(id) {
        if (!confirm('¿Rechazar / cancelar esta solicitud de degradación?')) return;
        try {
            const r = await llamar('/api/superadmin/degradacion/rechazar', { id: Number(id) });
            mensaje('statusDegradacion', r.mensaje, r.ok); cargarSolicitudes();
        } catch (e) { mensaje('statusDegradacion', 'Error de conexión.', false); }
    }

    function abrirModal(id, objetivo) {
        pendienteAprobar = id;
        $('textoAprobarDegradacion').textContent = 'Vas a bajar a @' + objetivo + ' a Analista. Confirma con tu contraseña de SuperAdmin.';
        $('passwordAprobarDegradacion').value = ''; $('statusModalAprobarDegradacion').textContent = '';
        $('modalAprobarDegradacion').classList.add('open'); setTimeout(() => $('passwordAprobarDegradacion').focus(), 50);
    }
    const cerrarModal = () => { pendienteAprobar = null; $('modalAprobarDegradacion').classList.remove('open'); };

    async function confirmarAprobacion() {
        const pass = $('passwordAprobarDegradacion').value;
        if (!pass) { mensaje('statusModalAprobarDegradacion', 'Ingresa tu contraseña.', false); return; }
        try {
            const r = await llamar('/api/superadmin/degradacion/aprobar', { id: pendienteAprobar, password: pass });
            if (r.ok) { cerrarModal(); mensaje('statusDegradacion', r.mensaje, true); cargarSolicitudes(); if (typeof cargarAdministracion === 'function') { try { cargarAdministracion(); } catch (e) { /* vista no activa */ } } }
            else mensaje('statusModalAprobarDegradacion', r.mensaje || 'No se pudo aprobar.', false);
        } catch (e) { mensaje('statusModalAprobarDegradacion', 'Error de conexión.', false); }
    }

    function iniciar() {
        if (!$('bloqueDegradacion')) return;
        $('btnSolicitarDegradacion').addEventListener('click', solicitar);
        $('btnRecargarDegradacion').addEventListener('click', () => { cargarSolicitudes(); cargarObjetivos(); });
        $('btnCancelarAprobarDegradacion').addEventListener('click', cerrarModal);
        $('btnConfirmarAprobarDegradacion').addEventListener('click', confirmarAprobacion);
        $('tablaDegradacion').addEventListener('click', (e) => {
            const b = e.target.closest('[data-deg-action]'); if (!b) return;
            if (b.dataset.degAction === 'aprobar') abrirModal(Number(b.dataset.id), b.dataset.obj); else rechazar(b.dataset.id);
        });
        const vista = $('vista-seguridad');
        if (vista) {
            const alCambiar = () => { if (vista.classList.contains('active')) { cargarSolicitudes(); cargarObjetivos(); } };
            new MutationObserver(alCambiar).observe(vista, { attributes: true, attributeFilter: ['class'] });
            setInterval(() => { if (vista.classList.contains('active')) cargarSolicitudes(); }, 15000);   // como las solicitudes de llave
            alCambiar();
        }
    }
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', iniciar); else iniciar();
})();
