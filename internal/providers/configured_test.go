package providers

import "testing"

func TestConfigured_KeepsTheLatestSettings(t *testing.T) {
	var c Configured
	if c.Enabled() || c.APIKey() != "" {
		t.Fatalf("before Configure: enabled=%v key=%q, want off and no key", c.Enabled(), c.APIKey())
	}

	if err := c.Configure(Settings{Enabled: true, APIKey: "k1"}); err != nil {
		t.Fatalf("Configure: %v", err)
	}
	if !c.Enabled() || c.APIKey() != "k1" {
		t.Errorf("after Configure on: enabled=%v key=%q", c.Enabled(), c.APIKey())
	}

	if err := c.Configure(Settings{Enabled: false}); err != nil {
		t.Fatalf("Configure: %v", err)
	}
	if c.Enabled() || c.APIKey() != "" {
		t.Errorf("after Configure off with no key: enabled=%v key=%q", c.Enabled(), c.APIKey())
	}
}
