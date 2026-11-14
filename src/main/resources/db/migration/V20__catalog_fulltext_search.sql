-- Búsqueda de catálogo por contenido (sinopsis y serie) y tolerancia a errores de escritura (031).

CREATE EXTENSION IF NOT EXISTS fuzzystrmatch;

-- No STRICT para que el planificador pueda inlinearla y aprovechar el índice GIN de expresión sobre synopsis.
CREATE FUNCTION catalog_word_match(document text, word text) RETURNS boolean
  LANGUAGE sql IMMUTABLE PARALLEL SAFE
  AS $$
    SELECT to_tsvector('simple', catalog_normalize($1)) @@ plainto_tsquery('simple', catalog_normalize($2))
  $$;

CREATE FUNCTION catalog_title_resembles(title text, word text) RETURNS boolean
  LANGUAGE sql IMMUTABLE PARALLEL SAFE
  AS $$
    SELECT EXISTS (
      SELECT 1
      FROM regexp_split_to_table(catalog_normalize($1), '[^[:alnum:]]+') AS t
      WHERE t <> ''
        AND CASE
          WHEN octet_length(t) <= 255
           AND octet_length(catalog_normalize($2)) <= 255
           AND abs(length(t) - length(catalog_normalize($2))) <= 1
          THEN levenshtein(t, catalog_normalize($2)) <= 1
          ELSE false
        END
    )
  $$;

CREATE INDEX products_synopsis_fts_idx
  ON products USING GIN (to_tsvector('simple', catalog_normalize(synopsis)));

CREATE INDEX series_name_trgm_idx
  ON series USING GIN (catalog_normalize(name) gin_trgm_ops);
