package library

import (
	"slices"
	"testing"
)

// Basenames in the shapes real files take, each with the labels it should
// carry. Every artist and title is invented. The negatives are the near misses that shaped the
// list: a song called "Chain Reaction", a live album, an ordinary track.
func TestSourceMarkersFor(t *testing.T) {
	cases := []struct {
		base string
		want []string
	}{
		{"Deft Monks - Random Access Dreams - 06 - Deft Monks - Doin' It Twice (Music Video) ft. Koala Bear.mp3", []string{"music video"}},
		{"Plastic Apes - Mammalz - 03 - Plastic Apes - Neptunez Barz (Official Video).mp3", []string{"music video"}},
		{"Plastic Apes - Mammalz - 05 - Plastic Apes - Cassiopeia (Official Audio).mp3", []string{"official audio"}},
		{"Plastic Apes - Plastic Apes - 06 - Plastic Apes - Q46 (Visualizer).mp3", []string{"visualiser"}},
		{"Plastic Apes - Ghost Nights - 16 - Plastic Apes - Sancho's Holiday Bonanza (Visualiser).mp3", []string{"visualiser"}},
		{"Artist - Album - 01 - Artist - Song (Lyric Video).mp3", []string{"lyric video"}},
		{"Plastic Apes - Mammalz - 02 - FIRST TIME HEARING Plastic Apes - Elevation REACTION.mp3", []string{"reaction"}},
		{"Lantern Fox - INTENTIONS - 05 - MANIAC Reacts to Lantern Fox - Paper Cuts.mp3", []string{"reaction"}},
		{"月見草 - 箱庭 - 09 - 【MV】月見草 - 夜の灯.mp3", []string{"MV"}},
		{"Velmara - Ego - 01 - Velmara - Ego (feat. Ivo Brand) MV.mp3", []string{"MV"}},
		{"Porch Light Parade - Something(s) Loud - 05 - Porch Light Parade - Call to Love (Audio).mp3", []string{"[Audio]"}},
		{"Record Heat - World War IV - 03 - Record Heat - Front Seat Feelin' [Audio].mp3", []string{"[Audio]"}},
		{"Apex Sibling - Come To Mother - 03 - Apex Sibling - Pegasus Bouncing Ball (HQ).mp3", []string{"[HD]"}},
		{"Artist - Album - 01 - Artist - Song (Official Lyric Video) [4K].mp3", []string{"lyric video", "[HD]"}},

		{"Odd Hollow - Gringo Days - 15 - Odd Hollow - Chain Reaction.mp3", nil},
		{"Kettle Saints - Unplugged in Old York - 01 - About a Ghost (live in New York).flac", nil},
		{"Fields of Ontario - Music Has the Right to Wander - 05 - Prismatic.flac", nil},
		{"Artist - Album - 01 - Mvula.flac", nil},
	}
	for _, c := range cases {
		got := SourceMarkersFor("/music/x/" + c.base)
		if len(got) == 0 && len(c.want) == 0 {
			continue // nil and empty both mean "no markers"
		}
		if !slices.Equal(got, c.want) {
			t.Errorf("%s:\n  got  %v\n  want %v", c.base, got, c.want)
		}
	}
}

// The folder is not evidence: a marker word in a directory name must not
// flag the files inside it.
func TestSourceMarkersFor_ReadsOnlyTheBasename(t *testing.T) {
	if got := SourceMarkersFor("/music/Official Video Collection/01 - Song.flac"); len(got) != 0 {
		t.Errorf("directory name flagged the file: %v", got)
	}
}
