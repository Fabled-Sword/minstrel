package tags

import (
	"context"
	"fmt"
	"log/slog"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
	"github.com/Fabled-Sword/minstrel/internal/providers"
	"github.com/Fabled-Sword/minstrel/internal/secret"
)

// ProviderUpdatePatch is the admin PATCH body; see providers.UpdatePatch.
type ProviderUpdatePatch = providers.UpdatePatch

// ProviderInfo is a provider as GET /api/admin/tag-sources shows it.
type ProviderInfo = providers.Info

// SettingsService is the tag providers' settings: the shared
// providers.Service over tag_provider_settings and the tag_sources_meta
// version. It shares no row with cover art's, so a tag source is added
// without touching art settings.
type SettingsService struct {
	*providers.Service
}

// NewSettingsService reconciles the registry with the settings table and
// Configures every provider.
func NewSettingsService(ctx context.Context, pool *pgxpool.Pool, logger *slog.Logger) (*SettingsService, error) {
	svc, err := providers.NewService(ctx, providers.Config{
		Registry:  registry,
		Store:     settingsStore{q: dbq.New(pool)},
		KeyColumn: secret.TagProviderAPIKey,
		Supports:  supports,
		Logger:    logger,
	})
	if err != nil {
		return nil, fmt.Errorf("tag settings boot: %w", err)
	}
	return &SettingsService{svc}, nil
}

// EnabledTrackTagProviders returns the enabled track-tag providers, in
// registration order.
func (s *SettingsService) EnabledTrackTagProviders() []TrackTagProvider {
	return providers.EnabledAs[TrackTagProvider](s.Service)
}

// supports names what p can fetch, for the admin view.
func supports(p Provider) []string {
	if _, ok := p.(TrackTagProvider); ok {
		return []string{"track_tags"}
	}
	return nil
}

// settingsStore is tags' providers.Store.
type settingsStore struct{ q *dbq.Queries }

func (st settingsStore) EnsureRow(ctx context.Context, id string, enabled bool, order int32) error {
	return st.q.UpsertTagProviderSettings(ctx, dbq.UpsertTagProviderSettingsParams{
		ProviderID: id, Enabled: enabled, DisplayOrder: order,
	})
}

func (st settingsStore) List(ctx context.Context) ([]providers.Row, error) {
	rows, err := st.q.ListTagProviderSettings(ctx)
	if err != nil {
		return nil, err
	}
	out := make([]providers.Row, len(rows))
	for i, r := range rows {
		out[i] = providers.Row{ProviderID: r.ProviderID, Enabled: r.Enabled, APIKey: r.ApiKey}
	}
	return out, nil
}

func (st settingsStore) Save(ctx context.Context, id string, enabled, keyChanged bool, sealedKey *string) error {
	return st.q.UpdateTagProviderSettings(ctx, dbq.UpdateTagProviderSettingsParams{
		ProviderID: id, Enabled: enabled, Column3: keyChanged, ApiKey: sealedKey,
	})
}

func (st settingsStore) Version(ctx context.Context) (int32, error) {
	return st.q.GetCurrentTagSourcesVersion(ctx)
}

func (st settingsStore) BumpVersion(ctx context.Context) (int32, error) {
	return st.q.BumpTagSourcesVersion(ctx)
}

func (st settingsStore) ProvidersHash(ctx context.Context) (string, error) {
	return st.q.GetTagProvidersHash(ctx)
}

func (st settingsStore) BumpVersionForProviders(ctx context.Context, hash string) (int32, error) {
	return st.q.BumpTagVersionAndSetProvidersHash(ctx, hash)
}
