/** Runtime settings written into assets/env.js (from the root .env in Docker). */
export interface AppEnv {
  appName: string;
  apiBaseUrl: string;
  timezone: string;
  /** host ports of the local tools, linked from the UI (0 = hide the link) */
  grafanaPort: number;
  prometheusPort: number;
  kafkaUiPort: number;
  pgadminPort: number;
}

const fallback: AppEnv = {
  appName: 'practiceprod', apiBaseUrl: '/api', timezone: 'Asia/Kolkata',
  grafanaPort: 0, prometheusPort: 0, kafkaUiPort: 0, pgadminPort: 0,
};

export const APP_ENV: AppEnv = { ...fallback, ...((window as unknown as { __env?: Partial<AppEnv> }).__env ?? {}) };

/** Angular's DatePipe needs an offset like "+0530", not an IANA zone; derive it from env.timezone. */
export function utcOffsetFor(timeZone: string, at: Date = new Date()): string {
  try {
    const name = new Intl.DateTimeFormat('en-US', { timeZone, timeZoneName: 'longOffset' })
      .formatToParts(at).find(p => p.type === 'timeZoneName')?.value ?? 'GMT';
    const m = /GMT([+-])(\d{2}):?(\d{2})?/.exec(name);
    return m ? `${m[1]}${m[2]}${m[3] ?? '00'}` : '+0000';
  } catch {
    return '+0000';
  }
}
