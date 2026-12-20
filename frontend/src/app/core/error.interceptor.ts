import { HttpContextToken, HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { MatSnackBar } from '@angular/material/snack-bar';
import { catchError, throwError } from 'rxjs';
import { ProblemDetail } from './api.models';

/** Set on background requests (e.g. the health poll) that must not pop a snackbar on failure. */
export const SILENT_ERRORS = new HttpContextToken<boolean>(() => false);

/** Shows one readable message for any failed API call (ProblemDetail aware), then rethrows. */
export const errorInterceptor: HttpInterceptorFn = (req, next) => {
  const snackBar = inject(MatSnackBar);
  return next(req).pipe(
    catchError((err: HttpErrorResponse) => {
      if (req.context.get(SILENT_ERRORS)) return throwError(() => err);
      snackBar.open(errorMessage(err), 'Dismiss', { duration: 6000, panelClass: 'snack-error' });
      return throwError(() => err);
    })
  );
};

export function errorMessage(err: HttpErrorResponse): string {
  if (err.status === 0) return 'Cannot reach the server. Is the backend running?';
  const body = err.error as ProblemDetail | null;
  return body?.detail || body?.title || `Request failed (${err.status})`;
}
