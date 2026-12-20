import { Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { Clipboard } from '@angular/cdk/clipboard';
import { DatePipe, DecimalPipe, PercentPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatSelectModule } from '@angular/material/select';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';
import { BehaviorSubject, catchError, map, of, switchMap, tap } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { errorMessage } from '../../core/error.interceptor';
import { isHandsetSignal } from '../../core/layout';
import { LoadTestRun, compareRuns, defaultPair, formatSeconds, parseRuns } from '../../core/load-tests';
import { toolLinks } from '../../core/tools';
import { PageHeaderComponent } from '../../shared/page-header.component';

/** /load-tests: k6 runs stored in Prometheus, with a before/after comparison (?before=&after= in the URL). */
@Component({
  selector: 'app-load-tests',
  standalone: true,
  imports: [MatButtonModule, MatCardModule, MatFormFieldModule, MatIconModule, MatSelectModule, MatTableModule,
            MatTooltipModule, DatePipe, DecimalPipe, PercentPipe, PageHeaderComponent],
  templateUrl: './load-tests.component.html',
  styleUrl: './load-tests.component.scss',
})
export class LoadTestsComponent {
  private readonly api = inject(ApiService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly clipboard = inject(Clipboard);
  private readonly snackBar = inject(MatSnackBar);

  readonly isHandset = isHandsetSignal();
  readonly time = formatSeconds;
  readonly grafana = toolLinks().find(t => t.label === 'Grafana');
  readonly commands = [
    { label: 'Try it now: base API with 20 users', text: 'docker compose run --rm -e K6_VUS=20 k6 run smoke.js' },
    { label: 'Before the fix', text: 'docker compose run --rm -e TEST_ID=p001-before k6 run p001.js' },
    { label: 'After the fix', text: 'docker compose run --rm -e TEST_ID=p001-after k6 run p001.js' },
  ];

  readonly runColumns = computed(() => this.isHandset()
    ? ['id', 'p95', 'failed'] : ['id', 'when', 'users', 'requests', 'rate', 'p95', 'failed']);
  readonly compareColumns = computed(() => this.isHandset()
    ? ['name', 'p95', 'change'] : ['name', 'p50', 'p95', 'change', 'failed']);

  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  private readonly reload$ = new BehaviorSubject<void>(undefined);

  readonly runs = toSignal(this.reload$.pipe(
    tap(() => { this.loading.set(true); this.error.set(null); }),
    switchMap(() => this.api.loadTestMetrics().pipe(map(parseRuns), catchError((e: HttpErrorResponse) => {
      this.error.set(errorMessage(e)); return of<LoadTestRun[]>([]);
    }))),
    tap(() => this.loading.set(false))), { initialValue: [] as LoadTestRun[] });

  private readonly params = toSignal(this.route.queryParamMap, { requireSync: true });
  readonly before = computed(() => this.pick('before'));
  readonly after = computed(() => this.pick('after'));
  readonly comparison = computed(() => compareRuns(this.before(), this.after()));

  /** the run named in the URL if it exists, otherwise the default pair */
  private pick(side: 'before' | 'after'): LoadTestRun | null {
    const find = (id: string | null) => this.runs().find(r => r.id === id) ?? null;
    return find(this.params().get(side)) ?? find(defaultPair(this.runs())[side]);
  }

  select(side: 'before' | 'after', id: string): void {
    // write both sides, so a saved link keeps showing the same comparison when newer runs arrive
    const queryParams = { before: this.before()?.id, after: this.after()?.id, [side]: id };
    this.router.navigate([], { relativeTo: this.route, queryParams });
  }

  refresh(): void { this.reload$.next(); }

  copy(text: string): void {
    const ok = this.clipboard.copy(text);
    this.snackBar.open(ok ? 'Command copied' : 'Could not copy the command', undefined, { duration: 2000 });
  }
}
