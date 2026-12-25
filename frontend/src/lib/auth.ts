export type AuthUser = {
  id: number;
  email: string;
  name: string;
  role: string;
};

export type AuthSession = {
  token: string;
  user: AuthUser;
};

export const AUTH_STORAGE_KEY = 'krikbuzz.auth';

function parseSession(value: unknown): AuthSession | null {
  if (typeof value !== 'object' || value === null) {
    return null;
  }
  const data = value as Record<string, unknown>;
  if (typeof data.token !== 'string' || data.token.length === 0) {
    return null;
  }
  if (typeof data.user !== 'object' || data.user === null) {
    return null;
  }
  const user = data.user as Record<string, unknown>;
  if (
    typeof user.id !== 'number' ||
    typeof user.email !== 'string' ||
    typeof user.name !== 'string'
  ) {
    return null;
  }
  return {
    token: data.token,
    user: {
      id: user.id,
      email: user.email,
      name: user.name,
      role: typeof user.role === 'string' ? user.role : 'fan',
    },
  };
}

export function loadSession(): AuthSession | null {
  if (typeof window === 'undefined') {
    return null;
  }
  try {
    const raw = window.localStorage.getItem(AUTH_STORAGE_KEY);
    if (!raw) {
      return null;
    }
    return parseSession(JSON.parse(raw));
  } catch {
    return null;
  }
}

export function saveSession(session: AuthSession): void {
  if (typeof window === 'undefined') {
    return;
  }
  try {
    window.localStorage.setItem(AUTH_STORAGE_KEY, JSON.stringify(session));
  } catch {
    // Storage can be full or blocked. The session still works in memory.
  }
}

export function clearSession(): void {
  if (typeof window === 'undefined') {
    return;
  }
  try {
    window.localStorage.removeItem(AUTH_STORAGE_KEY);
  } catch {
    // Storage can be blocked.
  }
}
