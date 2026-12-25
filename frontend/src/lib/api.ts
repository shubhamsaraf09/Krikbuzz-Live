export type ApiErrorOptions = {
  retryAfterSeconds?: number | null;
  fields?: Record<string, string> | null;
};

export class ApiError extends Error {
  status: number;
  retryAfterSeconds: number | null;
  fields: Record<string, string> | null;

  constructor(status: number, message: string, options: ApiErrorOptions = {}) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.retryAfterSeconds = options.retryAfterSeconds ?? null;
    this.fields = options.fields ?? null;
  }
}

type RequestOptions = {
  method?: 'GET' | 'POST';
  body?: unknown;
  token?: string | null;
};

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null;
}

function parseRetryAfter(headers: Headers | undefined): number | null {
  try {
    const raw = headers?.get('Retry-After') ?? headers?.get('retry-after');
    if (!raw) {
      return null;
    }
    const seconds = Number.parseInt(raw, 10);
    return Number.isFinite(seconds) && seconds > 0 ? seconds : null;
  } catch {
    return null;
  }
}

export async function apiRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  if (options.token) {
    headers.Authorization = `Bearer ${options.token}`;
  }

  let response: Response;
  try {
    response = await fetch(path, {
      method: options.method ?? 'GET',
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
    });
  } catch {
    throw new ApiError(0, 'Network error');
  }

  let raw = '';
  try {
    raw = await response.text();
  } catch {
    raw = '';
  }

  let data: unknown = null;
  if (raw) {
    try {
      data = JSON.parse(raw);
    } catch {
      data = null;
    }
  }

  if (!response.ok) {
    const body = isRecord(data) ? data : null;
    const message =
      body && typeof body.error === 'string'
        ? body.error
        : `Request failed (${response.status})`;
    let fields: Record<string, string> | null = null;
    if (body && isRecord(body.fields)) {
      fields = {};
      for (const [key, value] of Object.entries(body.fields)) {
        if (typeof value === 'string') {
          fields[key] = value;
        }
      }
    }
    throw new ApiError(response.status, message, {
      retryAfterSeconds: parseRetryAfter(response.headers),
      fields,
    });
  }

  return data as T;
}

export function isUnauthorizedError(error: unknown): boolean {
  return error instanceof ApiError && error.status === 401;
}
