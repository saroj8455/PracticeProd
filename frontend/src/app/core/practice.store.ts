import { Injectable, inject } from '@angular/core';
import { Observable, map, shareReplay } from 'rxjs';
import { ApiService } from './api.service';
import { Guide, TrackerRow, parseGuide, parseTracker } from './practice';

/**
 * Loads and parses the practice files once per page load and shares the result between the
 * tracker, guide and problem pages. A failed load isn't cached, so a retry fetches again.
 */
@Injectable({ providedIn: 'root' })
export class PracticeStore {
  private readonly api = inject(ApiService);
  private tracker$?: Observable<TrackerRow[]>;
  private guide$?: Observable<Guide>;

  tracker(): Observable<TrackerRow[]> {
    return this.tracker$ ??= this.cache(this.api.referenceFile('practice-tracker.csv').pipe(map(parseTracker)),
      () => this.tracker$ = undefined);
  }

  guide(): Observable<Guide> {
    return this.guide$ ??= this.cache(this.api.referenceFile('practice-guide.md').pipe(map(parseGuide)),
      () => this.guide$ = undefined);
  }

  /** Drop the cache (Refresh button): picks up edits to the files without reloading the app. */
  reset(): void { this.tracker$ = undefined; this.guide$ = undefined; }

  private cache<T>(source: Observable<T>, onError: () => void): Observable<T> {
    return new Observable<T>(sub => source.subscribe({
      next: v => sub.next(v), complete: () => sub.complete(),
      error: e => { onError(); sub.error(e); },
    })).pipe(shareReplay({ bufferSize: 1, refCount: false }));
  }
}
