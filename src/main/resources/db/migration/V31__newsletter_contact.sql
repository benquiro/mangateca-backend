-- Feature 034 (US9): boletín con doble confirmación. Solo se guarda el SHA-256 de las credenciales. Tras la baja la
-- fila queda sin correo ni credenciales (FR-028a). Feature 034 (US10): formulario de contacto con retención de 24 meses.
CREATE TABLE newsletter_subscriptions (
    id                      UUID         PRIMARY KEY,
    email                   VARCHAR(254) NULL,
    status                  VARCHAR(16)  NOT NULL,
    confirmation_token_hash CHAR(64)     NULL,
    confirmation_expires_at TIMESTAMPTZ  NULL,
    unsubscribe_token_hash  CHAR(64)     NULL,
    created_at              TIMESTAMPTZ  NOT NULL,
    confirmed_at            TIMESTAMPTZ  NULL,
    unsubscribed_at         TIMESTAMPTZ  NULL,
    CONSTRAINT newsletter_subscriptions_email_uk UNIQUE (email),
    CONSTRAINT newsletter_subscriptions_confirmation_hash_uk UNIQUE (confirmation_token_hash),
    CONSTRAINT newsletter_subscriptions_unsubscribe_hash_uk UNIQUE (unsubscribe_token_hash),
    CONSTRAINT newsletter_subscriptions_status_ck CHECK (status IN ('PENDING', 'CONFIRMED', 'UNSUBSCRIBED')),
    CONSTRAINT newsletter_subscriptions_state_ck CHECK (
        (status = 'PENDING' AND email IS NOT NULL AND confirmation_token_hash IS NOT NULL
            AND confirmation_expires_at IS NOT NULL AND unsubscribe_token_hash IS NOT NULL)
        OR (status = 'CONFIRMED' AND email IS NOT NULL AND confirmed_at IS NOT NULL
            AND unsubscribe_token_hash IS NOT NULL)
        OR (status = 'UNSUBSCRIBED' AND email IS NULL AND unsubscribed_at IS NOT NULL)
    )
);

-- Listado de administración (solo CONFIRMED, la confirmación más reciente primero) y limpieza diaria de pendientes.
CREATE INDEX newsletter_subscriptions_confirmed_idx ON newsletter_subscriptions (confirmed_at DESC, id)
    WHERE status = 'CONFIRMED';
CREATE INDEX newsletter_subscriptions_pending_expiry_idx ON newsletter_subscriptions (confirmation_expires_at)
    WHERE status = 'PENDING';

-- Mensajes del formulario de contacto (anónimo). La bandeja de administración los lista por estado, el más reciente
-- primero; la limpieza diaria borra los de más de 24 meses (FR-028a).
CREATE TABLE contact_messages (
    id         UUID          PRIMARY KEY,
    name       VARCHAR(100)  NOT NULL,
    email      VARCHAR(254)  NOT NULL,
    subject    VARCHAR(150)  NOT NULL,
    message    VARCHAR(5000) NOT NULL,
    status     VARCHAR(16)   NOT NULL,
    created_at TIMESTAMPTZ   NOT NULL,
    handled_at TIMESTAMPTZ   NULL,
    CONSTRAINT contact_messages_name_ck CHECK (btrim(name) <> ''),
    CONSTRAINT contact_messages_subject_ck CHECK (btrim(subject) <> ''),
    CONSTRAINT contact_messages_message_ck CHECK (btrim(message) <> ''),
    CONSTRAINT contact_messages_status_ck CHECK (status IN ('PENDING', 'HANDLED')),
    CONSTRAINT contact_messages_handled_ck CHECK (status <> 'HANDLED' OR handled_at IS NOT NULL)
);

CREATE INDEX contact_messages_status_created_idx ON contact_messages (status, created_at DESC);
-- Orden del listado sin filtro y barrido de retención.
CREATE INDEX contact_messages_created_idx ON contact_messages (created_at DESC, id);
