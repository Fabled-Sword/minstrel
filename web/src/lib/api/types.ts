// Mirrors internal/api/types.go. Kept minimal — only the shapes the SPA
// actually reads today (no LoginRequest/LoginResponse here; those live in
// client.ts alongside the auth plumbing).

export type Page<T> = {
  items: T[];
  total: number;
  limit: number;
  offset: number;
};

/**
 * What a paged list's component reads from a TanStack infinite query of
 * Pages: the loaded pages, the first page's state, the next page's state,
 * and the two ways to ask again. Typed structurally so a page can pass its
 * createInfiniteQuery result straight in.
 */
export type PagedQuery<T> = {
  data?: { pages: Page<T>[] };
  isPending: boolean;
  isError: boolean;
  error: unknown;
  hasNextPage: boolean;
  isFetchingNextPage: boolean;
  isFetchNextPageError: boolean;
  fetchNextPage: () => unknown;
  refetch: () => unknown;
};

export type ArtistRef = {
  id: string;
  name: string;
  sort_name: string;
  album_count: number;
  cover_url: string;   // "" when no representative album cover
};

export type AlbumRef = {
  id: string;
  title: string;
  sort_title: string;
  artist_id: string;
  artist_name: string;
  year?: number;
  track_count: number;
  duration_sec: number;
  cover_url: string;
  cover_art_source: string | null;
};

export type TrackRef = {
  id: string;
  title: string;
  album_id: string;
  album_title: string;
  artist_id: string;
  artist_name: string;
  track_number?: number;
  disc_number?: number;
  duration_sec: number;
  stream_url: string;
  // The file is gone from the library (missing_since is set). Sent on
  // direct lookups such as album detail and search; lists that pick tracks
  // for playback leave missing files out instead.
  unavailable?: boolean;
};

export type ArtistDetail = ArtistRef & {
  albums: AlbumRef[];
  // Genres across this artist's tracks. Server guarantees an array.
  genres: string[];
  // MusicBrainz id; "" when none.
  mbid: string;
};

export type AlbumDetail = AlbumRef & {
  tracks: TrackRef[];
  // Genres across this album's tracks. Server guarantees an array.
  genres: string[];
};

export type Playlist = {
  id: string;
  user_id: string;
  owner_username: string;
  name: string;
  description: string;
  is_public: boolean;
  kind: 'user' | 'system';
  system_variant: string | null;
  // Server-derived: a singleton system kind addressable by the
  // generic /system/{kind}/{refresh,shuffle} endpoints. Drives the
  // per-tile refresh affordance without the client hardcoding kinds.
  refreshable: boolean;
  seed_artist_id: string | null;
  cover_url: string;        // empty string when no cover; UI renders glyph
  // Up to six distinct albums with art, in track order; each album's art is
  // /api/albums/{id}/cover. Absent when the playlist has none. A home shelf
  // gives each tile an album no earlier tile shows (lib/playlists/shelf.ts).
  cover_album_ids?: string[];
  // A system mix's place on its home shelf, 1 first: genre mixes are
  // numbered by how much the user listens to each genre. Absent for
  // playlists the client orders itself (lib/playlists/shelf.ts byShelfRank).
  shelf_rank?: number;
  track_count: number;
  duration_sec: number;
  created_at: string;
  updated_at: string;
};

export type PlaylistTrack = {
  position: number;
  track_id: string | null;  // null when upstream track was removed
  album_id: string | null;
  artist_id: string | null;
  title: string;
  artist_name: string;
  album_title: string;
  duration_sec: number;
  stream_url: string | null;
  added_at: string;
  // True when the track still exists but its file is missing from disk.
  // Distinct from track_id === null: that one is gone for good,
  // this one keeps its play history and likes and may come back — the
  // scanner un-marks it, or adopts it if it returns renamed. Both are
  // unplayable; only this one is worth telling the user about.
  unavailable: boolean;
};

export type PlaylistDetail = Playlist & {
  tracks: PlaylistTrack[];
};

export type SearchResponse = {
  artists: Page<ArtistRef>;
  albums:  Page<AlbumRef>;
  tracks:  Page<TrackRef>;
};

export type RadioResponse = {
  tracks: TrackRef[];
};

export type LikedIdsResponse = {
  track_ids: string[];
  album_ids: string[];
  artist_ids: string[];
};

export type EventRequest =
  // `source` is the system-playlist variant the play came from
  // (for_you, discover, deep_cuts, …); empty/undefined for library
  // / user-playlist / radio / Subsonic. Server stores it on
  // play_events.source and uses it to advance the rotation.
  | { type: 'play_started';  track_id: string; client_id?: string; source?: string }
  | { type: 'play_ended';    play_event_id: string; duration_played_ms: number }
  | { type: 'play_skipped';  play_event_id: string; position_ms: number };

export type PlayStartedResponse = { play_event_id: string; session_id: string };
export type EventOkResponse = { ok: true };

// Quarantine ------------------------------------------------------------

export type QuarantineReason =
  | 'bad_rip'
  | 'wrong_file'
  | 'wrong_tags'
  | 'duplicate'
  | 'other';

export type QuarantineRow = {
  user_id: string;
  track_id: string;
  reason: QuarantineReason;
  notes?: string | null;
  created_at: string;
};

// What GET /api/quarantine/mine returns per row
export type QuarantineMineRow = {
  track_id: string;
  reason: QuarantineReason;
  notes?: string | null;
  created_at: string;
  track_title: string;
  track_duration_ms: number;
  album_id: string;
  album_title: string;
  album_cover_art_path?: string | null;
  artist_id: string;
  artist_name: string;
};

// What GET /api/admin/quarantine returns per row
export type AdminQuarantineRow = {
  track_id: string;
  track_title: string;
  artist_name: string;
  album_title: string;
  album_id: string;
  report_count: number;
  latest_at: string;
  reason_counts: Partial<Record<QuarantineReason, number>>;
  reports: AdminQuarantineReport[];
};

export type AdminQuarantineReport = {
  user_id: string;
  username: string;
  reason: QuarantineReason;
  notes?: string | null;
  created_at: string;
};

// What GET /api/admin/playback-errors returns per row
export type PlaybackErrorKind = 'zero_duration' | 'load_failed' | 'stalled';
export type PlaybackErrorResolution =
  | 'hidden'
  | 'deleted'
  | 'fixed'
  | 'ignored';

export type AdminPlaybackError = {
  id: string;
  track_id: string;
  user_id: string;
  username: string;
  client_id: string;
  kind: PlaybackErrorKind;
  detail?: string | null;
  occurred_at: string;
  resolved_at?: string | null;
  resolution?: PlaybackErrorResolution | null;
  track_title: string;
  track_file_path: string;
  artist_name: string;
  album_title: string;
  album_id: string;
};

// deleted_album is history: an album removed whole, before Minstrel filed its
// own music.
export type QuarantineAction = 'resolved' | 'removed_file' | 'deleted_file' | 'deleted_album';

export type QuarantineActionRow = {
  id: string;
  track_id: string;
  track_title: string;
  artist_name: string;
  album_title?: string | null;
  action: QuarantineAction;
  admin_id?: string | null;
  album_mbid?: string | null;
  affected_users: number;
  created_at: string;
};

export type ActionResult = {
  action_id: string;
  affected_users: number;
};

// Mirrors internal/api/types.go HomePayload. All slices are non-null
// per the server contract — empty sections render as [].
export type HomePayload = {
  recently_added_albums: AlbumRef[];
  rediscover_albums:     AlbumRef[];
  rediscover_artists:    ArtistRef[];
  most_played_tracks:    TrackRef[];
  last_played_artists:   ArtistRef[];
  you_might_like_albums:  AlbumRef[];
  you_might_like_artists: ArtistRef[];
};

// Needs a file ------------------------------------------------------

// Which Collection queue a track's file was removed from. A track with none
// went missing from disk on its own.
export type RemovedFor = 'report' | 'duplicate' | 'suspect';

// One track waiting for a file. The text fields come from the tracks row
// rather than the filesystem — the recording is still a known thing with a
// history, only its bytes are absent. last_played_at is null for a file that
// was never played, which is the signal that separates "worth chasing" from
// "let it go". removed_by is the admin who removed it, null for the duplicate
// checker or a file gone from disk.
export type AdminMissingTrack = {
  track_id: string;
  title: string;
  artist_id: string;
  artist_name: string;
  album_id: string;
  album_title: string;
  file_path: string;
  duration_sec: number;
  disc_number: number | null;
  track_number: number | null;
  recording_mbid: string | null;
  release_group_mbid: string | null;
  removed_for: RemovedFor | null;
  removed_by: string | null;
  missing_since: string;
  last_played_at: string | null;
};

// A directory's worth of missing tracks. The server groups because the unit an
// operator reasons about is a folder: three reorganised albums are three
// decisions, not forty.
export type AdminMissingGroup = {
  directory: string;
  missing_since: string;
  tracks: AdminMissingTrack[];
};

export type AdminMissingResponse = {
  total: number;
  limit: number;
  offset: number;
  groups: AdminMissingGroup[];
};

// Suspect sources --------------------------------------------------

// A present track whose filename carries a video-rip marker. markers are the
// reasons, read from the file's basename: "music video", "[Audio]", "MV"...
export type AdminSuspectTrack = {
  track_id: string;
  title: string;
  artist_id: string;
  artist_name: string;
  album_id: string;
  album_title: string;
  file_path: string;
  duration_sec: number;
  disc_number: number | null;
  track_number: number | null;
  markers: string[];
  // 'suspect': held back from radio and the mixes. 'fine': an admin let it
  // back. null: the resolver hasn't looked yet.
  verdict: SuspectVerdict | null;
  verdict_at: string | null;
};

export type SuspectVerdict = 'suspect' | 'fine';

// A folder's worth of flagged tracks; the server orders and groups by folder.
export type AdminSuspectGroup = {
  directory: string;
  tracks: AdminSuspectTrack[];
};

export type AdminSuspectResponse = {
  total: number;
  limit: number;
  offset: number;
  groups: AdminSuspectGroup[];
};

// Duplicates report -------------------------------------------------

// One copy in a proposed duplicate group. like_count and play_count cover every
// user: they are what an admin weighs when choosing which copy to keep.
export type AdminDuplicateMember = {
  track_id: string;
  title: string;
  artist_id: string;
  artist_name: string;
  album_id: string;
  album_title: string;
  file_path: string;
  file_format: string;
  file_size: number;
  duration_sec: number;
  added_at: string;
  like_count: number;
  play_count: number;
  disc_number: number | null;
  track_number: number | null;
  // To play each copy from the review.
  stream_url: string;
};

// The resolver's verdict on a group. null until its first pass.
export type DuplicateClass = 'same_release' | 'cross_release' | 'distinct' | 'mismatch' | 'review';

// exact: identical encoded audio. acoustic: the same recording, differently
// encoded; worst_bit_error_rate is the weakest link between any two members.
export type AdminDuplicateGroup = {
  id: string;
  tier: 'exact' | 'acoustic';
  worst_bit_error_rate: number | null;
  detected_at: string;
  survivor_track_id: string;
  survivor_reason: string;
  class: DuplicateClass | null;
  // Why the resolver left the group for an admin, when it had something to say.
  resolve_note: string | null;
  members: AdminDuplicateMember[];
};

export type AdminDuplicateSweep = {
  state: 'never' | 'running' | 'finished';
  started_at: string | null;
  finished_at: string | null;
  candidates: number | null;
  groups_found: number | null;
  oversize_clusters: number | null;
  error_message: string | null;
};

// What a merge did. removed_paths are the files that were deleted from
// disk.
export type MergeDuplicateResult = {
  survivor_track_id: string;
  removed_paths: string[];
};

// What settling one recording in several slots did. kept_track_id is
// null when every copy went.
export type WrongSlotRemoval = {
  kept_track_id: string | null;
  removed_paths: string[];
};

export type AdminDuplicatesResponse = {
  sweep: AdminDuplicateSweep;
  fingerprints: {
    total: number;
    fingerprinted: number;
    rejected: number;
    pending: number;
    enabled: boolean;
  };
  view: DuplicatesView;
  // Each tab's size, for its pill.
  counts: { review: number; cross_release: number; resolved: number };
  total: number;
  limit: number;
  offset: number;
  groups: AdminDuplicateGroup[];
};

// The report's group tabs. 'resolved' is the third tab, served separately.
export type DuplicatesView = 'review' | 'cross_release';

// One merge the resolver made on its own, from the audit log.
// What the resolver did by itself: merged a group, dismissed two versions of a
// song as not duplicates, or removed copies that filled another song's track
// slot (their tracks stay, marked missing, and the album is fetched again).
export type ResolvedDuplicateActivity = {
  id: string;
  action: 'duplicate_merge' | 'duplicate_dismiss' | 'duplicate_wrong_file';
  created_at: string;
  details: {
    survivor_path?: string;
    survivor_reason?: string;
    removed?: { track_id: string; file_path: string; title?: string }[];
    artist?: string;
    titles?: string[];
    kept_title?: string;
  };
};

export type ResolvedDuplicatesResponse = {
  total: number;
  limit: number;
  offset: number;
  items: ResolvedDuplicateActivity[];
};

// What GET /api/admin/summary returns: each queue that waits on an
// admin, with how many and since when the oldest has waited (null when empty).
export type AdminQueue = { count: number; since: string | null };
export type AdminSummary = {
  // Broken tracks: flagged by a listener or failed to play, counted by track.
  reports: AdminQueue;
  duplicates: AdminQueue;
  suspect: AdminQueue;
  missing: AdminQueue;
};

// What GET /api/admin/status returns: the Overview's status sections.
export type AdminListening = {
  username: string;
  track_id: string;
  title: string;
  artist_name: string;
  album_id: string;
  album_title: string;
  duration_ms: number;
  started_at: string;
  client: string;
  device_class: string;
};
// data marks Minstrel's own data folder, beside the library's folders.
export type AdminDisk = { path: string; data?: boolean; total_bytes: number; free_bytes: number; error?: string };
export type AdminServerError = { at: string; message: string; attrs: string };
export type AdminStatus = {
  listening: {
    now: AdminListening[];
    plays_day: number;
    listeners_day: number;
    last_play_at: string | null;
  };
  library: { tracks: number; albums: number; artists: number; bytes: number; disks: AdminDisk[] };
  server: {
    version: string;
    channel: string;
    started_at: string;
    // The database schema's version, and whether its last migration stopped
    // part way.
    migration: number;
    dirty: boolean;
    errors: AdminServerError[];
    error_count: number;
  };
};
