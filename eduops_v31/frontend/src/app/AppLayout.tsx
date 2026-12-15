import React from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { Button, Space, Tag, Typography } from 'antd';
import { useAuth } from './AuthContext';

export interface MenuEntry {
  key: string;
  path: string;
  label: string;
  section?: 'MAIN' | 'ADMIN';
  resource?: string;
  action?: string;
}

export const MENU_ENTRIES: MenuEntry[] = [
  { key: 'dashboard', path: '/dashboard', label: '대시보드', section: 'MAIN', resource: 'DASHBOARD', action: 'READ' },
  { key: 'course-runs', path: '/course-runs', label: '교육현황', section: 'MAIN', resource: 'COURSE_RUN', action: 'READ' },
  { key: 'book-orders', path: '/book-orders', label: '교재현황', section: 'MAIN', resource: 'BOOK_ORDER', action: 'READ' },
  { key: 'instructors', path: '/instructors', label: '강사현황', section: 'MAIN', resource: 'INSTRUCTOR', action: 'READ' },
  { key: 'platform-contracts', path: '/platform-contracts', label: '플랫폼 도입현황', section: 'MAIN', resource: 'PLATFORM_CONTRACT', action: 'READ' },
  { key: 'instructor-payments', path: '/instructor-payments', label: '강사료 지급현황', section: 'MAIN', resource: 'INSTRUCTOR_PAYMENT', action: 'READ' },
  { key: 'tasks', path: '/tasks', label: '업무 체크리스트', section: 'MAIN', resource: 'TASK', action: 'READ' },
  { key: 'organization-history', path: '/organization-history', label: '기관별 이력', section: 'MAIN', resource: 'ORGANIZATION_HISTORY', action: 'READ' },
  { key: 'admin-courses', path: '/admin/courses', label: '과정관리', section: 'ADMIN', resource: 'COURSE_MASTER', action: 'READ' },
  { key: 'admin-imports', path: '/admin/imports', label: '엑셀 업로드', section: 'ADMIN', resource: 'EXCEL_IMPORT', action: 'READ' },
  { key: 'admin-migration', path: '/admin/migration', label: '이관 검토', section: 'ADMIN', resource: 'EXCEL_IMPORT', action: 'READ' },
  { key: 'admin-users', path: '/admin/users', label: '직원 및 권한 관리', section: 'ADMIN', resource: 'ADMIN_USER', action: 'READ' },
  { key: 'admin-roles', path: '/admin/roles', label: '역할 권한 매트릭스', section: 'ADMIN', resource: 'ADMIN_ROLE', action: 'READ' },
  { key: 'admin-audit', path: '/admin/audit', label: '감사 이력', section: 'ADMIN', resource: 'AUDIT', action: 'READ' },
];

interface AppLayoutProps {
  title: string;
  subtitle: string;
  onOpenPasswordModal: () => void;
  children: React.ReactNode;
}

export const AppLayout: React.FC<AppLayoutProps> = ({
  title,
  subtitle,
  onOpenPasswordModal,
  children,
}) => {
  const { user, logout, hasPermission } = useAuth();
  const location = useLocation();
  const navigate = useNavigate();

  const visibleMenus = MENU_ENTRIES.filter(
    (m) => !m.resource || !m.action || hasPermission(m.resource, m.action),
  );
  const mainMenus = visibleMenus.filter((m) => m.section === 'MAIN');
  const adminMenus = visibleMenus.filter((m) => m.section === 'ADMIN');

  return (
    <div className="edu-shell">
      <aside className="edu-sidebar" aria-label="주 메뉴">
        <div>
          <div className="edu-brand">
            <h1>
              EDU<span style={{ color: '#96705d' }}>IN</span>SOFT
            </h1>
            <small>교육사업 통합관리 V3.1</small>
          </div>

          <nav className="edu-nav">
            {mainMenus.map((item) => (
              <button
                key={item.key}
                type="button"
                className={`edu-nav-btn${location.pathname === item.path ? ' active' : ''}`}
                onClick={() => navigate(item.path)}
              >
                {item.label}
              </button>
            ))}

            {adminMenus.length > 0 && (
              <>
                <div className="edu-nav-section">관리자</div>
                {adminMenus.map((item) => (
                  <button
                    key={item.key}
                    type="button"
                    className={`edu-nav-btn${location.pathname === item.path ? ' active' : ''}`}
                    onClick={() => navigate(item.path)}
                  >
                    {item.label}
                  </button>
                ))}
              </>
            )}
          </nav>
        </div>

        <div className="edu-sidebar-footer">
          <div>한국 업무일: {user?.businessDate}</div>
          <div>기본 기간: {user?.businessYear}년</div>
        </div>
      </aside>

      <main className="edu-main">
        <header className="edu-header edu-no-print">
          <div>
            <h2>{title}</h2>
            <p>{subtitle}</p>
          </div>
          <Space wrap>
            <Typography.Text strong>{user?.displayName}</Typography.Text>
            <Typography.Text type="secondary">({user?.loginId})</Typography.Text>
            {user?.roles.map((r) => (
              <Tag key={r} color="default">
                {r}
              </Tag>
            ))}
            <Button onClick={onOpenPasswordModal}>비밀번호 변경</Button>
            <Button onClick={() => void logout()}>로그아웃</Button>
          </Space>
        </header>

        {children}
      </main>
    </div>
  );
};
