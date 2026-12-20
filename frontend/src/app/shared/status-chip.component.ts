import { Component, computed, input } from '@angular/core';
import { OrderStatus } from '../core/api.models';

/** Small coloured status badge. */
@Component({
  selector: 'app-status-chip',
  standalone: true,
  template: `<span class="status-chip" [class]="'status-chip status-' + status().toLowerCase()">{{ label() }}</span>`,
  styles: [`
    .status-chip { display: inline-block; padding: 2px 10px; border-radius: 12px; font-size: 12px; font-weight: 500; white-space: nowrap; }
    .status-new { background: #e3f2fd; color: #1565c0; }
    .status-pending_payment { background: #fff8e1; color: #ef6c00; }
    .status-paid { background: #e8f5e9; color: #2e7d32; }
    .status-shipped { background: #ede7f6; color: #5e35b1; }
    .status-delivered { background: #e0f2f1; color: #00695c; }
    .status-cancelled { background: #ffebee; color: #c62828; }
    .status-succeeded { background: #e8f5e9; color: #2e7d32; }
    .status-failed, .status-refunded { background: #ffebee; color: #c62828; }
    .status-initiated { background: #fff8e1; color: #ef6c00; }
  `],
})
export class StatusChipComponent {
  readonly status = input.required<OrderStatus | string>();
  readonly label = computed(() => this.status().replace('_', ' '));
}
