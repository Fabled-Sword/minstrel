# Bundled client assets

Holds the Android APK (`minstrel.apk`) and its version sidecar
(`minstrel.apk.version`) that the server serves via `/api/client/version`
and `/api/client/apk` for the in-app update flow.

## Release images

The release build signs the APK, writes its sidecar, and places both here
before the image is built. `docker buildx build` bakes them into the image
via `COPY client/ /app/client/`, so a server always offers the app built
alongside it.

## The sidecar

`minstrel.apk.version` is JSON:

```json
{"name": "2026.10.23.1200", "code": 3549060, "channel": "dev"}
```

- `name` is the version name the app shows.
- `code` is the ordering key Android installs by. `null` means unknown,
  and clients then compare names.
- `channel` says which lane built it.

A sidecar that is not valid JSON, or has no `name`, is an error rather
than a blank version.

## Development

An empty directory works fine: the endpoints return 404 and the Android
update banner stays hidden.

To smoke-test the update flow locally, drop a real APK and a sidecar into
this directory:

```sh
cp /path/to/app-release.apk client/minstrel.apk
echo '{"name":"2099.01.01.0000","code":null,"channel":"dev"}' > client/minstrel.apk.version
```

## Why a directory and not embed.FS?

The APK is 30-60 MB. Embedding bloats the Go binary and slows `go build`
for everyone, even when the APK isn't being changed. File-on-disk also
lets an admin override it at runtime with a volume mount on
`/app/client/` to ship their own build.
