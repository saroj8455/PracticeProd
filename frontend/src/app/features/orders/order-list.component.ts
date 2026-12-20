import { Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { CurrencyPipe, DatePipe, DecimalPipe, TitleCasePipe } from '@angular/common';
import { ActivatedRoute, ParamMap, Router, RouterLink } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { MatTableModule } from '@angular/material/table';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatSortModule, Sort } from '@angular/material/sort';
import { MatChipsModule } from '@angular/material/chips';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { BehaviorSubject, catchError, combineLatest, map, of, switchMap, tap } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { ORDER_STATUSES, OrderQuery, OrderStatus, OrderSummary, PageResponse, SortDirection, SortField } from '../../core/api.models';
import { errorMessage } from '../../core/error.interceptor';
import { StatusChipComponent } from '../../shared/status-chip.component';
import { isHandsetSignal } from '../../core/layout';
import { PageHeaderComponent } from '../../shared/page-header.component';
import { AvatarComponent } from '../../shared/avatar.component';

const SORT_FIELDS: SortField[] = ['id', 'createdAt', 'total', 'status'];
const PAGE_SIZES = [10, 20, 50, 100];

/**
 * Server-side paged / sorted / filtered order list. The URL query string is the single source of
 * truth (?status=PAID&page=2&size=20&sort=total&direction=asc): refresh, back button and shared links all work.
 * switchMap cancels the previous request when the query changes, so stale responses never win (P197).
 */
@Component({
  selector: 'app-order-list',
  standalone: true,
  imports: [MatTableModule, MatPaginatorModule, MatSortModule, MatChipsModule,
            MatProgressBarModule, MatCardModule, MatIconModule, MatButtonModule, RouterLink,
            CurrencyPipe, DatePipe, DecimalPipe, TitleCasePipe, StatusChipComponent, PageHeaderComponent, AvatarComponent],
  templateUrl: './order-list.component.html',
  styleUrl: './order-list.component.scss',
})
export class OrderListComponent {
  private readonly api = inject(ApiService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  readonly statuses = ORDER_STATUSES;
  readonly pageSizes = PAGE_SIZES;
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);

  readonly isHandset = isHandsetSignal();

  readonly columns = computed(() => this.isHandset()
    ? ['id', 'status', 'total']            // phones: customer name is shown under the order number
    : ['id', 'createdAt', 'customer', 'status', 'total']);

  readonly skeletonRows = Array.from({ length: 8 }, (_, i) => i);

  readonly query = toSignal(this.route.queryParamMap.pipe(map(toQuery)), { requireSync: true });

  private readonly reload$ = new BehaviorSubject<void>(undefined);

  readonly result = toSignal(
    combineLatest([this.route.queryParamMap.pipe(map(toQuery)), this.reload$]).pipe(
      map(([q]) => q),
      tap(() => { this.loading.set(true); this.error.set(null); }),
      switchMap(q => this.api.orders(q).pipe(
        catchError((e: HttpErrorResponse) => { this.error.set(errorMessage(e)); return of(null); }),
      )),
      tap(() => this.loading.set(false)),
    ),
    { initialValue: null as PageResponse<OrderSummary> | null });

  onStatus(status: OrderStatus | null | undefined): void {
    this.navigate({ status: status ?? null, page: 0 });
  }

  onSort(sort: Sort): void {
    const active = sort.direction ? sort.active : 'id';
    this.navigate({ sort: active, direction: sort.direction || 'desc', page: 0 });
  }

  onPage(e: PageEvent): void {
    this.navigate({ page: e.pageIndex, size: e.pageSize });
  }

  retry(): void {
    this.reload$.next();
  }

  open(row: OrderSummary): void {
    this.router.navigate(['/orders', row.id]);
  }

  private navigate(params: Record<string, string | number | null>): void {
    this.router.navigate([], { relativeTo: this.route, queryParams: params, queryParamsHandling: 'merge' });
  }
}

/** Parses and sanitises the query string (bad values fall back to defaults instead of breaking). */
export function toQuery(p: ParamMap): OrderQuery {
  const status = p.get('status') as OrderStatus | null;
  const sort = p.get('sort') as SortField | null;
  const size = Number(p.get('size'));
  const page = Number(p.get('page'));
  return {
    status: status && ORDER_STATUSES.includes(status) ? status : null,
    page: Number.isInteger(page) && page >= 0 ? page : 0,
    size: PAGE_SIZES.includes(size) ? size : 20,
    sort: sort && SORT_FIELDS.includes(sort) ? sort : 'id',
    direction: (p.get('direction') === 'asc' ? 'asc' : 'desc') as SortDirection,
  };
}
