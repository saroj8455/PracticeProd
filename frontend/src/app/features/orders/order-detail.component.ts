import { Component, DestroyRef, OnInit, computed, inject, input, numberAttribute, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { CurrencyPipe, DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { MatCardModule } from '@angular/material/card';
import { MatTableModule } from '@angular/material/table';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatDividerModule } from '@angular/material/divider';
import { ApiService } from '../../core/api.service';
import { OrderDetail } from '../../core/api.models';
import { errorMessage } from '../../core/error.interceptor';
import { StatusChipComponent } from '../../shared/status-chip.component';
import { isHandsetSignal } from '../../core/layout';

@Component({
  selector: 'app-order-detail',
  standalone: true,
  imports: [MatCardModule, MatTableModule, MatIconModule, MatButtonModule, MatProgressBarModule,
            MatDividerModule, RouterLink, CurrencyPipe, DatePipe, StatusChipComponent],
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
