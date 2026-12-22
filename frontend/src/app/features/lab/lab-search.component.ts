import { Component, DestroyRef, OnInit, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { CurrencyPipe, DecimalPipe, KeyValuePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { concatMap, finalize, from, tap } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { errorMessage } from '../../core/error.interceptor';
import { LabMode, SearchProblem, SearchRun } from '../../core/lab';

/** E01 / E02 / E04: one search box, answered by the broken and the fixed version side by side. */
@Component({
  selector: 'app-lab-search',
  standalone: true,
  imports: [MatCardModule, MatButtonModule, MatIconModule, MatFormFieldModule, MatInputModule, MatProgressBarModule,
            MatTooltipModule, RouterLink, CurrencyPipe, DecimalPipe, KeyValuePipe],
  templateUrl: './lab-search.component.html',
  styleUrls: ['./lab-columns.scss', './lab-search.component.scss'],
})
export class LabSearchComponent implements OnInit {
  private readonly api = inject(ApiService);
  private readonly destroyRef = inject(DestroyRef);

  readonly problem = input.required<SearchProblem>();
  readonly modes: LabMode[] = ['broken', 'fixed'];
  readonly query = signal('');
  readonly results = signal<Partial<Record<LabMode, SearchRun>>>({});
  readonly running = signal(false);
  readonly error = signal<string | null>(null);
  /** keeps facet groups in the server's order (KeyValuePipe sorts by key otherwise) */
  readonly asIs = () => 0;

  ngOnInit(): void { this.query.set(this.problem().presets[0] ?? ''); }

  search(text = this.query()): void {
    const q = text.trim();
    if (!q && !this.problem().facets) return;
    this.query.set(text);
    this.error.set(null);
    this.running.set(true);
    // one after the other, so the two timings don't disturb each other
    from(this.modes).pipe(
      concatMap(mode => this.api.labSearch(this.problem().id, q, mode).pipe(
        tap(r => this.results.update(all => ({ ...all, [mode]: r }))))),
      finalize(() => this.running.set(false)),
      takeUntilDestroyed(this.destroyRef),
    ).subscribe({ error: e => this.error.set(errorMessage(e)) });
  }

  /** green = found something (and for E01/E04 also faster); red = found nothing or slower */
  better(mode: LabMode): boolean | null {
    const r = this.results(), b = r.broken, f = r.fixed;
    if (!b || !f) return null;
    if (this.problem().id === 'E02') return mode === 'fixed' ? f.total > 0 : b.total > 0 && b.total >= f.total;
    if (this.problem().id === 'E05') return (r[mode]?.note ?? '').includes('position 1');   // the best seller comes first
    return mode === 'fixed' ? f.millis <= b.millis : b.millis < f.millis;
  }
}
