import { Component, computed, input } from '@angular/core';
import { OrderStatus } from '../core/api.models';

/** Status pill with a coloured dot. Colours come from the .pp-status-* tokens in styles.scss. */
@Component({
  selector: 'app-status-chip',
  standalone: true,
  template: `<span class="chip" [class]="'chip pp-status-' + key()"><i></i>{{ label() }}</span>`,
  styles: [`
    .chip { display: inline-flex; align-items: center; gap: 6px; padding: 3px 10px 3px 8px; border-radius: 999px;
            font-size: 12px; font-weight: 600; white-space: nowrap; color: var(--pp-status);
            background: color-mix(in srgb, var(--pp-status) 10%, white);
            box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--pp-status) 18%, white); }
    i { width: 6px; height: 6px; border-radius: 50%; background: var(--pp-status); }
  `],
})
export class StatusChipComponent {
  readonly status = input.required<OrderStatus | string>();
  /** 'PENDING_PAYMENT' / 'Not started' -> pending_payment / not_started */
  readonly key = computed(() => this.status().trim().toLowerCase().replace(/[\s-]+/g, '_'));
  readonly label = computed(() => {
    const s = this.status().replace('_', ' ').toLowerCase();
    return s.charAt(0).toUpperCase() + s.slice(1);
  });
}
