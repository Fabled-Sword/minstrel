-- like_literal(text) escapes LIKE's wildcards (% and _) and its escape
-- character (\), so text a person typed matches only itself:
--   title ILIKE '%' || like_literal($1) || '%'
-- finds titles containing $1, where a bare $1 would let "_" match every title.
-- Backslash is LIKE's default escape character, so no ESCAPE clause is needed.
CREATE FUNCTION public.like_literal(t text) RETURNS text
    LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE
    AS $$ SELECT replace(replace(replace(t, '\', '\\'), '%', '\%'), '_', '\_') $$;
