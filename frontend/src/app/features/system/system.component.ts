import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { MatListModule } from '@angular/material/list';
import { ApiService } from '../../core/api.service';
import { Ping } from '../../core/api.models';
import { APP_ENV } from '../../core/env';
import { errorMessage } from '../../core/error.interceptor';

/** Connectivity check: frontend runtime config + backend /api/ping, with round-trip time. */
@Component({
  selector: 'app-system',
  standalone: true,
  imports: [MatCardModule, MatIconModule, MatButtonModule, MatListModule, DatePipe],
  template: `
    <div class="d-flex align-items-center justify-content-between mb-3">
      <h1 class="mat-headline-small m-0">System</h1>
      <button mat-stroked-button (click)="check()"><mat-icon>sync</mat-icon> Check again</button>
    </div>
    <div class="sys-grid">
      <mat-card>
        <mat-card-header>
          <mat-icon mat-card-avatar [style.color]="ping() ? '#2e7d32' : error() ? '#c62828' : '#9e9e9e'">
            {{ ping() ? 'check_circle' : error() ? 'cancel' : 'hourglass_empty' }}
          </mat-icon>
          <mat-card-title>Backend API</mat-card-title>
          <mat-card-subtitle>{{ env.apiBaseUrl }}/ping</mat-card-subtitle>
        </mat-card-header>
        <mat-card-content class="pt-2">
          @if (ping(); as p) {
            <mat-list>
              <mat-list-item><span matListItemTitle>Status</span><span matListItemLine>{{ p.status }}</span></mat-list-item>
              <mat-list-item><span matListItemTitle>Application</span><span matListItemLine>{{ p.app }}</span></mat-list-item>
              <mat-list-item><span matListItemTitle>Server time</span><span matListItemLine>{{ p.serverTime | date:'dd MMM yyyy, HH:mm:ss' }} ({{ p.timezone }})</span></mat-list-item>
              <mat-list-item><span matListItemTitle>Round trip</span><span matListItemLine>{{ rtt() }} ms</span></mat-list-item>
            </mat-list>
          } @else if (error()) {
            <p class="m-0">{{ error() }}</p>
          } @else {
            <p class="m-0">Checking…</p>
          }
        </mat-card-content>
      </mat-card>
      <mat-card>
        <mat-card-header>
          <mat-icon mat-card-avatar>tune</mat-icon>
          <mat-card-title>Frontend config</mat-card-title>
          <mat-card-subtitle>assets/env.js (from the root .env)</mat-card-subtitle>
        </mat-card-header>
        <mat-card-content class="pt-2">
          <mat-list>
            <mat-list-item><span matListItemTitle>API base URL</span><span matListItemLine>{{ env.apiBaseUrl }}</span></mat-list-item>
            <mat-list-item><span matListItemTitle>Time zone</span><span matListItemLine>{{ env.timezone }}</span></mat-list-item>
            <mat-list-item><span matListItemTitle>Browser time zone</span><span matListItemLine>{{ browserZone }}</span></mat-list-item>
          </mat-list>
        </mat-card-content>
      </mat-card>
    </div>
  `,
  styles: [`.sys-grid { display: grid; gap: 16px; grid-template-columns: repeat(auto-fit, minmax(300px, 1fr)); }`],
})
export class SystemComponent implements OnInit {
  private readonly api = inject(ApiService);
  private readonly destroyRef = inject(DestroyRef);

  readonly env = APP_ENV;
  readonly browserZone = Intl.DateTimeFormat().resolvedOptions().timeZone;
  readonly ping = signal<Ping | null>(null);
  readonly error = signal<string | null>(null);
  readonly rtt = signal(0);

  ngOnInit(): void {
    this.check();
  }

  check(): void {
    this.ping.set(null);
    this.error.set(null);
    const started = performance.now();
    this.api.ping().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: p => { this.rtt.set(Math.round(performance.now() - started)); this.ping.set(p); },
      error: (e: HttpErrorResponse) => this.error.set(errorMessage(e)),
    });
  }
}
