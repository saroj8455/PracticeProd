import { inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { BreakpointObserver, Breakpoints } from '@angular/cdk/layout';
import { map } from 'rxjs';

/** true on phones (Material XSmall / handset portrait). Call from an injection context (field initialiser). */
export function isHandsetSignal() {
  return toSignal(
    inject(BreakpointObserver).observe([Breakpoints.XSmall, Breakpoints.HandsetPortrait]).pipe(map(r => r.matches)),
    { initialValue: false });
}
