-- Where a system mix sits on its Home shelf, 1 first. The genre mix builder
-- numbers its mixes by how much the user listens to each genre, so the
-- "Your genres" shelf leads with their main genres rather than reading
-- A to Z. 0 means unranked: every other playlist, which clients order their
-- own way.
ALTER TABLE playlists ADD COLUMN shelf_rank integer NOT NULL DEFAULT 0;
