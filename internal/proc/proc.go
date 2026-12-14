// Package proc starts the server's background child processes.
package proc

import (
	"context"
	"os/exec"
)

// Gently returns a command that runs name at low CPU priority (nice 10) and
// low disk priority (best-effort class, lowest level). Use it for the tools a
// library pass runs file after file (fpcalc, ffmpeg, ffprobe): one run is
// short, but a pass over a large library runs them back to back for hours on
// a host shared with other services, which must stay responsive meanwhile.
// Work someone is waiting on, such as rendering a stream they pressed play
// on, runs at normal priority instead.
//
// nice and ionice exec in place, so the context's kill and the exit status
// reach the tool itself; ionice -t runs it anyway where the kernel refuses
// the class. When name is not installed, the command carries exec's
// not-found error as a plain exec.CommandContext would, so callers can still
// tell "no such tool" from a tool that failed. Where nice or ionice is
// missing, the tool runs at normal priority.
func Gently(ctx context.Context, name string, args ...string) *exec.Cmd {
	path, err := exec.LookPath(name)
	if err != nil {
		return exec.CommandContext(ctx, name, args...)
	}
	nice, niceErr := exec.LookPath("nice")
	ionice, ioniceErr := exec.LookPath("ionice")
	if niceErr != nil || ioniceErr != nil {
		return exec.CommandContext(ctx, path, args...)
	}
	full := append([]string{"-n", "10", ionice, "-t", "-c", "2", "-n", "7", path}, args...)
	return exec.CommandContext(ctx, nice, full...)
}
