package dbtest

import "github.com/Fabled-Sword/minstrel/internal/secret"

// Integration tests run with a master key installed, as the server runs
// after startup, so code that seals or opens a stored credential behaves as
// it does in production.
func init() {
	secret.Install([]byte("minstrel integration tests: not a deployment key"))
}
