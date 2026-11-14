-- Feature 021: instante de pago por rango para los informes de ventas y más vendidos (research R10).
CREATE INDEX order_status_changes_paid_at_idx ON order_status_changes (changed_at) WHERE status = 'PAID';
