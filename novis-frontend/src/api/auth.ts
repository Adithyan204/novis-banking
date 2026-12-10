import axiosInstance from './axiosInstance';

// Paths are relative to axiosInstance's baseURL (/api, or VITE_API_BASE_URL when set).
export const register = (data: any) => axiosInstance.post('/auth/register', data);
export const login = (data: any) => axiosInstance.post('/auth/login', data);
export const verifyMfa = (data: any) => axiosInstance.post('/auth/mfa/verify', data);
export const refreshToken = (token: string) => axiosInstance.post('/auth/refresh', { refreshToken: token });
export const logout = () => axiosInstance.post('/auth/logout');
