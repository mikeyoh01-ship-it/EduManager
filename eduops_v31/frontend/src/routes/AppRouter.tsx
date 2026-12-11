import { Button } from 'antd';
import { Component, lazy, Suspense, type ReactNode } from 'react';
import { useAuth } from '../app/AuthContext';
import { LoginPage } from '../features/auth/LoginPage';

const AuthenticatedRoutes = lazy(() => import('./AuthenticatedRoutes'));

class RouteErrorBoundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false };

  static getDerivedStateFromError() {
    return { failed: true };
  }

  render() {
    if (this.state.failed) {
      return <div className="edu-login-screen">
        <div className="edu-panel">
          <p role="alert">업무 화면을 표시하지 못했습니다. 새로고침해 다시 시도하세요.</p>
          <Button type="primary" onClick={() => window.location.reload()}>새로고침</Button>
        </div>
      </div>;
    }
    return this.props.children;
  }
}

export function AppRouter() {
  const { user, loading } = useAuth();

  if (loading) {
    return (
      <div className="edu-login-screen">
        <div className="edu-panel" role="status">세션 정보를 확인하는 중입니다...</div>
      </div>
    );
  }

  if (!user) return <LoginPage />;

  return (
    <RouteErrorBoundary>
      <Suspense fallback={<div className="edu-login-screen">
        <div className="edu-panel" role="status">업무 화면을 불러오는 중입니다.</div>
      </div>}>
        <AuthenticatedRoutes user={user} />
      </Suspense>
    </RouteErrorBoundary>
  );
}
