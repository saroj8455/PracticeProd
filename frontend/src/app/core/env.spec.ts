import { utcOffsetFor } from './env';

describe('utcOffsetFor', () => {
  it('maps IANA zones to DatePipe offsets', () => {
    expect(utcOffsetFor('Asia/Kolkata')).toBe('+0530');
    expect(utcOffsetFor('UTC')).toBe('+0000');
    expect(utcOffsetFor('America/New_York', new Date('2026-01-15T12:00:00Z'))).toBe('-0500');
  });

  it('falls back to +0000 for an unknown zone instead of throwing', () => {
    expect(utcOffsetFor('Not/AZone')).toBe('+0000');
  });
});
