export type OrderStatus = 'NEW' | 'PENDING_PAYMENT' | 'PAID' | 'SHIPPED' | 'DELIVERED' | 'CANCELLED';
export const ORDER_STATUSES: OrderStatus[] = ['NEW', 'PENDING_PAYMENT', 'PAID', 'SHIPPED', 'DELIVERED', 'CANCELLED'];

export type SortField = 'id' | 'createdAt' | 'total' | 'status';
export type SortDirection = 'asc' | 'desc';

export interface PageResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface OrderSummary {
  id: number;
  customerId: number;
  customerName: string;
  city: string;
  status: OrderStatus;
  total: number;
  createdAt: string;
}

export interface OrderDetail {
  id: number;
  status: OrderStatus;
  total: number;
  createdAt: string;
  updatedAt: string;
  customer: { id: number; name: string; email: string; phone: string; city: string; state: string };
  items: { id: number; productId: number; sku: string; productName: string; quantity: number; unitPrice: number; lineTotal: number }[];
  payments: { id: number; method: string; status: string; amount: number; paymentRef: string; createdAt: string }[];
}

export interface DashboardStats {
  customers: number;
  products: number;
  orders: number;
  revenue: number;
  ordersByStatus: Record<OrderStatus, number>;
}

export interface Ping {
  status: string;
  app: string;
  timezone: string;
  serverTime: string;
}

/** GET /api/system/services: one backing service as the backend sees it */
export interface SystemService {
  name: string;
  up: boolean;
  /** optional services being down is not an outage (none on main; Elasticsearch on redis-es-lab) */
  optional: boolean;
  version: string | null;
  detail: string | null;
  millis: number;
}

export interface OrderQuery {
  status?: OrderStatus | null;
  page: number;
  size: number;
  sort: SortField;
  direction: SortDirection;
}

/** RFC 9457 body returned by the backend's GlobalExceptionHandler. */
export interface ProblemDetail {
  title?: string;
  status?: number;
  detail?: string;
}
