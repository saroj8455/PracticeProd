import { Injectable, inject } from '@angular/core';
import { Observable, map, shareReplay } from 'rxjs';
import { ApiService } from './api.service';
import { Guide, TRACKS, Track, TrackerRow, parseGuide, parseTracker } from './practice';

/**
 * Loads and parses the practice files once per page load and shares the result between the
 * tracker, guide and problem pages, one cache per track. A failed load isn't cached, so a retry fetches again.
 */
@Injectable({ providedIn: 'root' })
export class PracticeStore {
  private readonly api = inject(ApiService);
  private readonly trackers = new Map<Track['key'], Observable<TrackerRow[]>>();
  private readonly guides = new Map<Track['key'], Observable<Guide>>();

  tracker(track: Track = TRACKS.core): Observable<TrackerRow[]> {
    return this.cached(this.trackers, track.key, () => this.api.referenceFile(track.trackerFile).pipe(map(parseTracker)));
  }

  guide(track: Track = TRACKS.core): Observable<Guide> {
    return this.cached(this.guides, track.key, () => this.api.referenceFile(track.guideFile).pipe(map(parseGuide)));
  }

  /** Drop the cache (Refresh button): picks up edits to the files without reloading the app. */
  reset(): void { this.trackers.clear(); this.guides.clear(); }

  private cached<T>(cache: Map<Track['key'], Observable<T>>, key: Track['key'], load: () => Observable<T>): Observable<T> {
    let hit = cache.get(key);
    if (!hit) {
      const source = load();
      hit = new Observable<T>(sub => source.subscribe({
        next: v => sub.next(v), complete: () => sub.complete(),
        error: e => { cache.delete(key); sub.error(e); },
      })).pipe(shareReplay({ bufferSize: 1, refCount: false }));
      cache.set(key, hit);
    }
    return hit;
  }
}
