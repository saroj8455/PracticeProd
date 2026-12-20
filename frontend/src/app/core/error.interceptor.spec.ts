import { HttpErrorResponse } from '@angular/common/http';
import { errorMessage } from './error.interceptor';

describe('errorMessage', () => {
  it('uses the ProblemDetail detail from the backend', () => {
    const err = new HttpErrorResponse({ status: 404, error: { title: 'Not Found', detail: 'Order 9 not found' } });
    expect(errorMessage(err)).toBe('Order 9 not found');
  });

  it('explains a network failure', () => {
    expect(errorMessage(new HttpErrorResponse({ status: 0 }))).toContain('Cannot reach the server');
  });

  it('falls back to the status code', () => {
    expect(errorMessage(new HttpErrorResponse({ status: 502, error: null }))).toBe('Request failed (502)');
  });
});
