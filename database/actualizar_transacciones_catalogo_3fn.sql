-- =============================================================================
-- ACTUALIZACIÓN IN-PLACE DE public.transacciones_alicorp CON EL CATÁLOGO REAL
-- Motor: Supabase PostgreSQL 17 (Esquema 3FN)
-- =============================================================================
-- Esquema verificado en Supabase:
--   * public.productos (7,303 filas):
--       PK: id_producto (integer)
--       FK: id_categoria -> public.categorias_producto(id_categoria)
--       Atributos: sku_codigo, nombre_producto, marca, presentacion, precio_base NUMERIC(10,2)
--   * public.transacciones_alicorp (100,000 filas):
--       PK: id_transaccion (bigint)
--       FK: id_producto -> public.productos(id_producto)
--       FK: id_tienda   -> public.tiendas(id_tienda)
--       Columnas conservadas: id_transaccion, fecha_operacion, id_tienda,
--                             stock_actual, temperatura_zona, cantidad_vendida
--       Columnas actualizadas: id_producto, precio_unitario, ventas_totales
--       (En 3FN, nombre_producto, marca, presentacion y nombre_categoria
--        se resuelven por JOIN con productos y categorias_producto).
--
-- Garantías:
--   1. NO inserta ni elimina filas (mantiene exactamente 100,000 filas).
--   2. 100% de cobertura del catálogo: cada producto aparece 13 o 14 veces
--      distribuido aleatoriamente sobre todas las fechas y tiendas.
--   3. Recalcula ventas_totales = ROUND((cantidad_vendida * precio_unitario)::numeric, 2).
--   4. Ejecuta en lotes de 15,000 filas por PK para evitar timeouts en Supabase.
-- =============================================================================

SET statement_timeout = '300s';

DO $$
DECLARE
    v_total_productos INTEGER;
    v_total_tx        BIGINT;
    v_batch_size      INTEGER := 15000;
    v_min_rn          BIGINT  := 1;
    v_max_rn          BIGINT;
    v_updated_batch   BIGINT;
    v_updated_total   BIGINT  := 0;
BEGIN
    SELECT COUNT(*) INTO v_total_productos FROM public.productos;
    SELECT COUNT(*) INTO v_total_tx        FROM public.transacciones_alicorp;

    IF v_total_productos = 0 THEN
        RAISE EXCEPTION 'La tabla public.productos está vacía. Operación abortada.';
    END IF;

    IF v_total_tx = 0 THEN
        RAISE EXCEPTION 'La tabla public.transacciones_alicorp está vacía. Operación abortada.';
    END IF;

    IF v_total_tx < v_total_productos THEN
        RAISE EXCEPTION 'Hay menos transacciones (%) que productos (%). No se puede garantizar 100%% de cobertura sin insertar filas.',
            v_total_tx, v_total_productos;
    END IF;

    RAISE NOTICE 'Iniciando actualización in-place: % transacciones -> % productos...', v_total_tx, v_total_productos;

    -- 1. Construir mapa temporal 100% determinista en cobertura y aleatorio en distribución
    DROP TABLE IF EXISTS pg_temp.tmp_tx_catalogo_map;

    CREATE TEMP TABLE pg_temp.tmp_tx_catalogo_map AS
    WITH prod_num AS (
        SELECT
            p.id_producto,
            p.precio_base,
            ROW_NUMBER() OVER (ORDER BY p.id_producto) AS rn_prod
        FROM public.productos p
    ),
    tx_rand AS (
        SELECT
            t.id_transaccion,
            ROW_NUMBER() OVER (ORDER BY random()) AS rn_tx
        FROM public.transacciones_alicorp t
    )
    SELECT
        tx.rn_tx,
        tx.id_transaccion,
        pr.id_producto,
        pr.precio_base
    FROM tx_rand tx
    INNER JOIN prod_num pr
        ON pr.rn_prod = ((tx.rn_tx - 1) % v_total_productos) + 1;

    CREATE UNIQUE INDEX idx_tmp_tx_map_rn ON pg_temp.tmp_tx_catalogo_map (rn_tx);
    CREATE UNIQUE INDEX idx_tmp_tx_map_id ON pg_temp.tmp_tx_catalogo_map (id_transaccion);

    -- 2. Actualizar transacciones_alicorp por lotes de 15,000 filas (sin INSERT ni DELETE)
    WHILE v_min_rn <= v_total_tx LOOP
        v_max_rn := LEAST(v_min_rn + v_batch_size - 1, v_total_tx);

        UPDATE public.transacciones_alicorp t
        SET
            id_producto     = m.id_producto,
            precio_unitario = m.precio_base,
            ventas_totales  = ROUND((t.cantidad_vendida * m.precio_base)::numeric, 2)
        FROM pg_temp.tmp_tx_catalogo_map m
        WHERE t.id_transaccion = m.id_transaccion
          AND m.rn_tx BETWEEN v_min_rn AND v_max_rn;

        GET DIAGNOSTICS v_updated_batch = ROW_COUNT;
        v_updated_total := v_updated_total + v_updated_batch;

        RAISE NOTICE 'Lote % - % procesado (% filas actualizadas | acumulado: %)',
            v_min_rn, v_max_rn, v_updated_batch, v_updated_total;

        v_min_rn := v_max_rn + 1;
    END LOOP;

    DROP TABLE IF EXISTS pg_temp.tmp_tx_catalogo_map;

    RAISE NOTICE 'Actualización finalizada con éxito: % filas actualizadas en public.transacciones_alicorp.', v_updated_total;
END $$;

-- Actualizar estadísticas del planificador PostgreSQL para mantener consultas rápidas
ANALYZE public.transacciones_alicorp;


-- =============================================================================
-- CONSULTAS DE VERIFICACIÓN OBLIGATORIA (ejecutar después del bloque anterior)
-- =============================================================================

-- (a) Validar que el total de filas en transacciones_alicorp sigue siendo exactamente el mismo (100,000)
SELECT
    COUNT(*) AS total_transacciones,
    MIN(id_transaccion) AS primer_id,
    MAX(id_transaccion) AS ultimo_id,
    MIN(fecha_operacion) AS fecha_minima,
    MAX(fecha_operacion) AS fecha_maxima,
    COUNT(*) FILTER (WHERE ventas_totales <> ROUND((cantidad_vendida * precio_unitario)::numeric, 2)) AS filas_descuadradas
FROM public.transacciones_alicorp;

-- (b) Validar 100% de cobertura del catálogo: productos distintos en transacciones = total en productos y 0 productos sin ventas
SELECT
    (SELECT COUNT(*) FROM public.productos) AS total_productos_catalogo,
    (SELECT COUNT(DISTINCT id_producto) FROM public.transacciones_alicorp) AS productos_distintos_en_tx,
    (
        SELECT COUNT(*)
        FROM public.productos p
        LEFT JOIN public.transacciones_alicorp t ON t.id_producto = p.id_producto
        WHERE t.id_producto IS NULL
    ) AS productos_sin_ventas;

-- (c) Muestra de 10 filas actualizadas verificando nombre, categoría, precio_unitario, cantidad y total matemático
SELECT
    t.id_transaccion,
    t.fecha_operacion,
    p.sku_codigo,
    p.nombre_producto AS nombre,
    p.marca,
    c.nombre_categoria AS categoria,
    t.precio_unitario,
    p.precio_base AS precio_catalogo,
    t.cantidad_vendida AS cantidad,
    t.ventas_totales AS total,
    ROUND((t.cantidad_vendida * t.precio_unitario)::numeric, 2) AS total_esperado,
    (t.ventas_totales = ROUND((t.cantidad_vendida * t.precio_unitario)::numeric, 2)) AS calculo_ok
FROM public.transacciones_alicorp t
INNER JOIN public.productos p ON p.id_producto = t.id_producto
INNER JOIN public.categorias_producto c ON c.id_categoria = p.id_categoria
ORDER BY t.id_transaccion
LIMIT 10;
