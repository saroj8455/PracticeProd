import { Component, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { DecimalPipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatTooltipModule } from '@angular/material/tooltip';
import { EMPTY, Subject, catchError, concatMap, debounceTime, distinctUntilChanged, filter, switchMap, tap } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { errorMessage } from '../../core/error.interceptor';
import { LabMode, Suggestions } from '../../core/lab';

interface Lane { requests: number; totalMs: number; last: Suggestions | null; }

/**
 * E03: type once, both versions suggest.
 * Broken: a request on every key press, queued one after another (suggestions lag behind the typing).
 * Fixed: 250 ms debounce + switchMap (stale requests cancelled), answered by a search_as_you_type field.
 */
@Component({
  selector: 'app-lab-autocomplete',
  standalone: true,
  imports: [MatCardModule, MatButtonModule, MatIconModule, MatFormFieldModule, MatInputModule, MatTooltipModule, RouterLink, DecimalPipe],
  templateUrl: './lab-autocomplete.component.html',
  styleUrls: ['./lab-columns.scss', './lab-autocomplete.component.scss'],
})
export class LabAutocompleteComponent {
  private readonly api = inject(ApiService);
  private readonly keys$ = new Subject<string>();

  readonly modes: LabMode[] = ['broken', 'fixed'];
  readonly lanes = signal<Record<LabMode, Lane>>({ broken: this.lane(), fixed: this.lane() });
  readonly keystrokes = signal(0);
  readonly error = signal<string | null>(null);

  constructor() {
    const typed$ = this.keys$.pipe(filter(q => q.trim().length > 0));
    typed$.pipe(
      tap(() => this.count('broken')),
      concatMap(q => this.ask(q, 'broken')),
      takeUntilDestroyed(),
    ).subscribe(r => this.answer('broken', r));
    typed$.pipe(
      debounceTime(250), distinctUntilChanged(),
      tap(() => this.count('fixed')),
      switchMap(q => this.ask(q, 'fixed')),
      takeUntilDestroyed(),
    ).subscribe(r => this.answer('fixed', r));
  }

  type(value: string): void {
    this.keystrokes.update(n => n + 1);
    this.keys$.next(value);
  }

  reset(input: HTMLInputElement): void {
    input.value = '';
    this.keystrokes.set(0);
    this.error.set(null);
    this.lanes.set({ broken: this.lane(), fixed: this.lane() });
  }

  average(l: Lane): number { return l.last ? l.totalMs / Math.max(1, l.requests) : 0; }

  private ask(q: string, mode: LabMode) {
    return this.api.labSuggest(q, mode).pipe(catchError(e => { this.error.set(errorMessage(e)); return EMPTY; }));
  }

  private count(mode: LabMode): void {
    this.lanes.update(all => ({ ...all, [mode]: { ...all[mode], requests: all[mode].requests + 1 } }));
  }

  private answer(mode: LabMode, r: Suggestions): void {
    this.lanes.update(all => ({ ...all, [mode]: { ...all[mode], totalMs: all[mode].totalMs + r.millis, last: r } }));
  }

  private lane(): Lane { return { requests: 0, totalMs: 0, last: null }; }
}
