package genretag

import (
	"slices"
	"testing"
)

func TestSplit(t *testing.T) {
	for _, tc := range []struct {
		in   *string
		want []string
	}{
		{nil, nil},
		{ptr(""), nil},
		{ptr("Pop"), []string{"Pop"}},
		{ptr("Pop; Rock, Jazz"), []string{"Pop", "Rock", "Jazz"}},
		{ptr("  Pop  ;  Rock  "), []string{"Pop", "Rock"}},
		{ptr(";; Pop ;;"), []string{"Pop"}},
		{ptr("Jazz Fusion"), []string{"Jazz Fusion"}},
	} {
		if got := Split(tc.in); len(got)+len(tc.want) > 0 && !slices.Equal(got, tc.want) {
			t.Errorf("Split(%v) = %q, want %q", tc.in, got, tc.want)
		}
	}
}

func ptr(s string) *string { return &s }
