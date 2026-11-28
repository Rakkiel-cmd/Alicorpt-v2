# Chatbots Alicorp (no son agentes: responden y consultan, no ejecutan acciones)

| Chatbot | Dónde aparece | Quién | Diseño |
|---|---|---|---|
| Cliente | `tienda.html` | Público | Colorido (rojo→naranja), botón "¿Te ayudo?" |
| Analista | `dashboard.html` | Rol analista | Limpio, sigue modo claro/oscuro del dashboard |
| Administrador | `dashboard.html` | Superadmin activo | "Centro de mando" oscuro/cian |

## Cómo funciona
1. **Motor por reglas (siempre activo, gratis):** `MotorIntenciones` normaliza el texto y detecta la intención; los servicios consultan la base y responden con texto + botones (chips, enlaces, acciones).
2. **IA gratuita opcional (apagada por defecto):** `AsistenteIAOpcional` solo se usa si el motor no entiende. Se activa con `CHATBOT_IA_API_KEY` en `.env` (ver `.env.example`). Límite por usuario/día, caché, pausa de 60 s si el servicio falla; si falla, todo sigue con reglas.

## Backend (`modulos/chatbot_asistente/`)
- `ChatbotController` — `POST /api/chatbot/{cliente|contexto|analista|admin}`, `GET /api/chatbot/analista/pulso`
- `ChatbotClienteService`, `ChatbotAnalistaService`, `ChatbotAdminService`, `ExplicadorDashboard`, `RespuestaChat`

## Frontend (`frontend_corporativo/chatbot/`)
- `chatbot_base.js` (motor de interfaz + voz), `chatbot_cliente.js`, `chatbot_dashboard.js` (elige analista/admin por rol, avisos emergentes), `chatbot.css` (3 temas)

## Detalles útiles
- Voz (cliente): 🔊 junto a cada respuesta lee solo esa; el 🔊 de la cabecera lee todas las nuevas; ⏹ detiene. Usa la voz del navegador (Web Speech API).
- Analista: aviso emergente cada 3/5/10 min (botón de reloj; 0 = apagado) que se desvanece a los 8 s; aviso inmediato si entra un ticket nuevo; 🔔 activa avisos de escritorio cuando la pestaña está en segundo plano.
- "Explícame esta pantalla": el navegador envía las cifras visibles (`.metric-card`, `.hero-banner`); el servidor solo las interpreta, no inventa valores.
- El historial de "resueltos por analista" cuenta desde que existe `HISTORIAL_ATENCION`.
- El chatbot de admin nunca muestra claves, vectores biométricos ni contraseñas.
- Quejas/sugerencias: enlazan a `/contacto_soporte/contacto.html?tipo=queja|sugerencia|duda` (el formulario prellena el asunto).


---
## Versión 2 — guía del dashboard, anuncios, chat con superadmin y degradación con doble aprobación

### Chatbots de analista y superadmin
- **Guía del dashboard** (`GuiaDashboard`, `AyudaDashboard`, `ExplicadorDashboard`): una ficha por pestaña (para qué sirve, qué mirar, cómo leerla, siguiente paso) compartida por ambos chatbots. «Explícame esta pantalla» lee las **cifras, gráficos y tablas** visibles y las interpreta (R², MSE, silueta, dispersión, ticket promedio…). Nunca inventa valores.
- **Recorrido guiado** («Guíame por el dashboard»): botones Siguiente/Anterior que cambian de pestaña solos.
- **Entiende mejor**: sinónimos, errores de tipeo («prediccon»), seguimientos («más detalle», «un ejemplo») y navegación («llévame a segmentación»).
- **IA gratuita opcional** (`CHATBOT_IA_API_KEY` en `.env`): explica con los datos de la pantalla como contexto y responde preguntas libres; reglas como respaldo.

### Anuncios para el equipo analista
- Bloque **Anuncios para el Equipo Analista** en *Administración y Gestión de Equipo* (solo superadmin): título, prioridad (normal/importante/urgente), vigencia y mensaje; lista con «leído por X de Y» y botón Retirar.
- Cada analista recibe un aviso emergente + insignia en su asistente; «Ver anuncios» los lee y los marca como leídos.
- Tablas: `ANUNCIOS_PERSONAL`, `ANUNCIOS_LECTURAS`. Auditoría: `ANUNCIO_PUBLICADO`, `ANUNCIO_RETIRADO`.

### Chat analista ↔ superadmin (dentro del chatbot)
- Analista: botón «Hablar con un superadmin» (muestra si hay alguno en línea). Superadmin: «Mensajes de analistas» abre la conversación con cada analista; ambos reciben aviso emergente y la conversación queda guardada (`MENSAJES_INTERNOS`). Sincroniza por consulta periódica (sin WebSockets).

### Degradar a un Super Admin con doble aprobación
- Igual que la llave: un superadmin **solicita** (bloque «Degradar Rol de Super Admin» en *Seguridad*) y **otro distinto aprueba o rechaza** con su contraseña en «Solicitudes de Degradación Pendientes» (debajo de las de la llave).
- El botón «Degradar» del directorio ahora solo crea la solicitud. Reglas: **dos superadmin confirman y el degradado es un tercero** (ni quien solicita ni quien aprueba/rechaza puede ser el afectado), por lo que se necesitan al menos 3 superadmin activos; la solicitud caduca a las 24 h.
- Tabla `SOLICITUDES_DEGRADACION`. Auditoría: `SOLICITUD_DEGRADACION`, `DEGRADACION_ROL`, `RECHAZO_DEGRADACION`.

### Archivos nuevos
`chatbot_asistente/`: `GuiaDashboard`, `AyudaDashboard`, `ContextoPantalla`, `Num`, `Tiempo`, `EsquemaComunicacion`, `UsuarioChat`, `AnunciosService`, `DegradacionService`, `SoporteInternoService`, `EquipoComunicacionController`.
`frontend_corporativo/chatbot/`: `anuncios_equipo.js`, `degradacion_roles.js`.

---
## Versión 2.1 — flujo de navegación y chat desde el directorio
- **Navegación en los tres chatbots**: menú principal por categorías (con submenús), barra con **🏠 Menú**, **← Atrás**, migas de pan («Menú › Mis tickets › …») y **↺ Limpiar**. Cada paso se apila, así que se puede retroceder cuantas veces se quiera; una respuesta sin botones conserva el submenú actual. Los menús se definen en `chatbot_cliente.js` y `chatbot_dashboard.js` (propiedad `menu`).
- **Directorio de colaboradores** (Administración y Gestión de Equipo → «Acciones ▾»): nueva opción **💬 Enviar mensaje (chat)** en cada analista activo. Abre el Centro de mando directamente en la conversación con esa persona (`GET /api/chatbot/hilo/resolver`). No aparece para superadmin ni para cuentas suspendidas.
- Cliente: «Tengo una duda» también lleva al formulario de Contacto.
