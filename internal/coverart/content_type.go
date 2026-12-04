package coverart

import (
	"path/filepath"
	"strings"
)

// ImageContentType is the Content-Type to serve a cover or artist image
// with, from its file extension. The native API and Subsonic both serve
// the same files, so they answer from this one table. An extension it
// doesn't know is application/octet-stream.
func ImageContentType(path string) string {
	switch strings.ToLower(filepath.Ext(path)) {
	case ".jpg", ".jpeg":
		return "image/jpeg"
	case ".png":
		return "image/png"
	case ".webp":
		return "image/webp"
	case ".gif":
		return "image/gif"
	}
	return "application/octet-stream"
}
