-- SC-009 / FR-014a: coherencia del stock tras una prueba de carga. Devuelve UNA FILA por producto que incumpla
-- alguna comprobacion; ninguna fila = pasa.
--
--   psql -v ON_ERROR_STOP=1 -f load-test/verify-stock.sql
--
-- Comprobaciones:
--   negative       la cantidad es negativa (el CHECK de la tabla ya lo impide; se repite por defensa);
--   sum_mismatch   la cantidad difiere de la suma de los movimientos del producto;
--   oversold       las unidades vendidas y reservadas (movimientos ORDER menos RELEASE) superan el stock
--                  inicial (movimientos RESTOCK, CORRECTION y LOSS, de administrador).
WITH movement_totals AS (
    SELECT product_id,
           coalesce(sum(delta), 0)                                                         AS total_delta,
           coalesce(sum(delta) FILTER (WHERE reason IN ('RESTOCK', 'CORRECTION', 'LOSS')), 0) AS admin_delta,
           coalesce(-sum(delta) FILTER (WHERE reason IN ('ORDER', 'RELEASE')), 0)          AS consumed
    FROM stock_movements
    GROUP BY product_id
)
SELECT s.product_id,
       s.quantity,
       m.total_delta,
       m.admin_delta,
       m.consumed,
       CASE
           WHEN s.quantity < 0 THEN 'negative'
           WHEN s.quantity <> coalesce(m.total_delta, 0) THEN 'sum_mismatch'
           ELSE 'oversold'
       END AS problem
FROM stock_levels s
LEFT JOIN movement_totals m ON m.product_id = s.product_id
WHERE s.quantity < 0
   OR s.quantity <> coalesce(m.total_delta, 0)
   OR coalesce(m.consumed, 0) > coalesce(m.admin_delta, 0)
ORDER BY s.product_id;
