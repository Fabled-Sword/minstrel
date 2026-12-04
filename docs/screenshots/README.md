# README screenshots

Every artist, album, cover and song in these screenshots is invented. They
come from the demo library in [`tools/demo-library`](../../tools/demo-library),
which also holds the steps and the script that retake them, so the set can be
rebuilt whenever the UI changes. Retake them all at once, so they show the same
library, account and listening history.

| File | Page | Shows |
|---|---|---|
| `home.png` | `/` | Home with two months of listening: the daily mixes, Songs like, and genre mixes |
| `home-phone.png` | `/` | Home at phone width |
| `now-playing.png` | `/now-playing` | A track playing, with its queue |
| `album.png` | an album | A track list where one song has a featured guest |
| `library.png` | `/library/albums` | The album grid |
| `register.png` | `/register` | Creating the first account on a new server |
| `android-download.png` | `/settings` | The Android app download card |

The root `README.md` shows `home.png`, `now-playing.png` and `home-phone.png`.
To set the display width there, use an HTML tag instead of Markdown, e.g.
`<img src="docs/screenshots/home.png" width="820" alt="...">`.
