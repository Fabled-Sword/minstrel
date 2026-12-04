DO $$ BEGIN RAISE EXCEPTION 'the baseline is the whole schema and cannot be undone; restore a backup instead'; END $$;
