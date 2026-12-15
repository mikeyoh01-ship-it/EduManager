import React, { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react';
import { ApiClientError, apiRequest, clearCachedCsrf, LoginPreparationError, setUnauthorizedHandler } from '../api/client';
import type { AuthMeResponse } from '../types/api';

const sessionTimeoutMs = 15000;
type SessionState = 'checking' | 'loggingOut' | 'checkFailed' | 'logoutFailed' | 'loginMissing' | 'accountConflict';

interface AuthContextValue {
  sessionState?: SessionState;
  user: AuthMeResponse | null;
  loading: boolean;
  login: (loginId: string, password: string) => Promise<AuthMeResponse | null>;
  logout: () => Promise<void>;
  refreshMe: () => Promise<AuthMeResponse | null>;
  setUser: (user: AuthMeResponse | null) => void;
  hasPermission: (resource: string, action: string) => boolean;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export const AuthProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [user, setUser] = useState<AuthMeResponse | null>(null);
  const [sessionState, setSessionState] = useState<SessionState | undefined>('checking');
  const active = useRef<AbortController | null>(null);
  const pendingLoginId = useRef<string | null>(null);
  const loading = sessionState === 'checking' || sessionState === 'loggingOut';

  const runSessionRequest = useCallback(async (logout: boolean): Promise<AuthMeResponse | null> => {
    if (active.current) return null;
    const controller = new AbortController();
    active.current = controller;
    const timer = window.setTimeout(() => controller.abort(), sessionTimeoutMs);
    if (logout) pendingLoginId.current = null;
    setSessionState(logout ? 'loggingOut' : 'checking');
    setUser(null);
    try {
      let me: AuthMeResponse | null = null;
      if (logout) {
        await apiRequest('/api/auth/logout', { method: 'POST', signal: controller.signal });
      } else {
        me = await apiRequest<AuthMeResponse>('/api/auth/me', { signal: controller.signal });
      }
      if (active.current !== controller) return null;
      const expected = pendingLoginId.current;
      pendingLoginId.current = null;
      if (expected !== null && me?.loginId !== expected) {
        setSessionState('accountConflict');
        return null;
      }
      setUser(me);
      setSessionState(undefined);
      return me;
    } catch (cause) {
      if (active.current !== controller) return null;
      if (cause instanceof ApiClientError && cause.status === 401) {
        setSessionState(pendingLoginId.current === null ? undefined : 'loginMissing');
        pendingLoginId.current = null;
      } else {
        setSessionState(logout ? 'logoutFailed' : 'checkFailed');
      }
      return null;
    } finally {
      window.clearTimeout(timer);
      if (logout) clearCachedCsrf();
      if (active.current === controller) active.current = null;
    }
  }, []);

  const refreshMe = useCallback(() => runSessionRequest(false), [runSessionRequest]);
  const logout = useCallback(async () => { await runSessionRequest(true); }, [runSessionRequest]);

  useEffect(() => {
    setUnauthorizedHandler(() => {
      setUser(null);
    });
    void refreshMe();
    return () => {
      active.current?.abort();
      active.current = null;
      setUnauthorizedHandler(null);
    };
  }, [refreshMe]);

  const login = useCallback(async (loginId: string, password: string): Promise<AuthMeResponse | null> => {
    if (active.current) return null;
    const controller = new AbortController();
    active.current = controller;
    const timer = window.setTimeout(() => controller.abort(), sessionTimeoutMs);
    clearCachedCsrf();
    try {
      const me = await apiRequest<AuthMeResponse>('/api/auth/login', {
        method: 'POST', signal: controller.signal,
        body: JSON.stringify({ loginId, password }),
      });
      if (active.current !== controller) return null;
      setSessionState(undefined);
      setUser(me);
      return me;
    } catch (cause) {
      if (active.current !== controller) return null;
      if (cause instanceof LoginPreparationError) throw cause;
      if (cause instanceof ApiClientError && cause.status < 500 && cause.status !== 408) throw cause;
      // The server may have created a session even though the login response was lost.
      pendingLoginId.current = loginId.trim();
    } finally {
      window.clearTimeout(timer);
      clearCachedCsrf();
      if (active.current === controller) active.current = null;
    }
    return refreshMe();
  }, [refreshMe]);

  const hasPermission = useCallback(
    (resource: string, action: string) => {
      if (!user) return false;
      if (resource === 'EXCEL_IMPORT' && !user.roles.includes('SUPER_ADMIN')) return false;
      return user.permissions.includes(`${resource}:${action}`);
    },
    [user],
  );

  return (
    <AuthContext.Provider value={{ user, loading, sessionState, login, logout, refreshMe, setUser, hasPermission }}>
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
