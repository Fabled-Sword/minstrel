package db

import (
	"context"

	"github.com/jackc/pgx/v5/pgtype"

	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
)

// ArtistNames names the artists credited on an album's tracks. A track's own
// artist differs from its album's on a compilation (Various Artists), so an
// album's track list names each track by its own artist.
type ArtistNames map[pgtype.UUID]string

// TrackArtistNames reads the artists credited on the album's tracks.
func TrackArtistNames(ctx context.Context, q *dbq.Queries, albumID pgtype.UUID) (ArtistNames, error) {
	rows, err := q.ListTrackArtistsForAlbum(ctx, albumID)
	if err != nil {
		return nil, err
	}
	out := make(ArtistNames, len(rows))
	for _, r := range rows {
		out[r.ID] = r.Name
	}
	return out, nil
}

// AlbumArtistNames reads the name of each distinct artist behind albums,
// keyed by the artist id as pgtype.UUID.String() writes it. A listing calls
// it once for its whole page rather than looking an artist up per album.
func AlbumArtistNames(ctx context.Context, q *dbq.Queries, albums []dbq.Album) (map[string]string, error) {
	out := make(map[string]string, len(albums))
	for _, a := range albums {
		key := a.ArtistID.String()
		if _, ok := out[key]; ok {
			continue
		}
		artist, err := q.GetArtistByID(ctx, a.ArtistID)
		if err != nil {
			return nil, err
		}
		out[key] = artist.Name
	}
	return out, nil
}

// For is the name of artist id, or fallback when it is unknown (including on
// a nil ArtistNames, as a failed lookup returns).
func (n ArtistNames) For(id pgtype.UUID, fallback string) string {
	if name, ok := n[id]; ok && name != "" {
		return name
	}
	return fallback
}

// TrackCredit is the artist credit to show beside track t, whose filing
// artist is named artistName: the track's full credit when its tags name a
// guest or several artists ("Low Tide Choir feat. Ruby Calloway"), else
// artistName.
func TrackCredit(t dbq.Track, artistName string) string {
	if t.ArtistCredit != nil && *t.ArtistCredit != "" {
		return *t.ArtistCredit
	}
	return artistName
}
