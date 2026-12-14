-- The library sync feed no longer sends an app back to 0 for a cursor below
-- the deletes the compactor has dropped, so nothing reads the mark this table
-- held. A backup written before this keeps the table; a restore skips it.
DROP TABLE public.library_changes_trimmed;
