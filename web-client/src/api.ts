const GUEST_KEY = 'mf.guest';
const FLORIST_KEY = 'mf.florist';

export class ApiError extends Error {
  constructor(
    public status: number,
    public code: string,
    message: string,
    public errors: Record<string, string> = {},
  ) {
    super(message);
  }
}

function describe(status: number, code: string, detail?: string): string {
  if (status === 429) return 'Слишком много запросов. Подождите пару секунд и попробуйте снова.';
  if (code === 'bank-unavailable') return 'Банк сейчас не отвечает. Попробуйте ещё раз — бронь на месте.';
  if (status === 0 || status >= 500) return 'Сервис временно недоступен. Попробуйте ещё раз чуть позже.';
  return detail || 'Не получилось выполнить запрос.';
}

export function errorText(e: unknown): string {
  return e instanceof ApiError ? e.message : 'Что-то пошло не так. Попробуйте ещё раз.';
}

async function send<T>(path: string, init: RequestInit): Promise<{ data: T; headers: Headers }> {
  let res: Response;
  try {
    res = await fetch(path, init);
  } catch {
    throw new ApiError(0, 'network', describe(0, 'network'));
  }
  const body = await res.json().catch(() => null);
  if (!res.ok) {
    const code: string = body?.code ?? '';
    throw new ApiError(res.status, code, describe(res.status, code, body?.detail ?? body?.title), body?.errors ?? {});
  }
  if (body === null) throw new ApiError(0, 'bad-response', describe(0, ''));
  return { data: body as T, headers: res.headers };
}

export const newGuest = async (): Promise<string> =>
  (await send<{ accessToken: string }>('/api/auth/guest', { method: 'POST' })).data.accessToken;

// One shared promise, so parallel first requests ask for a single guest token.
let guestRequest: Promise<string> | null = null;

function guestToken(): Promise<string> {
  const stored = localStorage.getItem(GUEST_KEY);
  if (stored) return Promise.resolve(stored);
  guestRequest ??= newGuest()
    .then((token) => {
      localStorage.setItem(GUEST_KEY, token);
      return token;
    })
    .finally(() => {
      guestRequest = null;
    });
  return guestRequest;
}

interface Options {
  method?: string;
  body?: unknown;
  auth?: 'guest' | 'florist';
  /** A token of its own instead of the browser's: the lab orders as separate guests. */
  token?: string;
  idempotencyKey?: string;
}

export async function call<T>(path: string, options: Options = {}): Promise<{ data: T; headers: Headers }> {
  const { method = 'GET', body, auth, token: ownToken, idempotencyKey } = options;
  const attempt = async (token: string | null) => {
    const headers: Record<string, string> = {};
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    if (token) headers.Authorization = `Bearer ${token}`;
    if (idempotencyKey) headers['Idempotency-Key'] = idempotencyKey;
    return send<T>(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  };

  if (auth === 'guest') return asGuest(attempt);
  return attempt(ownToken ?? (auth === 'florist' ? florist.token() : null));
}

/** Runs the request with the guest token; on 401 asks for a new one and repeats once. */
async function asGuest<T>(attempt: (token: string) => Promise<T>): Promise<T> {
  const token = await guestToken();
  try {
    return await attempt(token);
  } catch (e) {
    if (!(e instanceof ApiError && e.status === 401)) throw e;
    // Another request may already have replaced the token.
    if (localStorage.getItem(GUEST_KEY) === token) localStorage.removeItem(GUEST_KEY);
    return attempt(await guestToken());
  }
}

/** POST as a guest, returning the raw response so the body can be read as a stream. */
export function postStream(path: string, body: unknown, signal: AbortSignal): Promise<Response> {
  return asGuest(async (token) => {
    let res: Response;
    try {
      res = await fetch(path, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
        body: JSON.stringify(body),
        signal,
      });
    } catch {
      throw new ApiError(0, 'network', describe(0, 'network'));
    }
    if (!res.ok) {
      const problem = await res.json().catch(() => null);
      const code: string = problem?.code ?? '';
      throw new ApiError(res.status, code, describe(res.status, code, problem?.detail ?? problem?.title));
    }
    return res;
  });
}

export const api = async <T>(path: string, options?: Options): Promise<T> => (await call<T>(path, options)).data;

export const florist = {
  token: () => sessionStorage.getItem(FLORIST_KEY),
  logout: () => sessionStorage.removeItem(FLORIST_KEY),
  async login(username: string, password: string) {
    const data = await api<{ accessToken: string }>('/api/auth/login', { method: 'POST', body: { username, password } });
    sessionStorage.setItem(FLORIST_KEY, data.accessToken);
  },
};
