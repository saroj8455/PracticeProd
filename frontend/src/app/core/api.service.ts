import { HttpClient, HttpContext, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { APP_ENV } from './env';
import { LOAD_TEST_QUERY, PromResponse } from './load-tests';
import { SILENT_ERRORS } from './error.interceptor';
import { ReferenceFile } from './practice';
import { LabMode, LabRun, LabStatus, SearchRun, SetupProgress, Suggestions } from './lab';
import { DashboardStats, OrderDetail, OrderQuery, OrderSummary, PageResponse, Ping, SystemService } from './api.models';

@Injectable({ providedIn: 'root' })
export class ApiService {
  private readonly http = inject(HttpClient);
  private readonly base = APP_ENV.apiBaseUrl.replace(/\/$/, '');

  /** silent = background check: failures don't show a snackbar */
  systemServices(): Observable<SystemService[]> {
    return this.http.get<SystemService[]>(`${this.base}/system/services`, { context: new HttpContext().set(SILENT_ERRORS, true) });
  }

  ping(silent = false): Observable<Ping> {
    return this.http.get<Ping>(`${this.base}/ping`, { context: new HttpContext().set(SILENT_ERRORS, silent) });
  }

  dashboardStats(): Observable<DashboardStats> {
    return this.http.get<DashboardStats>(`${this.base}/dashboard/stats`);
  }

  orders(q: OrderQuery): Observable<PageResponse<OrderSummary>> {
    let params = new HttpParams()
      .set('page', q.page).set('size', q.size).set('sort', q.sort).set('direction', q.direction);
    if (q.status) params = params.set('status', q.status);
    return this.http.get<PageResponse<OrderSummary>>(`${this.base}/orders`, { params });
  }

  order(id: number): Observable<OrderDetail> {
    return this.http.get<OrderDetail>(`${this.base}/orders/${id}`);
  }

  // Redis & ES lab: the page shows errors itself (e.g. "Elasticsearch isn't running"), so no snackbars
  private readonly silent = { context: new HttpContext().set(SILENT_ERRORS, true) };

  labStatus(): Observable<LabStatus> {
    return this.http.get<LabStatus>(`${this.base}/problems/lab/status`, this.silent);
  }

  labSetupSearch(): Observable<SetupProgress> {
    return this.http.post<SetupProgress>(`${this.base}/problems/lab/search/setup`, null, this.silent);
  }

  labSetupOrders(): Observable<SetupProgress> {
    return this.http.post<SetupProgress>(`${this.base}/problems/lab/orders/setup`, null, this.silent);
  }

  labRun(problem: string, mode: LabMode): Observable<LabRun> {
    return this.http.post<LabRun>(`${this.base}/problems/${problem.toLowerCase()}/run`, null, { ...this.silent, params: { mode } });
  }

  labSearch(problem: string, q: string, mode: LabMode): Observable<SearchRun> {
    return this.http.get<SearchRun>(`${this.base}/problems/${problem.toLowerCase()}/search`, { ...this.silent, params: { q, mode } });
  }

  labSuggest(q: string, mode: LabMode): Observable<Suggestions> {
    return this.http.get<Suggestions>(`${this.base}/problems/e03/suggest`, { ...this.silent, params: { q, mode } });
  }

  /** k6 results from Prometheus (Nginx proxies only this one read-only endpoint). The page shows its own error. */
  loadTestMetrics(): Observable<PromResponse> {
    return this.http.get<PromResponse>('prometheus/api/v1/query',
      { params: { query: LOAD_TEST_QUERY }, context: new HttpContext().set(SILENT_ERRORS, true) });
  }

  /** docs/reference files, served read-only by Nginx at /reference/ (compose bind mount) */
  referenceFile(name: ReferenceFile): Observable<string> {
    return this.http.get(`reference/${name}`, { responseType: 'text' });
  }
}
