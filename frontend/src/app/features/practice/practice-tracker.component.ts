import { Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, ParamMap, Router, RouterLink } from '@angular/router';
import { MatCardModule } from '@angular/material/card';
import { MatTableModule } from '@angular/material/table';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { MatTooltipModule } from '@angular/material/tooltip';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { BehaviorSubject, catchError, map, of, switchMap, tap } from 'rxjs';
import { PracticeStore } from '../../core/practice.store';
import { TRACKS, Track, TrackerRow, isDone, statusKey, summarize } from '../../core/practice';
import { errorMessage } from '../../core/error.interceptor';
import { isHandsetSignal } from '../../core/layout';
import { PageHeaderComponent } from '../../shared/page-header.component';
import { StatusChipComponent } from '../../shared/status-chip.component';

export interface TrackerFilter { q: string; category: string; difficulty: string; env: string; status: string; }

/** URL query string -> filter (unknown keys ignored; the URL is the single source of truth, like the order list). */
export function toFilter(p: ParamMap): TrackerFilter {
  const v = (k: string) => (p.get(k) ?? '').trim();
  return { q: v('q'), category: v('category'), difficulty: v('difficulty'), env: v('env'), status: v('status') };
}

export function applyFilter(rows: TrackerRow[], f: TrackerFilter): TrackerRow[] {
  const q = f.q.toLowerCase();
  return rows.filter(r =>
    (!q || r.id.toLowerCase().includes(q) || r.problem.toLowerCase().includes(q) || r.category.toLowerCase().includes(q))
    && (!f.category || r.category === f.category)
    && (!f.difficulty || r.difficulty === f.difficulty)
    && (!f.env || r.env === f.env)
    && (!f.status || statusKey(r.status) === statusKey(f.status)));
}

interface CategoryProgress { name: string; total: number; done: number; inProgress: number; }

/**
 * /practice and /redis-es: progress summary and the filterable list of one track's problems
 * (docs/reference/practice-tracker.csv or redis-es-tracker.csv; the route's data.track picks it).
 */
@Component({
  selector: 'app-practice-tracker',
  standalone: true,
  imports: [MatCardModule, MatTableModule, MatFormFieldModule, MatInputModule, MatSelectModule, MatIconModule,
            MatButtonModule, MatProgressBarModule, MatTooltipModule, RouterLink, PageHeaderComponent, StatusChipComponent],
  templateUrl: './practice-tracker.component.html',
  styleUrl: './practice-tracker.component.scss',
})
export class PracticeTrackerComponent {
  private readonly store = inject(PracticeStore);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  readonly track: Track = TRACKS[this.route.snapshot.data['track'] as Track['key']] ?? TRACKS.core;
  readonly isHandset = isHandsetSignal();
  readonly columns = computed(() => this.isHandset()
    ? ['id', 'problem', 'status']
    : ['id', 'problem', 'env', 'difficulty', 'status', 'result']);
  readonly difficulties = ['Easy', 'Medium', 'Hard'];
  readonly envs = ['Prod', 'Dev'];
  readonly statuses = ['Not started', 'In progress', 'Done'];
  readonly skeletonRows = Array.from({ length: 8 }, (_, i) => i);

  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  readonly rows = toSignal(this.reload$.pipe(
    tap(() => { this.loading.set(true); this.error.set(null); }),
    switchMap(() => this.store.tracker(this.track).pipe(catchError((e: HttpErrorResponse) => {
      this.error.set(errorMessage(e)); return of<TrackerRow[] | null>(null);
    }))),
    tap(() => this.loading.set(false))), { initialValue: null });

  readonly filter = toSignal(this.route.queryParamMap.pipe(map(toFilter)), { requireSync: true });
  readonly filtered = computed(() => applyFilter(this.rows() ?? [], this.filter()));
  readonly filtering = computed(() => Object.values(this.filter()).some(Boolean));
  readonly summary = computed(() => summarize(this.rows() ?? []));
  readonly categories = computed<CategoryProgress[]>(() => {
    const byName = new Map<string, CategoryProgress>();
    for (const r of this.rows() ?? []) {
      const c = byName.get(r.category) ?? { name: r.category, total: 0, done: 0, inProgress: 0 };
      c.total++;
      if (isDone(r.status)) c.done++;
      else if (statusKey(r.status) === 'in-progress') c.inProgress++;
      byName.set(r.category, c);
    }
    return [...byName.values()];
  });

  setFilter(patch: Partial<TrackerFilter>): void {
    const next = { ...this.filter(), ...patch };
    const queryParams = Object.fromEntries(Object.entries(next).map(([k, v]) => [k, v || null]));
    this.router.navigate([], { relativeTo: this.route, queryParams, replaceUrl: 'q' in patch });
  }

  clear(): void { this.router.navigate([], { relativeTo: this.route, queryParams: {} }); }

  refresh(): void { this.store.reset(); this.reload$.next(); }

  open(row: TrackerRow): void { this.router.navigate([this.track.trackerPath, row.id]); }

  percent(part: number, total: number): number { return total ? Math.round((part / total) * 100) : 0; }
}
