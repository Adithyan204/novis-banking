import React, { createContext, useState, useEffect, ReactNode } from 'react';
import { User } from '../types';
import { tokenStore } from '../api/tokenStore';
import { TOKENS_UPDATED_EVENT } from '../api/axiosInstance';

interface AuthContextType {
  user: User | null;
  isAuthenticated: boolean;
  isAdmin: boolean;
  isLoading: boolean;
  login: (token: string, refresh: string) => void;
  logout: () => void;
}

export const AuthContext = createContext<AuthContextType>({} as AuthContextType);

const userFromToken = (token: string): User => {
  const payload = JSON.parse(atob(token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')));
  return payload.user || {
    id: payload.userId,
    email: payload.sub,
    fullName: payload.fullName || payload.sub,
    role: payload.role || 'CUSTOMER',
    kycStatus: payload.kycStatus || 'PENDING',
    mfaEnabled: payload.mfaEnabled || false,
  };
};

export const AuthProvider = ({ children }: { children: ReactNode }) => {
  const [user, setUser] = useState<User | null>(null);
  const [isLoading, setIsLoading] = useState(true);

  useEffect(() => {
    const token = tokenStore.getAccess();
    if (token) {
      try {
        setUser(userFromToken(token));
      } catch (e) {
        tokenStore.clear();
      }
    }
    setIsLoading(false);

    // When the login is renewed in the background, pick up changes such as an approved KYC.
    const onRenewed = () => {
      const t = tokenStore.getAccess();
      if (t) {
        try { setUser(userFromToken(t)); } catch { /* ignore */ }
      }
    };
    window.addEventListener(TOKENS_UPDATED_EVENT, onRenewed);
    return () => window.removeEventListener(TOKENS_UPDATED_EVENT, onRenewed);
  }, []);

  const login = (token: string, refresh: string) => {
    tokenStore.set(token, refresh);
    try {
      setUser(userFromToken(token));
    } catch (e) {
      console.error(e);
    }
  };

  const logout = () => {
    tokenStore.clear();
    setUser(null);
  };

  return (
    <AuthContext.Provider value={{
      user,
      isAuthenticated: !!user,
      isAdmin: user?.role === 'ADMIN',
      isLoading,
      login,
      logout
    }}>
      {children}
    </AuthContext.Provider>
  );
};