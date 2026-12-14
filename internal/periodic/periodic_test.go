package periodic

import (
	"bytes"
	"context"
	"errors"
	"log/slog"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

// syncBuffer lets the job's goroutine log while the test reads.
type syncBuffer struct {
	mu sync.Mutex
	b  bytes.Buffer
}

func (s *syncBuffer) Write(p []byte) (int, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.b.Write(p)
}

func (s *syncBuffer) String() string {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.b.String()
}

func waitFor(t *testing.T, what string, cond func() bool) {
	t.Helper()
	deadline := time.Now().Add(2 * time.Second)
	for !cond() {
		if time.Now().After(deadline) {
			t.Fatalf("timed out waiting for %s", what)
		}
		time.Sleep(time.Millisecond)
	}
}

func TestRun_APanickingPassDoesNotStopTheNext(t *testing.T) {
	var logs syncBuffer
	logger := slog.New(slog.NewTextHandler(&logs, nil))
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()

	var passes atomic.Int32
	done := make(chan struct{})
	go func() {
		Run(ctx, logger, "test job", 5*time.Millisecond, func(context.Context) {
			if passes.Add(1) == 1 {
				panic("boom")
			}
		})
		close(done)
	}()

	waitFor(t, "a second pass after the panic", func() bool { return passes.Load() >= 2 })
	if !strings.Contains(logs.String(), "test job: pass panicked") {
		t.Fatalf("the panic was not logged; log: %s", logs.String())
	}
	cancel()
	select {
	case <-done:
	case <-time.After(2 * time.Second):
		t.Fatal("Run did not return after cancel")
	}
}

func TestRun_FirstPassTiming(t *testing.T) {
	logger := slog.New(slog.NewTextHandler(&bytes.Buffer{}, nil))
	for _, tc := range []struct {
		name    string
		opts    []Option
		atStart bool
	}{
		{"runs at start by default", nil, true},
		{"waits an interval when delayed", []Option{Delayed()}, false},
	} {
		t.Run(tc.name, func(t *testing.T) {
			ctx, cancel := context.WithCancel(context.Background())
			defer cancel()
			var passes atomic.Int32
			go Run(ctx, logger, "test job", time.Hour, func(context.Context) { passes.Add(1) }, tc.opts...)
			if tc.atStart {
				waitFor(t, "the first pass", func() bool { return passes.Load() == 1 })
				return
			}
			time.Sleep(50 * time.Millisecond)
			if n := passes.Load(); n != 0 {
				t.Fatalf("a delayed job ran %d passes before its first interval", n)
			}
		})
	}
}

func TestRun_WakeOnRunsAPassBeforeTheInterval(t *testing.T) {
	logger := slog.New(slog.NewTextHandler(&bytes.Buffer{}, nil))
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	kick := make(chan struct{}, 1)
	var passes atomic.Int32
	go Run(ctx, logger, "test job", time.Hour, func(context.Context) { passes.Add(1) },
		Delayed(), WakeOn(kick, nil))
	kick <- struct{}{}
	waitFor(t, "a pass on the kick", func() bool { return passes.Load() == 1 })
}

// Sleep returns as soon as its context ends, with the context's error, and
// nil after a pause it waited out.
func TestSleep_StopsWithItsContext(t *testing.T) {
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	start := time.Now()
	if err := Sleep(ctx, time.Hour); !errors.Is(err, context.Canceled) {
		t.Fatalf("Sleep on an ended context = %v, want context.Canceled", err)
	}
	if waited := time.Since(start); waited > time.Second {
		t.Errorf("Sleep on an ended context waited %s", waited)
	}
	if err := Sleep(context.Background(), time.Millisecond); err != nil {
		t.Errorf("Sleep after a full pause = %v, want nil", err)
	}
}
