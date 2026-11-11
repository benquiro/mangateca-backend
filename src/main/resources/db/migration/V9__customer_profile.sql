ALTER TABLE users ADD COLUMN phone VARCHAR(16) NULL;

ALTER TABLE users ADD CONSTRAINT users_phone_ck CHECK (phone ~ '^\+[0-9]{8,15}$');

CREATE TABLE shipping_addresses
(
  id          UUID         NOT NULL,
  user_id     UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
  recipient   VARCHAR(100) NOT NULL,
  phone       VARCHAR(16)  NOT NULL,
  street      VARCHAR(150) NOT NULL,
  complement  VARCHAR(100) NULL,
  commune     VARCHAR(100) NOT NULL,
  region      VARCHAR(2)   NOT NULL,
  postal_code CHAR(7)      NULL,
  is_default  BOOLEAN      NOT NULL,
  created_at  TIMESTAMPTZ  NOT NULL,
  updated_at  TIMESTAMPTZ  NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT shipping_addresses_phone_ck CHECK (phone ~ '^\+[0-9]{8,15}$'),
  CONSTRAINT shipping_addresses_region_ck CHECK (region IN ('AP', 'TA', 'AN', 'AT', 'CO', 'VS', 'RM', 'LI',
                                                            'ML', 'NB', 'BI', 'AR', 'LR', 'LL', 'AI', 'MA')),
  CONSTRAINT shipping_addresses_postal_code_ck CHECK (postal_code ~ '^[0-9]{7}$'),
  CONSTRAINT shipping_addresses_one_default_ex
    EXCLUDE USING btree (user_id WITH =) WHERE (is_default) DEFERRABLE INITIALLY DEFERRED
);

CREATE INDEX shipping_addresses_user_created_idx ON shipping_addresses (user_id, created_at DESC, id DESC);
