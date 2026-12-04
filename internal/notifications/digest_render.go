package notifications

import (
	"embed"
	"encoding/json"
	"fmt"
	"strings"

	"github.com/Fabled-Sword/minstrel/internal/mailer"
)

//go:embed templates/digest.txt templates/digest.html
var digestFS embed.FS

// digestEmail is one rendered email.
type digestEmail struct {
	Subject string
	Text    string
	HTML    string
}

type digestLine struct {
	Title string
	Body  string
	URL   string
}

type digestArtist struct {
	Name   string
	URL    string
	Titles []digestLine
}

type digestVars struct {
	Name    string
	Intro   string
	Items   []digestLine
	Artists []digestArtist
}

// renderDigest renders one group's email. base is the public address; with
// none set, the email still goes out, without links.
func renderDigest(group EmailGroup, name string, items []pendingItem, base string) (digestEmail, error) {
	vars := digestVars{Name: name}
	frame := mailer.Frame{Server: base, NotificationSettings: true}
	var subject string
	if group == EmailSummary {
		vars.Artists = summaryArtists(items, base)
		vars.Intro = "New in your library since the last summary:"
		subject = "Minstrel: new music in your library"
		frame.Heading = "New music in your library"
		frame.Reason = "you chose to get new-music summaries by email"
	} else {
		for _, it := range items {
			r := Render(it.Kind, it.Payload)
			vars.Items = append(vars.Items, digestLine{Title: r.Title, Body: r.Body, URL: joinURL(base, r.Link)})
		}
		vars.Intro = "Here's what happened on Minstrel:"
		subject = fmt.Sprintf("Minstrel: %d updates", len(items))
		frame.Heading = fmt.Sprintf("%d updates", len(items))
		if len(items) == 1 {
			subject = "Minstrel: " + vars.Items[0].Title
			frame.Heading = vars.Items[0].Title
		}
		frame.Reason = "you chose to get these notifications by email"
	}

	text, html, err := mailer.Render(digestFS, "templates/digest.txt", "templates/digest.html", vars, frame)
	if err != nil {
		return digestEmail{}, fmt.Errorf("render digest: %w", err)
	}
	return digestEmail{Subject: subject, Text: text, HTML: html}, nil
}

// summaryArtists groups new-music arrivals by artist, in the order each
// artist first arrived, with each artist's albums under them.
func summaryArtists(items []pendingItem, base string) []digestArtist {
	var out []digestArtist
	index := map[string]int{}
	for _, it := range items {
		var p Payload
		_ = json.Unmarshal(it.Payload, &p)
		for _, a := range p.Albums {
			artist := a.Artist
			if artist == "" {
				artist = "Unknown artist"
			}
			i, ok := index[artist]
			if !ok {
				i = len(out)
				index[artist] = i
				out = append(out, digestArtist{Name: artist})
				if a.ArtistID != "" {
					out[i].URL = joinURL(base, "/artists/"+a.ArtistID)
				}
			}
			link := "/"
			if a.AlbumID != "" {
				link = "/albums/" + a.AlbumID
			}
			out[i].Titles = append(out[i].Titles, digestLine{Title: a.Title, URL: joinURL(base, link)})
		}
	}
	return out
}

// joinURL is base followed by path, or "" when no public address is set.
func joinURL(base, path string) string {
	if base == "" || path == "" {
		return ""
	}
	return strings.TrimRight(base, "/") + path
}
