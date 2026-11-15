-- Prefiltro indexable pg_trgm (%> / word_similarity) antes de catalog_title_resembles (H16).
-- No STRICT y STABLE para que PostgreSQL pueda inlinearla y aprovechar products_title_trgm_idx.
CREATE FUNCTION catalog_trgm_word_match(title text, word text) RETURNS boolean
  LANGUAGE sql STABLE PARALLEL SAFE
  AS $$
    SELECT catalog_normalize($1) %> catalog_normalize($2)
  $$;
