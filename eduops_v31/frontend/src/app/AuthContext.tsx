import React, { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { apiRequest, clearCachedCsrf, setUnauthorizedHandler } from '../api/client';
import type { AuthMeResponse } from '../types/api';

interface AuthContextValue {
  user: AuthMeResponse | null;
  loading: boolean;
  login: (loginId: string, password: string) => Promise<AuthMeResponse>;
  logout: () => Promise<void>;
  refreshMe: () => Promise<AuthMeResponse | null>;
  setUser: (user: AuthMeResponse | null) => void;
  hasPermission: (resource: string, action: string) => boolean;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export const AuthProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [user, setUser] = useState<AuthMeResponse | null>(null);
  const [loading, setLoading] = useState(true);

  const refreshMe = useCallback(async (): Promise<AuthMeResponse | null> => {
    try {
      const me = await apiRequest<AuthMeResponse>('/api/auth/me');
      setUser(me);
      return me;
    } catch {
      setUser(null);
      return null;
    }
  }, []);

  useEffect(() => {
    setUnauthorizedHandler(() => {
      setUser(null);
    });
    refreshMe().finally(() => setLoading(false));
    return () => setUnauthorizedHandler(null);
  }, [refreshMe]);

  const login = useCallback(async (loginId: string, password: string): Promise<AuthMeResponse> => {
    clearCachedCsrf();
    const me = await apiRequest<AuthMeResponse>('/api/auth/login', {
      method: 'POST',
      body: JSON.stringify({ loginId, password }),
    });
    clearCachedCsrf();
    setUser(me);
    return me;
  }, []);

  const logout = useCallback(async () => {
    try {
      await apiRequest('/api/auth/logout', { method: 'POST' });
    } finally {
      clearCachedCsrf();
      setUser(null);
    }
  }, []);

  const hasPermission = useCallback(
    (resource: string, action: string) => {
      if (!user) return false;
      return user.permissions.includes(`${resource}:${action}`);
    },
    [user],
  );

  return (
    <AuthContext.Provider value={{ user, loading, login, logout, refreshMe, setUser, hasPermission }}>
      {children}
    </AuthContext.Provider>
  );
};

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used inside AuthProvider');
  }
  return ctx;
}
