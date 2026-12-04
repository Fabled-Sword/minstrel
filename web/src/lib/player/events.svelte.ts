import { player } from './store.svelte';
import { api } from '#lib/api/client.js';
import { getOrCreateClientId } from './clientId';
import type { PlayStartedResponse, EventOkResponse } from '#lib/api/types.js';

// useEventsDispatcher installs $effect-based watchers that emit play events
// to /api/events. Call once from +layout.svelte's mount.
//
// The dispatcher is a small state machine over (current listen, state). A
// listen is the current track plus player.listen, which moves each time
// playback starts an item from its beginning, so a song on repeat is a play
// per time through:
//   - First transition into 'playing' for a new listen → POST play_started.
//   - The listen changes while a play is open → close the prior row with
//     play_ended carrying the actual position played to. Server applies
//     its skip rule (skip_max_completion_ratio + skip_max_duration_played_ms,
//     default 50%/30s) and decides was_skipped from that.
//   - Natural completion (state moves from 'playing' to 'paused' AND
//     position >= duration > 0) → POST play_ended on the open row.
//   - pagehide with a live row → navigator.sendBeacon a play_ended with
//     the last position. The server's rule still classifies skip-vs-not.
//
// The skip-vs-ended call is the server's, as on Android: a client-side
// "within 3s of duration" rule would leave the server's threshold dead and
// treat every "next" tap as a skip even after most of the track played.

// listenKey names the listen under way: the track and the store's listen
// count, or null with nothing current.
function listenKey(): string | null {
  const tid = player.current?.id;
  return tid ? `${tid}#${player.listen}` : null;
}

export function useEventsDispatcher(): void {
  let openPlayEventId: string | null = null;
  let openKey: string | null = null;
  // pendingKey is the listen whose play_started is in flight. A stall or a
  // pause while it is out re-enters 'playing', and without it each re-entry
  // would post another play_started, the first then closing as a skip.
  let pendingKey: string | null = null;
  // openLastPositionMs tracks the *open row's* listen and is updated ONLY
  // while that listen is current — so a track change or a repeat (which
  // synchronously resets the store's position to 0) can't clobber it before
  // the close branch reads it. The pagehide + natural-end branches can read
  // player.position directly because their current listen is still the open
  // one at fire time.
  let openLastPositionMs = 0;
  let prevKey: string | null = null;
  let prevState: string | null = null;
  const clientId = getOrCreateClientId();

  $effect(() => {
    const position = player.position;
    if (openKey && listenKey() === openKey) {
      openLastPositionMs = Math.round(position * 1000);
    }
  });

  // Main state machine. Reacts only to (current listen, state) transitions.
  $effect(() => {
    const s = player.state;
    const key = listenKey();
    const tid = player.current?.id ?? null;

    // Listen changed: close the prior open row. Always send play_ended
    // with the actual position played; the server's skip rule decides
    // whether to flag was_skipped.
    if (key !== prevKey && openPlayEventId) {
      const id = openPlayEventId;
      const dur = openLastPositionMs;
      openPlayEventId = null;
      openKey = null;
      openLastPositionMs = 0;
      api.post<EventOkResponse>('/api/events', {
        type: 'play_ended',
        play_event_id: id,
        duration_played_ms: dur
      }).catch(() => {});
    }

    // Entered playing for a new listen (no open or pending row for it yet).
    if (tid && key && s === 'playing' && openKey !== key && pendingKey !== key) {
      void startNew(tid, key);
    }

    // Natural end: state went playing -> paused while at/past duration.
    if (
      prevState === 'playing' &&
      s === 'paused' &&
      openPlayEventId &&
      player.duration > 0 &&
      player.position >= player.duration
    ) {
      const id = openPlayEventId;
      const dur = Math.round(player.position * 1000);
      openPlayEventId = null;
      openKey = null;
      openLastPositionMs = 0;
      api.post<EventOkResponse>('/api/events', {
        type: 'play_ended',
        play_event_id: id,
        duration_played_ms: dur
      }).catch(() => {});
    }

    prevKey = key;
    prevState = s;
  });

  // Page close: sendBeacon a play_ended if an open play exists. The
  // server's skip rule decides classification from the duration we
  // actually played. Reads player.position directly rather than the
  // tracked lastPositionMs — the open track is still current at
  // pagehide time so the live read gives the freshest value, and the
  // $effect-tracked path isn't reliably reached in test fixtures.
  if (typeof window !== 'undefined') {
    const onPageHide = () => {
      if (!openPlayEventId) return;
      const posMs = Math.round(player.position * 1000);
      const payload = JSON.stringify({
        type: 'play_ended',
        play_event_id: openPlayEventId,
        duration_played_ms: posMs
      });
      navigator.sendBeacon('/api/events', new Blob([payload], { type: 'application/json' }));
    };
    window.addEventListener('pagehide', onPageHide);
  }

  async function startNew(trackId: string, key: string): Promise<void> {
    pendingKey = key;
    try {
      const res = await api.post<PlayStartedResponse>('/api/events', {
        type: 'play_started',
        track_id: trackId,
        client_id: clientId,
        // Tag the play with the system playlist it came from
        // (null for library / user-playlist / radio) so the server
        // can advance that playlist's rotation.
        source: player.queueSource ?? undefined,
        // Device class for context conditioning. The web app is a
        // browser session, so it reports 'web'.
        device_class: 'web'
      });
      // The user may have moved on by the time the response arrives. Adopt
      // the id while this listen is still current, whether it is playing,
      // buffering or paused: it is the same listen either way. A listen
      // that has ended leaves its row to the server, which closes it when
      // the next play starts.
      if (listenKey() === key) {
        openPlayEventId = res.play_event_id;
        openKey = key;
      }
    } catch {
      // Best-effort; a missed event is acceptable.
    } finally {
      if (pendingKey === key) pendingKey = null;
    }
  }
}
