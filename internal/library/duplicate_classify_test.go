package library

import (
	"fmt"
	"testing"

	"github.com/Fabled-Sword/minstrel/internal/db/dbq"
)

// The group shapes the classifier tells apart.
func TestClassifyDuplicateGroup(t *testing.T) {
	m := func(album, title string) ClassifyMember {
		return ClassifyMember{AlbumID: album, Title: title, ArtistName: "Plastic Apes"}
	}
	cases := []struct {
		name    string
		tier    string
		members []ClassifyMember
		want    DuplicateClass
	}{
		{"Mammalz: one album, one song twice", "exact",
			[]ClassifyMember{m("mammalz", "Neptunez Barz"), m("mammalz", "Neptunez Barz (Official Video)")}, ClassSameRelease},
		{"one album, video upload title with artist prefix", "acoustic",
			[]ClassifyMember{m("mammalz", "Cassiopeia"), m("mammalz", "Plastic Apes - Cassiopeia (Official Audio)")}, ClassSameRelease},
		{"one album, identical bytes under a version title: one file in two slots", "exact",
			[]ClassifyMember{m("www", "XYZ"), m("www", "XYZ (instrumental)")}, ClassMismatch},
		{"one album, acoustic match, two versions named", "acoustic",
			[]ClassifyMember{m("moe", "Homesick"), m("moe", "Homesick (Instrumental)")}, ClassDistinct},
		{"Void: one album, one audio under three song titles", "acoustic",
			[]ClassifyMember{m("void", "Slimeworld (into the void)"), m("void", "Void"), m("void", "Reach")}, ClassMismatch},
		{"a version named after a dash", "acoustic",
			[]ClassifyMember{m("andora", "Goodbye Yesterday"), m("andora", "Goodbye Yesterday - Instrumental Version")}, ClassDistinct},
		{"a dash that names no version", "acoustic",
			[]ClassifyMember{m("a", "Monday Chill - Part One"), m("a", "Monday Chill - Part Two")}, ClassMismatch},
		{"Slasher and Slasher II are not versions of one song", "acoustic",
			[]ClassifyMember{m("slasher", "Slasher"), m("slasher", "Slasher II")}, ClassMismatch},
		{"Big You: the single and the album", "exact",
			[]ClassifyMember{m("single", "Big You"), m("album", "Big You")}, ClassCrossRelease},
		{"remaster and featuring credits are one song", "acoustic",
			[]ClassifyMember{m("a", "Feel Fine Ltd. (2017 Remaster)"), m("b", "Feel Fine Ltd feat. Del Mar Soul")}, ClassCrossRelease},
		{"a later release retitles the recording", "acoustic",
			[]ClassifyMember{m("coco", "Ragtime Cat"), m("single", "The Ragtime Cat")}, ClassCrossRelease},
		{"identical bytes on two albums under two titles", "exact",
			[]ClassifyMember{m("cookie", "F.O.E."), m("live", "F.O.E. (live)")}, ClassCrossRelease},
		{"a lone copy", "exact", []ClassifyMember{m("a", "Song")}, ClassReview},
	}
	for _, tc := range cases {
		if got := ClassifyDuplicateGroup(tc.tier, tc.members); got != tc.want {
			t.Errorf("%s: got %s, want %s", tc.name, got, tc.want)
		}
	}
}

func TestMatchTitleKey(t *testing.T) {
	cases := []struct{ title, artist, want string }{
		{"Neptunez Barz (Official Video)", "Plastic Apes", "neptunezbarz"},
		{"Plastic Apes - Neptunez Barz", "Plastic Apes", "neptunezbarz"},
		{"Doin' It Twice (Music Video) ft. Koala Bear", "Deft Monks", "doinittwice"},
		{"Song [feat. X]", "", "song"},
		{"Song - Remastered 2009", "", "song"},
		{"Rock & Roll", "", "rockandroll"},
		// What names a different recording stays.
		{"Song (live)", "", "songlive"},
		{"Song (demo)", "", "songdemo"},
		{"Song (Remix)", "", "songremix"},
		// A title that is nothing but a marker keeps its words rather than
		// vanishing.
		{"(Official Video)", "", "officialvideo"},
	}
	for _, tc := range cases {
		if got := MatchTitleKey(tc.title, tc.artist); got != tc.want {
			t.Errorf("MatchTitleKey(%q, %q) = %q, want %q", tc.title, tc.artist, got, tc.want)
		}
	}
}

// Copies whose file names say they are different versions must disagree, so
// the fold never merges them. And copies of one version
// named differently must agree.
func TestVersionWords(t *testing.T) {
	differ := [][2][2]string{
		{{"Suite-Tea", "/m/SOAC/Sugar/System of a Clown - Sugar - 02 - Suite-Tea.mp3"},
			{"Suite-Tea", "/m/SOAC/Sugar/System of a Clown - Sugar - 02 - Suite-Tea (Clean Version).mp3"}},
		{{"Hush (sic) Grand Finale", "/m/Sebanuj/Heptalogy/Sebanuj - Hush(sic) Heptalogy - 06 - Hush (sic) Grand Finale Instrumentals.mp3"},
			{"Hush (sic) Grand Finale", "/m/Sebanuj/Heptalogy/0106 - Hushsic Grand Finale.m4a"}},
		{{"Dynamo", "/m/Plastic Apes/Mammalz/Plastic Apes - Mammalz - 08 - Dynamo - live in Cologne 2017.mp3"},
			{"Dynamo", "/m/Plastic Apes/Mammalz/CD 01/08 Dynamo.flac"}},
	}
	for _, p := range differ {
		a, b := versionWords(p[0][0], p[0][1]), versionWords(p[1][0], p[1][1])
		if a == b {
			t.Errorf("versionWords agree (%q) on %s and %s", a, p[0][1], p[1][1])
		}
	}
	agree := [][2][2]string{
		{{"Heat Lines (Tariq Amal Remix)", "/m/GA/Glass Insects - Dreamland Deluxe - 02 - Heat Lines (Tariq Amal Remix).mp3"},
			{"Heat Lines (Tariq Amal Remix)", "/m/GA/02. Heat Lines (Tariq Amal Remix).flac"}},
		{{"Hush (sic) Instrumentals", "/m/Sebanuj/0201 - Hushsic instrumentals.m4a"},
			{"Hush (sic) Instrumentals", "/m/Sebanuj/Sebanuj - Hush(sic) Heptalogy - 01 - Hush (sic) Instrumentals.mp3"}},
		{{"Henrietta Mae", "/m/The Fratellinis - Castello Music - 01 - Henrietta Mae.mp3"},
			{"Henrietta Mae", "/m/The Fratellinis - Castello Music - 01 - Henrietta Mae.flac"}},
	}
	for _, p := range agree {
		a, b := versionWords(p[0][0], p[0][1]), versionWords(p[1][0], p[1][1])
		if a != b {
			t.Errorf("versionWords %q vs %q on copies of one version: %s, %s", a, b, p[0][1], p[1][1])
		}
	}
}

func TestWrongSlots(t *testing.T) {
	track := func(title string, ms int32) dbq.MbReleaseTrack { return dbq.MbReleaseTrack{Title: title, LengthMs: ms} }
	copies := func(titles ...string) []slotCopy {
		out := make([]slotCopy, len(titles))
		for i, title := range titles {
			out[i] = slotCopy{Title: title, Artist: "Savanta", DurationMs: 220000}
		}
		return out
	}
	void := []dbq.MbReleaseTrack{track("Slimeworld (Into the Void)", 300000), track("Reach", 281000), track("Void", 220500)}
	cases := []struct {
		name   string
		copies []slotCopy
		tracks []dbq.MbReleaseTrack
		keep   int
		losers []int
		ok     bool
	}{
		{"Void: the file is Void's; the other two slots are other songs", copies("Slimeworld (into the void)", "Void", "Reach"), void, 1, []int{0, 2}, true},
		{"no track list", copies("Void", "Reach"), nil, -1, nil, false},
		{"a title the track list does not hold", copies("Void", "Bonus"), void, -1, nil, false},
		{"Killjoy held twice beside Dreamland's slot", []slotCopy{
			{Title: "Dreamland", Artist: "Lynx Morrison", DurationMs: 167000},
			{Title: "Killjoy", Artist: "Lynx Morrison", DurationMs: 167000},
			{Title: "Killjoy", Artist: "Lynx Morrison", DurationMs: 166000},
		}, []dbq.MbReleaseTrack{track("Killjoy", 166500), track("Dreamland", 214000)}, 1, []int{0}, true},
		{"two slots fit the file", copies("Void", "Reach"), []dbq.MbReleaseTrack{track("Void", 220000), track("Reach", 221500)}, -1, nil, false},
		{"a slot near but not within the fit", copies("Void", "Reach"), []dbq.MbReleaseTrack{track("Void", 220000), track("Reach", 226000)}, -1, nil, false},
		{"no slot fits, and every slot is clearly another song's", copies("Reach", "Slimeworld (into the void)"), void, -1, []int{0, 1}, true},
		{"no slot fits, but one is near", copies("Void", "Reach"), []dbq.MbReleaseTrack{track("Void", 226000), track("Reach", 281000)}, -1, nil, false},
		{"an unknown length counts for nothing", copies("Void", "Reach"), []dbq.MbReleaseTrack{track("Void", 220000), track("Reach", 0)}, -1, nil, false},
	}
	for _, tc := range cases {
		keep, losers, ok := wrongSlots(tc.copies, tc.tracks)
		if keep != tc.keep || ok != tc.ok || fmt.Sprint(losers) != fmt.Sprint(tc.losers) {
			t.Errorf("%s: got keep=%d losers=%v ok=%v, want keep=%d losers=%v ok=%v",
				tc.name, keep, losers, ok, tc.keep, tc.losers, tc.ok)
		}
	}
}

// The lengths cannot place a recording filed as several songs (Savanta's
// Immortals, cut to each slot's length); what AcoustID calls it can.
func TestNamedCopies(t *testing.T) {
	track := func(title string, ms int32, rec string) dbq.MbReleaseTrack {
		return dbq.MbReleaseTrack{Title: title, LengthMs: ms, RecordingMbid: rec}
	}
	copies := []slotCopy{
		{Title: "Tormentor", Artist: "The Wallabies", DurationMs: 220000},
		{Title: "Record Shop", Artist: "The Wallabies", DurationMs: 181000},
	}
	album := []dbq.MbReleaseTrack{
		track("Tormentor", 221000, "rec-tormentor"), track("Record Shop", 180000, "rec-record-shop"), track("Ice Cream", 200000, "rec-ice"),
	}
	cases := []struct {
		name       string
		copies     []slotCopy
		tracks     []dbq.MbReleaseTrack
		recordings []string
		keep       int
		losers     []int
		ok         bool
	}{
		{"AcoustID names Tormentor", copies, album, []string{"rec-tormentor"}, 0, []int{1}, true},
		{"one of several candidates is on the album", copies, album, []string{"rec-elsewhere", "rec-record-shop"}, 1, []int{0}, true},
		{"AcoustID knows none", copies, album, nil, -1, []int{0, 1}, true},
		{"the recording is another song on the album", copies, album, []string{"rec-ice"}, -1, []int{0, 1}, true},
		{"candidates in both copies' slots", copies, album, []string{"rec-tormentor", "rec-record-shop"}, -1, nil, false},
		{"the track list names no recording for a slot", copies, []dbq.MbReleaseTrack{
			track("Tormentor", 221000, "rec-tormentor"), track("Record Shop", 180000, ""),
		}, []string{"rec-tormentor"}, -1, nil, false},
		{"every copy filed as the one song named", []slotCopy{copies[0], copies[0]}, album, []string{"rec-tormentor"}, -1, nil, false},
	}
	for _, tc := range cases {
		keep, losers, ok := namedCopies(tc.copies, tc.tracks, tc.recordings)
		if keep != tc.keep || ok != tc.ok || fmt.Sprint(losers) != fmt.Sprint(tc.losers) {
			t.Errorf("%s: got keep=%d losers=%v ok=%v, want keep=%d losers=%v ok=%v",
				tc.name, keep, losers, ok, tc.keep, tc.losers, tc.ok)
		}
	}
}
