import { apiConfig } from './api';

export interface AuthUser {
  id: number;
  username: string;
  role: 'USER' | 'ADMIN';
  display_name: string;
}

export interface LoginResponse {
  token: string;
  expires_at_utc: string;
  user: AuthUser;
}

const TOKEN_KEY = 'vorticast_auth_token';

export const authService = {
  getToken(): string | null {
    return localStorage.getItem(TOKEN_KEY);
  },

  setToken(token: string): void {
    localStorage.setItem(TOKEN_KEY, token);
  },

  clearToken(): void {
    localStorage.removeItem(TOKEN_KEY);
  },

  authHeaders(): Record<string, string> {
    const token = this.getToken();
    return token ? { Authorization: `Bearer ${token}` } : {};
  },

  async login(username: string, password: string): Promise<LoginResponse> {
    const res = await fetch(`${apiConfig.baseUrl}/auth/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username, password }),
    });
    const data = await res.json();
    if (!res.ok) {
      throw new Error(data?.message || 'Login failed');
    }
    this.setToken(data.token);
    return data as LoginResponse;
  },

  async register(username: string, password: string, displayName?: string): Promise<AuthUser> {
    const res = await fetch(`${apiConfig.baseUrl}/auth/register`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username, password, display_name: displayName }),
    });
    const data = await res.json();
    if (!res.ok) {
      throw new Error(data?.message || 'Registration failed');
    }
    return data as AuthUser;
  },

  async me(): Promise<AuthUser> {
    const res = await fetch(`${apiConfig.baseUrl}/auth/me`, {
      headers: { ...this.authHeaders() },
    });
    if (!res.ok) {
      this.clearToken();
      throw new Error('Session expired');
    }
    return (await res.json()) as AuthUser;
  },

  async logout(): Promise<void> {
    const token = this.getToken();
    if (token) {
      try {
        await fetch(`${apiConfig.baseUrl}/auth/logout`, {
          method: 'POST',
          headers: { Authorization: `Bearer ${token}` },
        });
      } finally {
        this.clearToken();
      }
    }
  },
};
