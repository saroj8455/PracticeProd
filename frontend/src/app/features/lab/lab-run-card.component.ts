import { Component, DestroyRef, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { concatMap, finalize, from, tap } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { errorMessage } from '../../core/error.interceptor';
import { LabMode, LabRun, RedisProblem } from '../../core/lab';

/** One Redis problem: run the broken and/or fixed version on the server and show both results side by side. */
@Component({
  selector: 'app-lab-run-card',
  standalone: true,
  imports: [MatCardModule, MatButtonModule, MatIconModule, MatProgressBarModule, MatTooltipModule, RouterLink],
  templateUrl: './lab-run-card.component.html',
  styleUrls: ['./lab-columns.scss', './lab-run-card.component.scss'],
})
export class LabRunCardComponent {
  private readonly api = inject(ApiService);
  private readonly destroyRef = inject(DestroyRef);

  readonly problem = input.required<RedisProblem>();
  readonly modes: LabMode[] = ['broken', 'fixed'];
  readonly results = signal<Partial<Record<LabMode, LabRun>>>({});
  readonly running = signal<LabMode | null>(null);
  readonly error = signal<string | null>(null);

  run(modes: LabMode[]): void {
    this.error.set(null);
    from(modes).pipe(
      concatMap(mode => {
        this.running.set(mode);
        return this.api.labRun(this.problem().id, mode).pipe(tap(r => this.results.update(all => ({ ...all, [mode]: r }))));
      }),
      finalize(() => this.running.set(null)),
      takeUntilDestroyed(this.destroyRef),
    ).subscribe({ error: e => this.error.set(errorMessage(e)) });
  }
}
