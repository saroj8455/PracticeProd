import { Component, computed, inject, input, signal } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { MatTooltipModule } from '@angular/material/tooltip';
import { catchError, combineLatest, map, of, switchMap, tap } from 'rxjs';
import { PracticeStore } from '../../core/practice.store';
import { GuideProblem, TrackerRow, sectionize, trackOf } from '../../core/practice';
import { errorMessage } from '../../core/error.interceptor';
import { MarkdownComponent } from '../../shared/markdown.component';
import { StatusChipComponent } from '../../shared/status-chip.component';

interface ProblemView { problem: GuideProblem | null; row: TrackerRow | null; prev: string | null; next: string | null; }

/** /practice/P061 or /redis-es/R01: one problem from its track's guide, plus its tracker row, with previous/next navigation. */
@Component({
  selector: 'app-practice-problem',
  standalone: true,
  imports: [MatCardModule, MatIconModule, MatButtonModule, MatTooltipModule, RouterLink, MarkdownComponent, StatusChipComponent],
  templateUrl: './practice-problem.component.html',
  styleUrl: './practice-problem.component.scss',
})
export class PracticeProblemComponent {
  private readonly store = inject(PracticeStore);

  /** route param, bound by withComponentInputBinding */
  readonly id = input.required<string>();
  readonly problemId = computed(() => this.id().trim().toUpperCase());
  /** the id decides the track, so /practice/R01 still finds R01 */
  readonly track = computed(() => trackOf(this.problemId()));

  readonly loading = signal(true);
  readonly error = signal<string | null>(null);

  readonly view = toSignal(toObservable(this.problemId).pipe(
    tap(() => { this.loading.set(true); this.error.set(null); }),
    switchMap(id => combineLatest([this.store.guide(trackOf(id)), this.store.tracker(trackOf(id))]).pipe(
      map(([guide, rows]): ProblemView => {
        const all = guide.categories.flatMap(c => c.problems);
        const i = all.findIndex(p => p.id === id);
        return { problem: all[i] ?? null, row: rows.find(r => r.id === id) ?? null,
                 prev: i > 0 ? all[i - 1].id : null, next: i >= 0 && i < all.length - 1 ? all[i + 1].id : null };
      }),
      catchError((e: HttpErrorResponse) => { this.error.set(errorMessage(e)); return of(null); }))),
    tap(() => this.loading.set(false))), { initialValue: null });

  readonly body = computed(() => sectionize(this.view()?.problem?.markdown ?? ''));

  /** branch names as the workflow prescribes: pNNN-<slug>-broken / -fixed */
  readonly branchSlug = computed(() => {
    const p = this.view()?.problem;
    if (!p) return '';
    const slug = p.title.toLowerCase().replace(/\+/g, ' plus ').replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '').split('-').slice(0, 4).join('-');
    return `${p.id.toLowerCase()}-${slug}`;
  });
}
