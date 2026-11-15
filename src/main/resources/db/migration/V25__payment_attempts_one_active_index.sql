-- H09: enforce a single active (REQUESTED or PENDING) attempt per order and index stale REQUESTED recovery without table locks.
CREATE INDEX CONCURRENTLY IF NOT EXISTS payment_attempts_requested_idx
    ON payment_attempts (attempted_at)
    WHERE result = 'REQUESTED';

CREATE UNIQUE INDEX CONCURRENTLY IF NOT EXISTS payment_attempts_one_pending_uk_new
    ON payment_attempts (order_id)
    WHERE result IN ('REQUESTED', 'PENDING');

DROP INDEX CONCURRENTLY IF EXISTS payment_attempts_one_pending_uk;

ALTER INDEX payment_attempts_one_pending_uk_new
    RENAME TO payment_attempts_one_pending_uk;
