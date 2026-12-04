package tagread

import (
	"bytes"
	"encoding/binary"
	"testing"

	"github.com/dhowden/tag"
)

// frame builds one ID3v2 frame for the given major version.
func frame(major byte, id string, data []byte) []byte {
	b := []byte(id)
	b = appendFrameSize(b, len(data), major)
	b = append(b, 0, 0)
	return append(b, data...)
}

// id3 wraps frames in an ID3v2 header and ten bytes of padding.
func id3(major byte, frames ...[]byte) []byte {
	body := bytes.Join(frames, nil)
	body = append(body, make([]byte, 10)...)
	b := []byte{'I', 'D', '3', major, 0, 0}
	b = appendSyncsafe(b, len(body))
	return append(b, body...)
}

// utf16BE encodes s as encoding-1 frame data: the encoding byte, a
// big-endian BOM, the text, and the two-byte terminator.
func utf16BE(s string) []byte {
	b := []byte{1, 0xFE, 0xFF}
	for _, r := range s {
		b = binary.BigEndian.AppendUint16(b, uint16(r))
	}
	return append(b, 0, 0)
}

func utf8Text(s string) []byte { return append(append([]byte{3}, s...), 0) }

// The frames a real file in the library carried: a UTF-16 genre ending in
// three zero bytes, which dhowden/tag rejects for the whole file.
func TestReadFrom_TrimsAStrayZeroAfterAUTF16Frame(t *testing.T) {
	for _, major := range []byte{3, 4} {
		strayGenre := append(utf16BE("Punk Rock"), 0)
		file := id3(major,
			frame(major, "TCON", strayGenre),
			frame(major, "TIT2", utf8Text("A Million Miles")),
			frame(major, "TPE1", utf8Text("Goldfinger")),
		)
		if _, err := tag.ReadFrom(bytes.NewReader(file)); err == nil {
			t.Fatalf("v2.%d: dhowden/tag read the fixture; it no longer reproduces the fault", major)
		}
		meta, err := ReadFrom(bytes.NewReader(file))
		if err != nil {
			t.Fatalf("v2.%d: ReadFrom: %v", major, err)
		}
		if meta.Title() != "A Million Miles" || meta.Artist() != "Goldfinger" || meta.Genre() != "Punk Rock" {
			t.Fatalf("v2.%d: title %q artist %q genre %q", major, meta.Title(), meta.Artist(), meta.Genre())
		}
	}
}

// The same tagger writes a custom (TXXX) field as its name and its value,
// each with a stray zero after it: one sits between the name's terminator and
// the value's byte order mark, the other at the end of the frame.
func TestReadFrom_DropsTheStrayZeroAfterEachStringOfACustomField(t *testing.T) {
	name := append(utf16BE("ARTISTS"), 0)
	value := utf16BE("Saint Hostel")
	value = append(value[1:len(value)-2], 0) // no encoding byte, no terminator, a stray zero
	strayField := append(name, value...)
	file := id3(4,
		frame(4, "TXXX", strayField),
		frame(4, "TCON", append(utf16BE("Pop"), 0)),
		frame(4, "TIT2", utf8Text("Fine Wine")),
	)
	if _, err := tag.ReadFrom(bytes.NewReader(file)); err == nil {
		t.Fatal("dhowden/tag read the fixture; it no longer reproduces the fault")
	}
	meta, err := ReadFrom(bytes.NewReader(file))
	if err != nil {
		t.Fatalf("ReadFrom: %v", err)
	}
	field, ok := meta.Raw()["TXXX"].(*tag.Comm)
	if !ok || field.Description != "ARTISTS" || field.Text != "Saint Hostel" {
		t.Fatalf("TXXX = %#v", meta.Raw()["TXXX"])
	}
	if meta.Genre() != "Pop" || meta.Title() != "Fine Wine" {
		t.Fatalf("genre %q title %q", meta.Genre(), meta.Title())
	}
}

func TestReadFrom_LeavesOtherFailuresAlone(t *testing.T) {
	// Odd-length UTF-16 that doesn't end in zero is not the stray
	// terminator, so it is not guessed at.
	odd := append(utf16BE("Rock"), 'x')
	file := id3(4, frame(4, "TCON", odd))
	if _, err := ReadFrom(bytes.NewReader(file)); err == nil {
		t.Fatal("ReadFrom read a frame it should not have repaired")
	}
	if _, err := ReadFrom(bytes.NewReader([]byte("not a music file at all"))); err == nil {
		t.Fatal("ReadFrom read a file with no tags")
	}
}

func TestReadFrom_AWellFormedTagIsReadAsIs(t *testing.T) {
	file := id3(4, frame(4, "TCON", utf16BE("Ska")), frame(4, "TIT2", utf8Text("Beacon")))
	meta, err := ReadFrom(bytes.NewReader(file))
	if err != nil || meta.Genre() != "Ska" || meta.Title() != "Beacon" {
		t.Fatalf("meta %v err %v", meta, err)
	}
}
