package lookups

import (
	"context"
	"testing"

	"github.com/Fabled-Sword/minstrel/internal/dbtest"
)

// With no settings service, both lookups are on, as on a new install.
func TestGet_WithoutAServiceBothLookupsAreOn(t *testing.T) {
	var s *Service
	if got := s.Get(); got != Defaults || !got.ListenBrainzSimilarity || !got.MusicBrainzTrackLists {
		t.Errorf("nil service = %+v, want both on", got)
	}
}

// A new install starts with both on; a save is cached for the workers and
// read back by a server started afterwards.
func TestSettings_StartOnAndKeepWhatIsSaved_Integration(t *testing.T) {
	ctx := context.Background()
	pool := dbtest.Pool(t)

	s, err := New(ctx, pool)
	if err != nil {
		t.Fatalf("load: %v", err)
	}
	if got := s.Get(); got != Defaults {
		t.Fatalf("new install = %+v, want both on", got)
	}

	off := Settings{ListenBrainzSimilarity: false, MusicBrainzTrackLists: true}
	if _, err := s.Set(ctx, off); err != nil {
		t.Fatalf("save: %v", err)
	}
	if got := s.Get(); got != off {
		t.Errorf("cached = %+v, want %+v", got, off)
	}
	again, err := New(ctx, pool)
	if err != nil {
		t.Fatalf("reload: %v", err)
	}
	if got := again.Get(); got != off {
		t.Errorf("after a restart = %+v, want %+v", got, off)
	}
}
