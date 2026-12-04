-- The artist credit a track's tags give when it names more than its filing
-- artist: "Low Tide Choir feat. Ruby Calloway", or a collaboration the file
-- lists artist by artist. The track is filed under the first artist, so the
-- guest does not become an artist of their own, and this text is what a
-- listener sees beside the track. NULL when the credit is the artist's name.
ALTER TABLE tracks ADD COLUMN artist_credit text;
