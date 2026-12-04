// Package tags enriches the taste profile's tag facet beyond raw ID3
// genre. It fetches folksonomy style/mood
// tags for tracks from a chain of pluggable providers (MusicBrainz,
// Last.fm, …), caches them in track_tags, and the taste recompute unions
// them alongside tracks.genre.
//
// The provider frame is internal/providers, shared with internal/coverart:
// a source is added by implementing TrackTagProvider and calling Register()
// in the provider file's init() — no enricher, settings, or schema change. The
// DB-backed SettingsService then auto-upserts a settings row for it, and
// the boot-time provider-hash bump makes previously-settled rows eligible
// for a retry through the widened chain.
package tags

import (
	"context"

	"github.com/Fabled-Sword/minstrel/internal/apierror"
	"github.com/Fabled-Sword/minstrel/internal/providers"
)

// Tag is one folksonomy tag with a normalized strength in [0,1]. Each
// provider normalizes its own upstream weighting (Last.fm's 0-100 count,
// MusicBrainz's vote count) into this range so the enricher can merge
// across providers on a common scale.
type Tag struct {
	Name   string
	Weight float64
}

// TrackRef is the lookup key passed to a provider. MBID is the track's
// recording MBID (preferred by MBID-keyed providers); ArtistName + Title
// are the always-populated fallback for name-based providers (Last.fm);
// ArtistMBID (nullable) enables MusicBrainz's artist-tag fallback
// when the recording itself is untagged or MBID-less.
type TrackRef struct {
	MBID       string
	ArtistName string
	Title      string
	ArtistMBID string
}

// Provider is the base shape every tag source implements; TrackTagProvider
// is what it fetches. Its ID is persisted in tracks.tag_source and keyed in
// tag_provider_settings. MusicBrainz (keyless) ships on; Last.fm (keyed)
// ships off until a key is supplied.
type Provider = providers.Provider

// ProviderSettings is what Configure receives.
type ProviderSettings = providers.Settings

// TrackTagProvider is the tag-fetch capability. Split from Provider so a
// future source with a different capability (e.g. artist-level tags) can
// be added without widening this one.
type TrackTagProvider interface {
	Provider
	// FetchTrackTags returns the folksonomy tags for the track, or
	// ErrNotFound (terminal — nothing upstream) / ErrTransient (retry).
	// A disabled provider, or one missing a required key, returns
	// ErrNotFound so the chain simply skips it.
	FetchTrackTags(ctx context.Context, ref TrackRef) ([]Tag, error)
}

// TestableProvider can answer the admin Test-Connection button.
type TestableProvider = providers.Testable

// ErrNotFound: the provider confirmed it has no tags for this track — a
// terminal-this-pass result. The enricher moves to the next provider; if
// every provider returns ErrNotFound the row settles to tag_source='none'.
// Aliased to apierror.ErrNotFound for consistency with the rest of the app.
var ErrNotFound = apierror.ErrNotFound

// ErrTransient: a temporary failure (5xx, network, timeout, auth). The
// enricher leaves the row's tag_source NULL so the next pass retries.
var ErrTransient = providers.ErrTransient

// ErrProviderNotFound and ErrNotTestable are the shared providers errors.
var (
	ErrProviderNotFound = providers.ErrProviderNotFound
	ErrNotTestable      = providers.ErrNotTestable
)

// registry is every compiled-in tag provider; the enricher iterates it
// filtered by settings.
var registry = providers.NewRegistry("tags")

// Register adds a provider. Call it from a provider file's init(); a
// duplicate ID panics.
func Register(p Provider) { registry.Register(p) }

// AllProviders returns a snapshot in registration order.
func AllProviders() []Provider { return registry.All() }

// ProviderByID returns the registered provider with id, or
// ErrProviderNotFound.
func ProviderByID(id string) (Provider, error) { return registry.ByID(id) }

// ResetRegistryForTests empties the registry. Tests only.
func ResetRegistryForTests() { registry.ResetForTests() }
