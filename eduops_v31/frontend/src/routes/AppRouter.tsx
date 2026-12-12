import { Button } from 'antd';
import { Component, lazy, Suspense, type ReactNode } from 'react';
import { useAuth } from '../app/AuthContext';

const LoginPage = lazy(() => import('../features/auth/LoginPage').then(({ LoginPage }) => ({ default: LoginPage })));
const AuthenticatedRoutes = lazy(() => import('./AuthenticatedRoutes'));

class RouteErrorBoundary extends Component<{ children: ReactNode; screen: string }, { failed: boolean }> {
  state = { failed: false };

  static getDerivedStateFromError() {
    return { failed: true };
  }

  render() {
    if (this.state.failed) {
      return <div className="edu-login-screen">
        <div className="edu-panel">
          <p role="alert">{this.props.screen} 화면을 표시하지 못했습니다. 새로고침해 다시 시도하세요.</p>
          <Button type="primary" onClick={() => window.location.reload()}>새로고침</Button>
        </div>
      </div>;
    }
    return this.props.children;
  }
}

export function AppRouter() {
  const { user, loading, sessionState, refreshMe, logout } = useAuth();

  if (loading) {
    return (
      <div className="edu-login-screen">
        <div className="edu-panel" role="status">
          {sessionState === 'loggingOut' ? '로그아웃 중입니다.' : '세션 정보를 확인하는 중입니다...'}
        </div>
      </div>
    );
  }

  if (sessionState === 'accountConflict') {
    return <div className="edu-login-screen">
      <div className="edu-panel">
        <p role="alert">현재 세션의 계정이 입력한 아이디와 다릅니다. 기존 세션을 종료한 뒤 다시 로그인해 주세요.</p>
        <Button type="primary" onClick={() => void logout()}>기존 세션 로그아웃</Button>
      </div>
    </div>;
  }

  if (sessionState === 'checkFailed' || sessionState === 'logoutFailed') {
    const ending = sessionState === 'logoutFailed';
    return <div className="edu-login-screen">
      <div className="edu-panel">
        <p role="alert">{ending
          ? '로그아웃 완료를 확인하지 못했습니다. 자리를 떠나기 전에 다시 시도해 주세요.'
          : '세션 정보를 확인하지 못했습니다. 연결 상태를 확인하고 다시 시도해 주세요.'}</p>
        <Button type="primary" onClick={() => { if (ending) void logout(); else void refreshMe(); }}>
          {ending ? '로그아웃 다시 시도' : '세션 확인 다시 시도'}
        </Button>
      </div>
    </div>;
  }

  const screen = user ? '업무' : '로그인';

  return (
    <RouteErrorBoundary key={screen} screen={screen}>
      <Suspense fallback={<div className="edu-login-screen">
        <div className="edu-panel" role="status">{screen} 화면을 불러오는 중입니다.</div>
      </div>}>
        {user ? <AuthenticatedRoutes user={user} /> : <LoginPage />}
      </Suspense>
    </RouteErrorBoundary>
  );
}
