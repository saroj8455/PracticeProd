import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { CurrencyPipe, DatePipe, DecimalPipe, PercentPipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { MatTooltipModule } from '@angular/material/tooltip';
import { forkJoin } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { DashboardStats, ORDER_STATUSES, OrderStatus, OrderSummary } from '../../core/api.models';
import { APP_ENV } from '../../core/env';
import { errorMessage } from '../../core/error.interceptor';
import { StatusChipComponent } from '../../shared/status-chip.component';
import { PageHeaderComponent } from '../../shared/page-header.component';
import { EllipsisTooltipDirective } from '../../shared/ellipsis-tooltip.directive';
import { AvatarComponent } from '../../shared/avatar.component';

/** Same hues as the .pp-status-* tokens in styles.scss (used for the donut gradient). */
export const STATUS_COLORS: Record<OrderStatus, string> = {
  NEW: '#2563EB', PENDING_PAYMENT: '#D97706', PAID: '#059669', SHIPPED: '#7C3AED', DELIVERED: '#0D9488', CANCELLED: '#DC2626',
};
const PAID_LIKE: OrderStatus[] = ['PAID', 'SHIPPED', 'DELIVERED'];

@Component({
  selector: 'app-dashboard',
  standalone: true,
  imports: [MatCardModule, MatIconModule, MatButtonModule, MatTooltipModule, RouterLink, CurrencyPipe, DatePipe, DecimalPipe, PercentPipe,
            StatusChipComponent, PageHeaderComponent, AvatarComponent, EllipsisTooltipDirective],
  templateUrl: './dashboard.component.html',
  styleUrl: './dashboard.component.scss',
})
export class DashboardComponent implements OnInit {
  private readonly api = inject(ApiService);
  private readonly destroyRef = inject(DestroyRef);

  readonly stats = signal<DashboardStats | null>(null);
  readonly recent = signal<OrderSummary[]>([]);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly updatedAt = signal<Date | null>(null);

  readonly greeting = greetingFor(APP_ENV.timezone);

  /** Indian short form so big totals fit a KPI card: 2,06,12,76,01,086 -> "₹20,612.76 Cr". Full value is in the tooltip. */
  compactInr(v: number): string {
    const fmt = (n: number) => n.toLocaleString('en-IN', { maximumFractionDigits: 2 });
    if (v >= 1e7) return `₹${fmt(v / 1e7)} Cr`;
    if (v >= 1e5) return `₹${fmt(v / 1e5)} L`;
    return `₹${fmt(v)}`;
  }

  readonly paidOrders = computed(() => {
    const s = this.stats();
    return s ? PAID_LIKE.reduce((n, k) => n + (s.ordersByStatus[k] ?? 0), 0) : 0;
  });
  readonly avgOrderValue = computed(() => {
    const s = this.stats();
    return s && this.paidOrders() ? s.revenue / this.paidOrders() : 0;
  });
  readonly deliveredShare = computed(() => {
    const s = this.stats();
    return s?.orders ? (s.ordersByStatus.DELIVERED ?? 0) / s.orders : 0;
  });
  readonly breakdown = computed(() => {
    const s = this.stats();
    if (!s) return [];
    return ORDER_STATUSES.map(status => ({
      status, color: STATUS_COLORS[status], count: s.ordersByStatus[status] ?? 0,
      share: s.orders ? (s.ordersByStatus[status] ?? 0) / s.orders : 0,
    }));
  });
  /** conic-gradient donut, no chart library needed */
  readonly donut = computed(() => {
    let acc = 0;
    const stops = this.breakdown().map(b => {
      const from = acc * 100; acc += b.share;
      return `${b.color} ${from.toFixed(2)}% ${(acc * 100).toFixed(2)}%`;
    });
    return stops.length ? `conic-gradient(${stops.join(', ')})` : '#EEF0F5';
  });
  readonly skeletonCards = [0, 1, 2, 3];

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.error.set(null);
    forkJoin({
      stats: this.api.dashboardStats(),
      recent: this.api.orders({ page: 0, size: 6, sort: 'id', direction: 'desc' }),
    }).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: ({ stats, recent }) => {
        this.stats.set(stats);
        this.recent.set(recent.content);
        this.updatedAt.set(new Date());
        this.loading.set(false);
      },
      error: (e: HttpErrorResponse) => { this.error.set(errorMessage(e)); this.loading.set(false); },
    });
  }
}

function greetingFor(timeZone: string): string {
  const hour = Number(new Intl.DateTimeFormat('en-US', { timeZone, hour: 'numeric', hourCycle: 'h23' }).format(new Date()));
  return hour < 12 ? 'Good morning' : hour < 17 ? 'Good afternoon' : 'Good evening';
}
