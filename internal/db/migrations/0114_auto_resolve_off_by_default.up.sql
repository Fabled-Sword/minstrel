-- Duplicate auto-resolve starts off. Other programs file music into the
-- library, so Minstrel acts on duplicates only once an admin has turned this
-- on. The pass never removes a file either way: on, it links copies of one
-- song so they count once and notes which song a misfiled recording is.
--
-- Installs that never chose a value hold the old default, true, and are set
-- off here too; an admin who wants it turns it back on.
ALTER TABLE fingerprint_settings ALTER COLUMN auto_resolve SET DEFAULT false;
UPDATE fingerprint_settings SET auto_resolve = false;
