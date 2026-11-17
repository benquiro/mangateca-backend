-- Punto 20: cuenta del remitente. Nula si el mensaje se envió sin sesión; los mensajes anteriores quedan sin cuenta.
ALTER TABLE contact_messages
    ADD COLUMN IF NOT EXISTS user_id UUID NULL;
