package providers

import "sync/atomic"

// Configured is what every provider keeps of the admin's settings: whether
// the provider is on, and the API key it was given. A provider embeds it,
// and the embedded Configure is the provider's Configure. Settings change
// while fetches are running, so both values are atomic.
type Configured struct {
	enabled atomic.Bool
	apiKey  atomic.Pointer[string]
}

// Configure stores the admin's settings for the provider.
func (c *Configured) Configure(s Settings) error {
	c.enabled.Store(s.Enabled)
	key := s.APIKey
	c.apiKey.Store(&key)
	return nil
}

// Enabled reports whether the admin has the provider on.
func (c *Configured) Enabled() bool { return c.enabled.Load() }

// APIKey returns the key the admin gave the provider, or "" when none was
// given or Configure has not run yet.
func (c *Configured) APIKey() string {
	if k := c.apiKey.Load(); k != nil {
		return *k
	}
	return ""
}
