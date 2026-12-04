package playlists

// Bridges for the external playlists_test package, whose integration helpers
// (newPool, seedTrack) live there.

// RankedCandidate is rankedCandidate, for tests.
type RankedCandidate = rankedCandidate

// OneCopyPerSong is oneCopyPerSong, for tests.
var OneCopyPerSong = oneCopyPerSong

// OrderByTracks is orderByTracks, for tests.
var OrderByTracks = orderByTracks
