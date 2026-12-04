package library

import (
	"context"
	"os"
	"path/filepath"
	"testing"

	"github.com/jackc/pgx/v5/pgtype"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
	"github.com/Fabled-Sword/minstrel/internal/dbtest"
)

// songLinkFixture is the single and the album it came from: one song on two
// releases, in one pending acoustic group, and a user who liked the single.
type songLinkFixture struct {
	single, albumCut dbq.Track
	groupID          pgtype.UUID
	user             dbq.User
}

func newSongLinkFixture(t *testing.T, pool *pgxpool.Pool) songLinkFixture {
	t.Helper()
	ctx := context.Background()
	q := dbq.New(pool)
	exec := func(sql string, args ...any) {
		t.Helper()
		if _, err := pool.Exec(ctx, sql, args...); err != nil {
			t.Fatalf("exec %q: %v", sql, err)
		}
	}
	artist, err := q.UpsertArtist(ctx, dbq.UpsertArtistParams{Name: "Link Artist", SortName: "Link Artist"})
	if err != nil {
		t.Fatal(err)
	}
	track := func(album, path string) dbq.Track {
		t.Helper()
		a, err := q.UpsertAlbum(ctx, dbq.UpsertAlbumParams{Title: album, SortTitle: album, ArtistID: artist.ID})
		if err != nil {
			t.Fatal(err)
		}
		tr, err := q.UpsertTrack(ctx, dbq.UpsertTrackParams{
			Title: "Feel Fine Ltd.", AlbumID: a.ID, ArtistID: artist.ID,
			DurationMs: 1000, FilePath: path, FileSize: 100, FileFormat: "mp3",
		})
		if err != nil {
			t.Fatal(err)
		}
		return tr
	}
	f := songLinkFixture{
		single:   track("Feel Fine Ltd. (single)", "/music/Link Artist/Feel Fine Ltd/01 Feel Fine Ltd.mp3"),
		albumCut: track("Ghost Nights", "/music/Link Artist/Ghost Nights/06 Feel Fine Ltd.mp3"),
	}
	f.user, err = q.CreateUser(ctx, dbq.CreateUserParams{
		Username: dbtest.TestUserPrefix + "song-link", PasswordHash: "x", ApiTokenHash: "song-link-token",
	})
	if err != nil {
		t.Fatal(err)
	}
	if err := pool.QueryRow(ctx,
		`INSERT INTO duplicate_groups (member_key, tier) VALUES ('song-link', 'acoustic') RETURNING id`,
	).Scan(&f.groupID); err != nil {
		t.Fatal(err)
	}
	exec(`INSERT INTO duplicate_group_members (group_id, track_id) VALUES ($1, $2), ($1, $3)`, f.groupID, f.single.ID, f.albumCut.ID)
	exec(`INSERT INTO general_likes (user_id, track_id) VALUES ($1, $2)`, f.user.ID, f.single.ID)
	return f
}

// A cross-release group becomes one song: its copies share a song key, the
// like on the single reaches the album cut (and is logged for sync), the Liked
// list shows the song once, a like or unlike on either copy reaches both, and
// "not the same song" undoes the link.
func TestCrossReleaseCopiesCountAsOneSong_Integration(t *testing.T) {
	pool := dbtest.Pool(t)
	ctx := context.Background()
	q := dbq.New(pool)
	f := newSongLinkFixture(t, pool)

	res, err := ResolveDuplicates(ctx, pool, nil, true)
	if err != nil {
		t.Fatal(err)
	}
	if res.Classes[ClassCrossRelease] != 1 || res.SongsLinked != 1 {
		t.Fatalf("classes %v, linked %d; want one cross-release group linked", res.Classes, res.SongsLinked)
	}
	keys := songKeys(t, q, f.single.ID, f.albumCut.ID)
	if keys[0] != keys[1] {
		t.Fatalf("song keys differ after linking: %v", keys)
	}

	liked, err := q.ListLikedTrackIDs(ctx, f.user.ID)
	if err != nil {
		t.Fatal(err)
	}
	if len(liked) != 2 {
		t.Errorf("liked track ids = %d, want both copies", len(liked))
	}
	if n, err := q.CountLikedTracks(ctx, f.user.ID); err != nil || n != 1 {
		t.Errorf("CountLikedTracks = %d (%v), want 1 song", n, err)
	}
	rows, err := q.ListLikedTrackRows(ctx, dbq.ListLikedTrackRowsParams{UserID: f.user.ID, Limit: 10})
	if err != nil {
		t.Fatal(err)
	}
	if len(rows) != 1 {
		t.Errorf("Liked list has %d rows, want the song once", len(rows))
	}

	// A second pass changes nothing.
	if res, err := ResolveDuplicates(ctx, pool, nil, true); err != nil || res.SongsLinked != 0 {
		t.Errorf("second pass linked %d (%v), want 0", res.SongsLinked, err)
	}

	unliked, err := q.UnlikeTrack(ctx, dbq.UnlikeTrackParams{UserID: f.user.ID, TrackID: f.albumCut.ID})
	if err != nil {
		t.Fatal(err)
	}
	if len(unliked) != 2 {
		t.Errorf("unlike removed %d likes, want both copies", len(unliked))
	}
	added, err := q.LikeTrack(ctx, dbq.LikeTrackParams{UserID: f.user.ID, TrackID: f.single.ID})
	if err != nil {
		t.Fatal(err)
	}
	if len(added) != 2 {
		t.Errorf("like added %d, want both copies", len(added))
	}
	if again, err := q.LikeTrack(ctx, dbq.LikeTrackParams{UserID: f.user.ID, TrackID: f.single.ID}); err != nil || len(again) != 0 {
		t.Errorf("repeat like added %d (%v), want 0", len(again), err)
	}

	if err := q.UnlinkDuplicateGroupSongs(ctx, f.groupID); err != nil {
		t.Fatal(err)
	}
	keys = songKeys(t, q, f.single.ID, f.albumCut.ID)
	if keys[0] == keys[1] {
		t.Error("song keys still shared after unlinking")
	}
}

// A merge keeps the removed copy's link to the song on another release,
// whichever copy's id names the song. That copy has no song_id of its own,
// and its link must survive whichever way the random ids fall, including when
// they make it the key.
func TestMergeInheritsSongLink_Integration(t *testing.T) {
	for _, removeAlbumCut := range []bool{true, false} {
		pool := dbtest.Pool(t)
		ctx := context.Background()
		q := dbq.New(pool)
		f := newSongLinkFixture(t, pool)
		if _, err := q.LinkTracksAsSong(ctx, []pgtype.UUID{f.single.ID, f.albumCut.ID}); err != nil {
			t.Fatal(err)
		}
		loser, kept := f.albumCut, f.single
		if !removeAlbumCut {
			loser, kept = f.single, f.albumCut
		}
		// A third, unlinked copy of the removed track stands in for a survivor.
		other, err := q.UpsertTrack(ctx, dbq.UpsertTrackParams{
			Title: loser.Title, AlbumID: loser.AlbumID, ArtistID: loser.ArtistID,
			DurationMs: 1000, FilePath: loser.FilePath + ".copy.mp3", FileSize: 90, FileFormat: "mp3",
		})
		if err != nil {
			t.Fatal(err)
		}
		if err := q.MergeInheritSongLink(ctx, dbq.MergeInheritSongLinkParams{SurvivorID: other.ID, LoserID: loser.ID}); err != nil {
			t.Fatal(err)
		}
		if _, err := q.DeleteTrack(ctx, loser.ID); err != nil {
			t.Fatal(err)
		}
		keys := songKeys(t, q, other.ID, kept.ID)
		if keys[0] != keys[1] {
			t.Errorf("removing the %s: survivor did not join the song", map[bool]string{true: "album cut", false: "single"}[removeAlbumCut])
		}
	}
}

func songKeys(t *testing.T, q *dbq.Queries, ids ...pgtype.UUID) []pgtype.UUID {
	t.Helper()
	rows, err := q.ListTrackSongKeys(context.Background(), ids)
	if err != nil {
		t.Fatal(err)
	}
	byID := map[pgtype.UUID]pgtype.UUID{}
	for _, r := range rows {
		byID[r.ID] = r.SongKey
	}
	out := make([]pgtype.UUID, len(ids))
	for i, id := range ids {
		out[i] = byID[id]
	}
	return out
}

// A cross-release group whose album holds the song twice (Mammalz: Neptunez
// Barz as a FLAC and an mp3, beside the single): every file stays, since
// another program may have filed any of them, and all three count as one
// song. Thinning the album's copies is an admin's merge.
func TestResolveDuplicates_KeepsEveryCopyInACrossReleaseGroup_Integration(t *testing.T) {
	pool := dbtest.Pool(t)
	ctx := context.Background()
	q := dbq.New(pool)
	dir := t.TempDir()
	artist, err := q.UpsertArtist(ctx, dbq.UpsertArtistParams{Name: "Plastic Apes", SortName: "Plastic Apes"})
	if err != nil {
		t.Fatal(err)
	}
	// UpsertAlbum folds only by MBID, so each album is made once.
	albums := map[string]dbq.Album{}
	track := func(album, name, format string) dbq.Track {
		t.Helper()
		a, ok := albums[album]
		if !ok {
			var err error
			if a, err = q.UpsertAlbum(ctx, dbq.UpsertAlbumParams{Title: album, SortTitle: album, ArtistID: artist.ID}); err != nil {
				t.Fatal(err)
			}
			albums[album] = a
		}
		path := filepath.Join(dir, album, name)
		if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(path, []byte("audio"), 0o644); err != nil {
			t.Fatal(err)
		}
		tr, err := q.UpsertTrack(ctx, dbq.UpsertTrackParams{
			Title: "Neptunez Barz", AlbumID: a.ID, ArtistID: artist.ID,
			DurationMs: 181000, FilePath: path, FileSize: 100, FileFormat: format,
		})
		if err != nil {
			t.Fatal(err)
		}
		return tr
	}
	flac := track("Mammalz", "04 Neptunez Barz.flac", "flac")
	mp3 := track("Mammalz", "06 Neptunez Barz (feat. Popkern).mp3", "mp3")
	single := track("Neptunez Barz", "01 Neptunez Barz.mp3", "mp3")
	var groupID pgtype.UUID
	if err := pool.QueryRow(ctx,
		`INSERT INTO duplicate_groups (member_key, tier) VALUES ('mammalz-neptunez', 'exact') RETURNING id`,
	).Scan(&groupID); err != nil {
		t.Fatal(err)
	}
	if _, err := pool.Exec(ctx, `INSERT INTO duplicate_group_members (group_id, track_id) VALUES ($1, $2), ($1, $3), ($1, $4)`,
		groupID, flac.ID, mp3.ID, single.ID); err != nil {
		t.Fatal(err)
	}

	res, err := ResolveDuplicates(ctx, pool, nil, true)
	if err != nil {
		t.Fatal(err)
	}
	if !exists(mp3.FilePath) || !exists(flac.FilePath) || !exists(single.FilePath) {
		t.Fatalf("mp3 %v flac %v single %v; want every file left in place",
			exists(mp3.FilePath), exists(flac.FilePath), exists(single.FilePath))
	}
	if res.SongsLinked != 1 {
		t.Errorf("songs linked = %d, want the group linked as one song", res.SongsLinked)
	}
	if keys := songKeys(t, q, flac.ID, mp3.ID, single.ID); keys[0] != keys[1] || keys[1] != keys[2] {
		t.Errorf("song keys %v, want all three copies one song", keys)
	}
}
