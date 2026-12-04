package providers

import (
	"errors"
	"testing"
)

func TestLastfmError(t *testing.T) {
	for code, want := range map[int]error{0: nil, 6: ErrNotFound, 10: ErrNotFound, 8: ErrTransient, 11: ErrTransient, 16: ErrTransient, 29: ErrTransient} {
		if got := LastfmError(code); !errors.Is(got, want) || (want == nil && got != nil) {
			t.Errorf("LastfmError(%d) = %v, want %v", code, got, want)
		}
	}
}
