import { api } from './client';

// Mirrors internal/api/admin_recommendation_tuning.go: the
// recommendation tuning lab. Field names are the server's snake_case
// keys, used verbatim in PATCH bodies.

export type WeightProfile = {
  base_weight: number;
  like_boost: number;
  recency_weight: number;
  skip_penalty: number;
  jitter_magnitude: number;
  context_weight: number;
  similarity_weight: number;
  taste_weight: number;
  context_time_weight: number;
};

export type TasteTuning = {
  half_life_days: number;
  engagement_hard_skip: number;
  engagement_neutral: number;
  engagement_full: number;
  enriched_tag_scale: number;
  era_scale: number;
  mood_scale: number;
};

export type TuningScope = 'radio' | 'daily_mix' | 'songs_like' | 'taste';

/** The weight-profile scopes, as distinct from the singleton-settings scopes. */
export type WeightProfileScope = 'radio' | 'daily_mix' | 'songs_like';

export type TuningSnapshot = {
  profiles: Record<WeightProfileScope, WeightProfile>;
  taste: TasteTuning;
  shipped: {
    profiles: Record<WeightProfileScope, WeightProfile>;
    taste: TasteTuning;
  };
};

export function getTuning(): Promise<TuningSnapshot> {
  return api.get<TuningSnapshot>('/api/admin/recommendation-tuning');
}

export function patchTuning(
  scope: TuningScope,
  values: Record<string, number>
): Promise<TuningSnapshot> {
  return api.patch<TuningSnapshot>(`/api/admin/recommendation-tuning/${scope}`, { values });
}

export function resetTuning(scope: TuningScope): Promise<TuningSnapshot> {
  return api.post<TuningSnapshot>(`/api/admin/recommendation-tuning/${scope}/reset`, {});
}

// Trends: weekly per-surface outcome series with knob-turn
// markers. Mirrors internal/api/admin_recommendation_trends.go.

export type TrendPoint = {
  week_start: string;
  plays: number;
  skips: number;
  skip_rate: number;
  avg_completion: number;
  taste_hit_rate: number;
};

export type TrendSeries = {
  key: string;
  label: string;
  intent: string;
  plays: number;
  points: TrendPoint[];
};

export type TrendMarker = {
  changed_at: string;
  scope: string;
  action: string;
  changes: { field: string; old: number; new: number }[];
};

export type TrendsResponse = {
  weeks: number;
  series: TrendSeries[];
  markers: TrendMarker[];
};

export function getTrends(weeks = 12): Promise<TrendsResponse> {
  return api.get<TrendsResponse>(`/api/admin/recommendation-trends?weeks=${weeks}`);
}
