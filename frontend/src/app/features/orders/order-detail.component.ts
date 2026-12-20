import { Component, DestroyRef, OnInit, computed, inject, input, numberAttribute, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { CurrencyPipe, DatePipe, TitleCasePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { MatCardModule } from '@angular/material/card';
import { MatTableModule } from '@angular/material/table';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { MatTooltipModule } from '@angular/material/tooltip';
import { ApiService } from '../../core/api.service';
import { OrderDetail, OrderStatus } from '../../core/api.models';
import { errorMessage } from '../../core/error.interceptor';
import { isHandsetSignal } from '../../core/layout';
import { StatusChipComponent } from '../../shared/status-chip.component';
import { AvatarComponent } from '../../shared/avatar.component';

interface Step { label: string; icon: string; state: 'done' | 'current' | 'todo'; }

const FLOW: { status: OrderStatus; label: string; icon: string }[] = [
  { status: 'NEW', label: 'Placed', icon: 'shopping_cart' },
  { status: 'PAID', label: 'Paid', icon: 'payments' },
  { status: 'SHIPPED', label: 'Shipped', icon: 'local_shipping' },
  { status: 'DELIVERED', label: 'Delivered', icon: 'home' },
];

/** How far along the normal flow the current status is (PENDING_PAYMENT sits between Placed and Paid). */
export function progressSteps(status: OrderStatus): Step[] {
  const reached = status === 'PENDING_PAYMENT' ? 0 : FLOW.findIndex(f => f.status === status);
  return FLOW.map((f, i) => ({
    label: f.label, icon: f.icon,
    state: i < reached ? 'done' : i === reached ? (status === 'DELIVERED' ? 'done' : 'current') : 'todo',
  }));
}

@Component({
  selector: 'app-order-detail',
  standalone: true,
  imports: [MatCardModule, MatTableModule, MatIconModule, MatButtonModule, MatTooltipModule, RouterLink,
            CurrencyPipe, DatePipe, TitleCasePipe, StatusChipComponent, AvatarComponent],
  templateUrl: './order-detail.component.html',
  styleUrl: './order-detail.component.scss',
})
export class OrderDetailComponent implements OnInit {
  private readonly api = inject(ApiService);
  private readonly destroyRef = inject(DestroyRef);

  /** Bound from the route param :id (withComponentInputBinding). */
  readonly id = input.required({ transform: numberAttribute });

  readonly order = signal<OrderDetail | null>(null);
  readonly loading = signal(true);
  readonly error = signal<string | null>(null);

  private readonly isHandset = isHandsetSignal();
  readonly itemColumns = computed(() => this.isHandset()
    ? ['product', 'quantity', 'lineTotal']
    : ['product', 'quantity', 'unitPrice', 'lineTotal']);

  readonly steps = computed(() => { const o = this.order(); return o ? progressSteps(o.status) : []; });
  readonly units = computed(() => this.order()?.items.reduce((n, i) => n + i.quantity, 0) ?? 0);

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.api.order(this.id()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: o => { this.order.set(o); this.loading.set(false); },
      error: (e: HttpErrorResponse) => { this.error.set(errorMessage(e)); this.loading.set(false); },
    });
  }
}
