package proc

import (
	"context"
	"errors"
	"os/exec"
	"strings"
	"testing"
)

// The tool runs at niceness 10, reports its own exit status, and a tool that
// isn't installed still fails with exec's not-found error.
func TestGently(t *testing.T) {
	if _, err := exec.LookPath("nice"); err != nil {
		t.Skip("nice is not installed")
	}
	if _, err := exec.LookPath("ionice"); err != nil {
		t.Skip("ionice is not installed")
	}
	out, err := Gently(context.Background(), "sh", "-c", "nice").Output()
	if err != nil {
		t.Fatalf("run: %v", err)
	}
	if got := strings.TrimSpace(string(out)); got != "10" {
		t.Errorf("niceness = %s, want 10", got)
	}

	err = Gently(context.Background(), "sh", "-c", "exit 3").Run()
	var exitErr *exec.ExitError
	if !errors.As(err, &exitErr) || exitErr.ExitCode() != 3 {
		t.Errorf("exit 3 came back as %v", err)
	}

	err = Gently(context.Background(), "no-such-tool-anywhere").Run()
	if !errors.Is(err, exec.ErrNotFound) {
		t.Errorf("a missing tool came back as %v, want exec.ErrNotFound", err)
	}
}
