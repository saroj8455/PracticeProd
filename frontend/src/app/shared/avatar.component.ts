import { Component, computed, input } from '@angular/core';

const COLORS = [
  ['#EEF2FF', '#4338CA'], ['#F5F3FF', '#6D28D9'], ['#ECFDF5', '#047857'], ['#FFF7ED', '#C2410C'],
  ['#F0F9FF', '#0369A1'], ['#FDF2F8', '#BE185D'], ['#FEFCE8', '#A16207'], ['#F0FDFA', '#0F766E'],
];

/** Initials avatar with a stable colour per name. */
@Component({
  selector: 'app-avatar',
  standalone: true,
  template: `<span class="avatar" [style.width.px]="size()" [style.height.px]="size()"
                   [style.font-size.px]="size() * .38" [style.background]="colors()[0]" [style.color]="colors()[1]"
                   aria-hidden="true">{{ initials() }}</span>`,
  styles: [`.avatar { display: inline-flex; align-items: center; justify-content: center; border-radius: 50%;
                      font-weight: 600; flex-shrink: 0; letter-spacing: .02em; }`],
})
export class AvatarComponent {
  readonly name = input.required<string>();
  readonly size = input(36);
  readonly initials = computed(() =>
    this.name().split(/\s+/).filter(Boolean).slice(0, 2).map(p => p[0]!.toUpperCase()).join(''));
  readonly colors = computed(() => {
    let h = 0;
    for (const ch of this.name()) h = (h * 31 + ch.charCodeAt(0)) >>> 0;
    return COLORS[h % COLORS.length];
  });
}
