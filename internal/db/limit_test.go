package db

import (
	"math"
	"testing"
)

func TestBatchLimit(t *testing.T) {
	for n, want := range map[int]int32{
		0: 0, 1: 1, 250: 250,
		-1: math.MaxInt32, math.MaxInt32 + 1: math.MaxInt32,
	} {
		if got := BatchLimit(n); got != want {
			t.Errorf("BatchLimit(%d) = %d, want %d", n, got, want)
		}
	}
}
