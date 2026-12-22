import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { DecimalPipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { Subscription, timer } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { errorMessage } from '../../core/error.interceptor';
import { ES_OPS_PROBLEMS, ES_RUN_PROBLEMS, LabStatus, ORDER_PROBLEMS, REDIS_PROBLEMS, SEARCH_PROBLEMS } from '../../core/lab';
import { PageHeaderComponent } from '../../shared/page-header.component';
import { LabRunCardComponent } from './lab-run-card.component';
import { LabSearchComponent } from './lab-search.component';
import { LabAutocompleteComponent } from './lab-autocomplete.component';

/**
 * /redis-es-lab: run the broken and the fixed version of each Redis / Elasticsearch problem side by side,
 * on the project's real data (branch redis-es-lab only).
 */
@Component({
  selector: 'app-lab',
  standalone: true,
  imports: [MatCardModule, MatButtonModule, MatIconModule, MatProgressBarModule, RouterLink, DecimalPipe,
            PageHeaderComponent, LabRunCardComponent, LabSearchComponent, LabAutocompleteComponent],
  templateUrl: './lab.component.html',
  styleUrl: './lab.component.scss',
})
export class LabComponent {
  private readonly api = inject(ApiService);
  private readonly destroyRef = inject(DestroyRef);
  private poll?: Subscription;

  readonly redisProblems = REDIS_PROBLEMS;
  readonly searchProblems = SEARCH_PROBLEMS;
  readonly esRunProblems = ES_RUN_PROBLEMS;
  readonly esOpsProblems = ES_OPS_PROBLEMS;
  readonly orderProblems = ORDER_PROBLEMS;
  readonly status = signal<LabStatus | null>(null);
  readonly statusError = signal<string | null>(null);
  readonly starting = signal(false);

  readonly setup = computed(() => this.status()?.catalog.setup ?? null);
  readonly setupRunning = computed(() => this.setup()?.state === 'running');
  readonly searchReady = computed(() => {
    const s = this.status();
    return !!s && s.elasticsearch.up && s.catalog.indexed > 0 && !this.setupRunning();
  });
  readonly progress = computed(() => {
    const p = this.setup();
    return p && p.total ? Math.round((p.done / p.total) * 100) : 0;
  });

  readonly ordersSetup = computed(() => this.status()?.orders.setup ?? null);
  readonly ordersRunning = computed(() => this.ordersSetup()?.state === 'running');
  readonly ordersReady = computed(() => {
    const s = this.status();
    return !!s && s.elasticsearch.up && s.orders.orders > 0 && s.orders.audit > 0 && !this.ordersRunning();
  });
  readonly ordersProgress = computed(() => {
    const p = this.ordersSetup();
    return p && p.total ? Math.round((p.done / p.total) * 100) : 0;
  });

  constructor() { this.refresh(); }

  refresh(): void {
    this.api.labStatus().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: s => {
        this.status.set(s);
        this.statusError.set(null);
        // while the setup runs, check again every second
        this.poll?.unsubscribe();
        if (s.catalog.setup.state === 'running' || s.orders.setup.state === 'running') this.poll = timer(1000).pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.refresh());
      },
      error: e => this.statusError.set(errorMessage(e)),
    });
  }

  startOrdersSetup(): void {
    this.starting.set(true);
    this.api.labSetupOrders().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => { this.starting.set(false); this.refresh(); },
      error: e => { this.starting.set(false); this.statusError.set(errorMessage(e)); },
    });
  }

  startSetup(): void {
    this.starting.set(true);
    this.api.labSetupSearch().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => { this.starting.set(false); this.refresh(); },
      error: e => { this.starting.set(false); this.statusError.set(errorMessage(e)); },
    });
  }
}
