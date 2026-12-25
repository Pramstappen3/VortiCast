/**
 * Centralized API Client for VortiCast.
 * Configured via environment variables.
 * When VITE_USE_MOCK_DATA=false, errors are propagated instead of silently falling back to mock data.
 */

export interface ApiClientConfig {
  baseUrl: string;
  useMock: boolean;
  timeoutMs: number;
}

const getEnvConfig = (): ApiClientConfig => {
  const envBaseUrl = import.meta.env.VITE_API_BASE_URL;
  const envUseMock = import.meta.env.VITE_USE_MOCK_DATA;
  const defaultBaseUrl =
    typeof window !== 'undefined' && window.location?.hostname
      ? `${window.location.protocol}//${window.location.hostname}:8000/api/v1`
      : 'http://localhost:8000/api/v1';

  return {
    baseUrl: envBaseUrl || defaultBaseUrl,
    useMock: envUseMock === 'true',
    timeoutMs: 8000,
  };
};

export const apiConfig = getEnvConfig();

export class ApiError extends Error {
  status?: number;
  code?: string;
  constructor(message: string, status?: number, code?: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
  }
}

async function request<T>(
  method: 'GET' | 'POST',
  endpoint: string,
  body?: unknown,
  fallbackMockData?: T,
  timeoutMs = apiConfig.timeoutMs
): Promise<T> {
  if (apiConfig.useMock && fallbackMockData !== undefined) {
    await new Promise((resolve) => setTimeout(resolve, 150));
    return fallbackMockData;
  }

  const controller = new AbortController();
  const timeoutId = setTimeout(() => controller.abort(), timeoutMs);

  try {
    const url = `${apiConfig.baseUrl.replace(/\/$/, '')}/${endpoint.replace(/^\//, '')}`;
    const response = await fetch(url, {
      method,
      headers: {
        Accept: 'application/json',
        'Content-Type': 'application/json',
      },
      body: body !== undefined ? JSON.stringify(body) : undefined,
      signal: controller.signal,
    });

    clearTimeout(timeoutId);

    if (!response.ok) {
      let detail = `${response.status} ${response.statusText}`;
      try {
        const errJson = await response.json();
        if (errJson?.message) detail = errJson.message;
      } catch {
        // ignore non-JSON error body
      }
      throw new ApiError(detail, response.status, 'HTTP_ERROR');
    }

    return (await response.json()) as T;
  } catch (err: unknown) {
    clearTimeout(timeoutId);
    if (err instanceof ApiError) throw err;
    if (err instanceof Error) {
      throw new ApiError(err.message, undefined, 'NETWORK_ERROR');
    }
    throw new ApiError('An unknown network error occurred', undefined, 'UNKNOWN_ERROR');
  }
}

export async function apiGet<T>(endpoint: string, fallbackMockData?: T): Promise<T> {
  return request<T>('GET', endpoint, undefined, fallbackMockData);
}

export async function apiPost<TReq, TRes>(endpoint: string, body: TReq, timeoutMs?: number): Promise<TRes> {
  return request<TRes>('POST', endpoint, body, undefined, timeoutMs);
}
