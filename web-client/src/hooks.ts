import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError, errorText } from './api';

/** Loads once, then repeats every `interval` ms until `done`. Sleeps while the tab is hidden. */
export function usePolling<T>(load: () => Promise<T>, interval: number, done?: (data: T) => boolean) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<{ text: string; cause: unknown } | null>(null);
  const [tick, setTick] = useState(0);
  const fns = useRef({ load, done });
  fns.current = { load, done };

  useEffect(() => {
    let stopped = false;
    let running = false;
    let timer: number | undefined;

    const run = async () => {
      window.clearTimeout(timer);
      if (stopped || running || document.hidden) return;
      running = true;
      let finished = false;
      try {
        const next = await fns.current.load();
        if (stopped) return;
        setData(next);
        setError(null);
        finished = fns.current.done?.(next) ?? false;
      } catch (cause) {
        if (stopped) return;
        setError({ text: errorText(cause), cause });
        // Repeating a 404 cannot help.
        finished = cause instanceof ApiError && cause.status === 404;
      } finally {
        running = false;
      }
      if (!finished) timer = window.setTimeout(run, interval);
    };

    const onVisible = () => void run();
    document.addEventListener('visibilitychange', onVisible);
    void run();
    return () => {
      stopped = true;
      window.clearTimeout(timer);
      document.removeEventListener('visibilitychange', onVisible);
    };
  }, [interval, tick]);

  const refresh = useCallback(() => setTick((t) => t + 1), []);
  return { data, error, refresh };
}
