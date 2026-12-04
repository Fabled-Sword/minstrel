// The play-source vocabulary: what a play_started's `source` says about where
// a play began. The server's recommendation metrics bucket plays by it
// (internal/api/me_recommendation_metrics.go, bucketRecSource), and the
// Android app sends the same strings, so a surface reads the same whichever
// client the listening happened on. System mixes send their variant name
// ('for_you', 'discover', …) instead.
//
// A play with no source, or from search or the Liked list, is a manual pick:
// the baseline every recommendation surface is judged against.
export const playSource = {
  album: (albumId: string) => `album:${albumId}`,
  artist: (artistId: string) => `artist:${artistId}`,
  artistTop: (artistId: string) => `artist-top:${artistId}`,
  radio: (seedTrackId: string) => `radio:${seedTrackId}`,
  home: (section: string) => `home:${section}`,
  history: 'history',
  liked: 'liked',
  search: 'search'
} as const;
