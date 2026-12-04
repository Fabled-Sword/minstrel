package library

import (
	"context"
	"errors"
	"sync/atomic"
	"testing"
	"time"
)

// Helper: build a publisher that records persist calls into atomic counters.
func newTestPublisher(t *testing.T, flushEvery int, flushPeriod time.Duration) (*stagePublisher, *atomic.Int32, *atomic.Int32) {
	t.Helper()
	var marshalCalls, persistCalls atomic.Int32
	pub := newStagePublisher(context.Background(), flushEvery, flushPeriod,
		func() []byte {
			marshalCalls.Add(1)
			return []byte(`{}`)
		},
		func(_ []byte) error {
			persistCalls.Add(1)
			return nil
		},
	)
	return pub, &marshalCalls, &persistCalls
}

// Progress is persisted every flushEvery ticks, and a Flush persists at once
// and starts the count again.
func TestStagePublisher_FlushesEveryNTicksAndOnFlush(t *testing.T) {
	pub, _, persists := newTestPublisher(t, 5, time.Hour) // a long period, so only the count fires
	tick := func(n int, want int32) {
		t.Helper()
		for range n {
			pub.Tick()
		}
		if got := persists.Load(); got != want {
			t.Fatalf("persists = %d, want %d", got, want)
		}
	}
	tick(5, 1)
	tick(4, 1)
	if err := pub.Flush(); err != nil {
		t.Fatal(err)
	}
	if got := persists.Load(); got != 2 {
		t.Fatalf("persists after Flush = %d, want 2", got)
	}
	tick(4, 2) // the count restarted at the Flush
	tick(1, 3)
}

func TestStagePublisher_Tick_FlushesOnTimeout(t *testing.T) {
	pub, _, persists := newTestPublisher(t, 10000, 10*time.Millisecond) // huge count so only time fires

	pub.Tick()
	if persists.Load() != 0 {
		t.Errorf("first tick should not flush; persists = %d", persists.Load())
	}

	time.Sleep(50 * time.Millisecond)
	pub.Tick() // time-based flush should fire here
	if persists.Load() < 1 {
		t.Errorf("persists after timeout tick = %d, want >= 1", persists.Load())
	}
}

// A failed persist doesn't stop later ticks from persisting (a scan carries
// on through a database hiccup), but Flush, the final write, reports it.
func TestStagePublisher_PersistErrors(t *testing.T) {
	wantErr := errors.New("simulated DB failure")
	var calls atomic.Int32
	pub := newStagePublisher(context.Background(), 1, time.Hour,
		func() []byte { return []byte(`{}`) },
		func([]byte) error { calls.Add(1); return wantErr },
	)
	for range 5 {
		pub.Tick()
	}
	if calls.Load() != 5 {
		t.Errorf("persist calls after 5 ticks = %d, want 5", calls.Load())
	}
	if err := pub.Flush(); !errors.Is(err, wantErr) {
		t.Errorf("Flush() err = %v, want %v", err, wantErr)
	}
}
