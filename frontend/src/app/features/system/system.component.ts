import { Component, DestroyRef, OnInit, VERSION, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { MatTooltipModule } from '@angular/material/tooltip';
import { ApiService } from '../../core/api.service';
import { Ping } from '../../core/api.models';
import { APP_ENV } from '../../core/env';
import { toolLinks } from '../../core/tools';
import { errorMessage } from '../../core/error.interceptor';
import { PageHeaderComponent } from '../../shared/page-header.component';

/** Connectivity check: backend /api/ping (with round-trip time), frontend runtime config, local tools. */
@Component({
  selector: 'app-system',
  standalone: true,
  imports: [MatCardModule, MatIconModule, MatButtonModule, MatTooltipModule, DatePipe, PageHeaderComponent],
  templateUrl: './system.component.html',
  styleUrl: './system.component.scss',
})
export class SystemComponent implements OnInit {
  private readonly api = inject(ApiService);
  private readonly destroyRef = inject(DestroyRef);

  readonly env = APP_ENV;
  readonly tools = toolLinks();
  readonly angularVersion = VERSION.full;
  readonly browserZone = Intl.DateTimeFormat().resolvedOptions().timeZone;
  readonly ping = signal<Ping | null>(null);
  readonly error = signal<string | null>(null);
  readonly rtt = signal(0);
  readonly checkedAt = signal<Date | null>(null);

  ngOnInit(): void {
    this.check();
  }

  check(): void {
    this.ping.set(null);
    this.error.set(null);
    const started = performance.now();
    this.api.ping().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: p => { this.rtt.set(Math.round(performance.now() - started)); this.ping.set(p); this.checkedAt.set(new Date()); },
      error: (e: HttpErrorResponse) => { this.error.set(errorMessage(e)); this.checkedAt.set(new Date()); },
    });
  }
}
