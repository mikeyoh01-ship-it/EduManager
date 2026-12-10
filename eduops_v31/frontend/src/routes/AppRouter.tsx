import React, { useState } from 'react';
import { Navigate, Route, Routes, useLocation } from 'react-router-dom';
import { Result, Tabs } from 'antd';
import { AppLayout, MENU_ENTRIES } from '../app/AppLayout';
import { useAuth } from '../app/AuthContext';
import { AdminRolesPage } from '../features/admin/AdminRolesPage';
import { AdminUsersPage } from '../features/admin/AdminUsersPage';
import { AuditLogPage } from '../features/admin/AuditLogPage';
import { ForcePasswordChangeModal } from '../features/auth/ForcePasswordChangeModal';
import { LoginPage } from '../features/auth/LoginPage';
import { ExcelImportPage } from '../features/excel/ExcelImportPage';
import { OrganizationMasterPanel } from '../features/organization/OrganizationMasterPanel';
import { OrganizationHistoryPanel } from '../features/organization/OrganizationHistoryPanel';
import { CourseMasterPage } from '../features/course/CourseMasterPage';
import { CourseRunPage } from '../features/education/CourseRunPage';
import { DashboardPage } from '../features/dashboard/DashboardPage';
import { InstructorPage } from '../features/instructor/InstructorPage';
import { InstructorPaymentPage } from '../features/payment/InstructorPaymentPage';
import { PlatformContractPage } from '../features/platform/PlatformContractPage';
import { BookOrderPage } from '../features/books/BookOrderPage';
import { TaskChecklistPage } from '../features/task/TaskChecklistPage';

const ROUTE_SUBTITLES: Record<string, string> = {
  '/dashboard': '연도·분기별 교육·플랫폼 매출, 계약 강사료, 교재 순비용 및 정산 지연 현황',
  '/course-runs': '교육 개설·복제·일정·강사·교재·정산·증빙 관리',
  '/book-orders': '교재 주문 품목 및 출고 현황 조회',
  '/instructors': '강사 기본정보·전문분야 관리 및 배정 일정 조회',
  '/platform-contracts': '플랫폼 서비스 계약 현황 조회',
  '/tasks': '교육·교재·정산·플랫폼 업무 체크리스트 및 기한 관리',
  '/organization-history': '기관별 교육·교재·플랫폼·지급 통합 이력 조회',
  '/admin/courses': '표준 과정 마스터·개정 버전·사용중지·별칭 관리',
  '/admin/imports': '슈퍼관리자 전용 엑셀 양식 다운로드 및 파일 검증',
  '/admin/users': '직원 계정 등록, 역할 부여, 비밀번호 초기화 및 중지 관리',
  '/admin/roles': '역할별 메뉴/기능 최소 권한 매트릭스 관리',
  '/admin/audit': '보안·권한·업무 변경 감사 이력 조회 및 출력',
};

const PermissionGate: React.FC<{
  resource: string;
  action: string;
  children: React.ReactNode;
}> = ({ resource, action, children }) => {
  const { hasPermission } = useAuth();
  if (!hasPermission(resource, action)) {
    return (
      <div className="edu-panel">
        <Result
          status="403"
          title="접근 권한 없음 (403)"
          subTitle="해당 메뉴를 조회할 수 있는 권한이 부여되지 않았습니다."
        />
      </div>
    );
  }
  return <>{children}</>;
};

export const AppRouter: React.FC = () => {
  const { user, loading, hasPermission } = useAuth();
  const [passwordModalOpen, setPasswordModalOpen] = useState(false);
  const location = useLocation();

  if (loading) {
    return (
      <div className="edu-login-screen">
        <div className="edu-panel">세션 정보를 확인하는 중입니다...</div>
      </div>
    );
  }

  if (!user) {
    return <LoginPage />;
  }

  const firstAllowed =
    MENU_ENTRIES.find((m) => !m.resource || !m.action || hasPermission(m.resource, m.action))?.path ?? '/dashboard';

  const currentMenu = MENU_ENTRIES.find((m) => m.path === location.pathname);
  const pageTitle = currentMenu?.label ?? '교육사업 통합관리';
  const pageSubtitle = ROUTE_SUBTITLES[location.pathname] ?? '에듀인소프트 교육사업 통합관리 시스템 V3.1';

  return (
    <AppLayout
      title={pageTitle}
      subtitle={pageSubtitle}
      onOpenPasswordModal={() => setPasswordModalOpen(true)}
    >
      <Routes>
        <Route path="/" element={<Navigate to={firstAllowed} replace />} />
        <Route
          path="/dashboard"
          element={
            <PermissionGate resource="DASHBOARD" action="READ">
              <DashboardPage />
            </PermissionGate>
          }
        />
        <Route
          path="/course-runs"
          element={
            <PermissionGate resource="COURSE_RUN" action="READ">
              <CourseRunPage key={location.search} />
            </PermissionGate>
          }
        />
        <Route
          path="/book-orders"
          element={
            <PermissionGate resource="BOOK_ORDER" action="READ">
              <BookOrderPage />
            </PermissionGate>
          }
        />
        <Route
          path="/instructors"
          element={
            <PermissionGate resource="INSTRUCTOR" action="READ">
              <InstructorPage />
            </PermissionGate>
          }
        />
        <Route
          path="/platform-contracts"
          element={
            <PermissionGate resource="PLATFORM_CONTRACT" action="READ">
              <PlatformContractPage />
            </PermissionGate>
          }
        />
        <Route
          path="/instructor-payments"
          element={
            <PermissionGate resource="INSTRUCTOR_PAYMENT" action="READ">
              <InstructorPaymentPage />
            </PermissionGate>
          }
        />
        <Route
          path="/tasks"
          element={
            <PermissionGate resource="TASK" action="READ">
              <TaskChecklistPage />
            </PermissionGate>
          }
        />
        <Route
          path="/organization-history"
          element={
            <PermissionGate resource="ORGANIZATION_HISTORY" action="READ">
              <Tabs
                items={[
                  {
                    key: 'history',
                    label: '이력',
                    children: <OrganizationHistoryPanel />,
                  },
                  { key: 'master', label: '기관 기준정보', children: <OrganizationMasterPanel /> },
                ]}
              />
            </PermissionGate>
          }
        />
        <Route
          path="/admin/courses"
          element={
            <PermissionGate resource="COURSE_MASTER" action="READ">
              <CourseMasterPage />
            </PermissionGate>
          }
        />
        <Route
          path="/admin/imports"
          element={
            <PermissionGate resource="EXCEL_IMPORT" action="READ">
              <ExcelImportPage />
            </PermissionGate>
          }
        />
        <Route
          path="/admin/users"
          element={
            <PermissionGate resource="ADMIN_USER" action="READ">
              <AdminUsersPage />
            </PermissionGate>
          }
        />
        <Route
          path="/admin/roles"
          element={
            <PermissionGate resource="ADMIN_ROLE" action="READ">
              <AdminRolesPage />
            </PermissionGate>
          }
        />
        <Route
          path="/admin/audit"
          element={
            <PermissionGate resource="AUDIT" action="READ">
              <AuditLogPage />
            </PermissionGate>
          }
        />
        <Route path="*" element={<Navigate to={firstAllowed} replace />} />
      </Routes>

      <ForcePasswordChangeModal
        open={user.mustChangePassword || passwordModalOpen}
        forced={user.mustChangePassword}
        onClose={() => setPasswordModalOpen(false)}
      />
    </AppLayout>
  );
};
