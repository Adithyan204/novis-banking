import axios, { AxiosError, InternalAxiosRequestConfig } from 'axios';
import { tokenStore } from './tokenStore';

// In production, VITE_API_BASE_URL can point at the Render backend; otherwise /api is used
// (Vite's dev proxy locally, vercel.json's rewrite on Vercel).
const BASE_URL = import.meta.env.VITE_API_BASE_URL || '/api';

/** Fired after the login is renewed so AuthContext can re-read the user (e.g. new KYC status). */
export const TOKENS_UPDATED_EVENT = 'novis:tokens-updated';

const axiosInstance = axios.create({
  baseURL: BASE_URL,
  headers: { 'Content-Type': 'application/json' },
});

axiosInstance.interceptors.request.use((config) => {
  const token = tokenStore.getAccess();
  if (token && config.headers) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

// One refresh at a time: if several requests fail together, they all wait for the same renewal.
let refreshing: Promise<string> | null = null;

const refreshAccessToken = (): Promise<string> => {
  if (!refreshing) {
    const refreshToken = tokenStore.getRefresh();
    refreshing = (refreshToken
      ? axios.post(`${BASE_URL}/auth/refresh`, { refreshToken }).then((res) => {
          const { accessToken, refreshToken: newRefresh } = res.data.data;
          tokenStore.set(accessToken, newRefresh || refreshToken);
          window.dispatchEvent(new Event(TOKENS_UPDATED_EVENT));
          return accessToken as string;
        })
      : Promise.reject(new Error('No refresh token'))
    ).finally(() => {
      refreshing = null;
    });
  }
  return refreshing;
};

const sendToLogin = () => {
  tokenStore.clear();
  if (!window.location.pathname.startsWith('/login')) {
    window.location.href = '/login?expired=1';
  }
};

axiosInstance.interceptors.response.use(
  (response) => response,
  async (error: AxiosError) => {
    const original = error.config as (InternalAxiosRequestConfig & { _retry?: boolean }) | undefined;
    const isAuthCall = original?.url?.includes('/auth/');
    if (error.response?.status === 401 && original && !original._retry && !isAuthCall) {
      original._retry = true;
      try {
        const accessToken = await refreshAccessToken();
        original.headers.Authorization = `Bearer ${accessToken}`;
        return axiosInstance(original);
      } catch (refreshError) {
        sendToLogin();
        return Promise.reject(refreshError);
      }
    }
    return Promise.reject(error);
  }
);

export default axiosInstance;
