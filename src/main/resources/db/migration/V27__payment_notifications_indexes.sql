-- H28: index payment_notifications retention window (received_at) and foreign key (payment_attempt_id) without table locks.
CREATE INDEX CONCURRENTLY IF NOT EXISTS payment_notifications_received_at_idx
    ON payment_notifications (received_at);

CREATE INDEX CONCURRENTLY IF NOT EXISTS payment_notifications_attempt_idx
    ON payment_notifications (payment_attempt_id)
    WHERE payment_attempt_id IS NOT NULL;
