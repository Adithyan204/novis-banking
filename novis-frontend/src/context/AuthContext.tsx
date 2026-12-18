import React, { createContext, useState, useEffect, ReactNode } from 'react';
import { User } from '../types';
import { tokenStore } from '../api/tokenStore';

interface AuthContextType {
  user: User | null;
  isAuthenticated: boolean;
  isAdmin: boolean;
  isLoading: boolean;
  login: (token: string, refresh: string) => void;
  logout: () => void;
}

export const AuthContext = createContext<AuthContextType>({} as AuthContextType);

export const AuthProvider = ({ children }: { children: ReactNode }) => {
  const [user, setUser] = useState<User | null>(null);
  const [isLoading, setIsLoading] = useState(true);

  useEffect(() => {
    const token = tokenStore.getAccess();
    if (token) {
      try {
        const payload = JSON.parse(atob(token.split('.')[1]));
        setUser(payload.user || {
          id: payload.userId,
          email: payload.sub,
          fullName: payload.fullName || payload.sub,
          role: payload.role || 'CUSTOMER',
          kycStatus: payload.kycStatus || 'PENDING',
          mfaEnabled: payload.mfaEnabled || false,
        });
      } catch (e) {
        tokenStore.clear();
      }
    }
    setIsLoading(false);
  }, []);

  const login = (token: string, refresh: string) => {
    tokenStore.set(token, refresh);
    try {
      const payload = JSON.parse(atob(token.split('.')[1]));
      setUser(payload.user || {
        id: payload.userId,
        email: payload.sub,
        fullName: payload.fullName || payload.sub,
        role: payload.role || 'CUSTOMER',
        kycStatus: payload.kycStatus || 'PENDING',
        mfaEnabled: payload.mfaEnabled || false,
      });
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