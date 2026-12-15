import React, { lazy, Suspense, useState } from 'react';
import { BrowserRouter, Navigate, Route, Routes, useLocation } from 'react-router-dom';
import dayjs from 'dayjs';
import 'dayjs/locale/ko';
import { Result, Tabs } from 'antd';
import { AppLayout, MENU_ENTRIES } from '../app/AppLayout';
import { useAuth } from '../app/AuthContext';
import type { AuthMeResponse } from '../types/api';

dayjs.locale('ko');

const ForcePasswordChangeModal = lazy(() => import('../features/auth/ForcePasswordChangeModal')
  .then((module) => ({ default: module.ForcePasswordChangeModal })));
const AdminRolesPage = lazy(() => import('../features/admin/AdminRolesPage').then((module) => ({ default: module.AdminRolesPage })));
const AdminUsersPage = lazy(() => import('../features/admin/AdminUsersPage').then((module) => ({ default: module.AdminUsersPage })));
const AuditLogPage = lazy(() => import('../features/admin/AuditLogPage').then((module) => ({ default: module.AuditLogPage })));
const ExcelImportPage = lazy(() => import('../features/excel/ExcelImportPage').then((module) => ({ default: module.ExcelImportPage })));
const MigrationReviewPage = lazy(() => import('../features/admin/MigrationReviewPage'));
const OrganizationMasterPanel = lazy(() => import('../features/organization/OrganizationMasterPanel').then((module) => ({ default: module.OrganizationMasterPanel })));
const OrganizationHistoryPanel = lazy(() => import('../features/organization/OrganizationHistoryPanel').then((module) => ({ default: module.OrganizationHistoryPanel })));
const CourseMasterPage = lazy(() => import('../features/course/CourseMasterPage').then((module) => ({ default: module.CourseMasterPage })));
const CourseRunPage = lazy(() => import('../features/education/CourseRunPage').then((module) => ({ default: module.CourseRunPage })));
const DashboardPage = lazy(() => import('../features/dashboard/DashboardPage').then((module) => ({ default: module.DashboardPage })));
const InstructorPage = lazy(() => import('../features/instructor/InstructorPage').then((module) => ({ default: module.InstructorPage })));
const InstructorPaymentPage = lazy(() => import('../features/payment/InstructorPaymentPage').then((module) => ({ default: module.InstructorPaymentPage })));
const PlatformContractPage = lazy(() => import('../features/platform/PlatformContractPage').then((module) => ({ default: module.PlatformContractPage })));
const BookOrderPage = lazy(() => import('../features/books/BookOrderPage').then((module) => ({ default: module.BookOrderPage })));
const BookCatalogPanel = lazy(() => import('../features/books/BookCatalogPanel').then(module => ({ default: module.BookCatalogPanel })));
const TaskChecklistPage = lazy(() => import('../features/task/TaskChecklistPage').then((module) => ({ default: module.TaskChecklistPage })));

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
  '/admin/migration': '원본 행별 매핑 결정과 교육·강사료 이관 결과 대조',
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
  return (
    <Suspense fallback={<div className="edu-panel" role="status">화면을 불러오는 중입니다.</div>}>
      {children}
    </Suspense>
  );
};

export default function AuthenticatedRoutes({ user }: { user: AuthMeResponse }) {
  return <BrowserRouter><WorkspaceRoutes user={user} /></BrowserRouter>;
}

function WorkspaceRoutes({ user }: { user: AuthMeResponse }) {
  const { hasPermission } = useAuth();
  const [passwordModalOpen, setPasswordModalOpen] = useState(false);
  const location = useLocation();

  const passwordDialog = (user.mustChangePassword || passwordModalOpen) && (
    <Suspense fallback={<div className="edu-panel" role="status">비밀번호 변경 화면을 불러오는 중입니다.</div>}>
      <ForcePasswordChangeModal open forced={user.mustChangePassword} onClose={() => setPasswordModalOpen(false)} />
    </Suspense>
  );
  if (user.mustChangePassword) return passwordDialog;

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
              {hasPermission('BOOK_ORDER', 'MANAGE_CATALOG') ? <Tabs items={[
                { key: 'orders', label: '교재 주문', children: <BookOrderPage /> },
                { key: 'books', label: '도서 기준정보', children: <BookCatalogPanel kind="BOOK" /> },
                { key: 'suppliers', label: '공급처 기준정보', children: <BookCatalogPanel kind="SUPPLIER" /> },
              ]} /> : <BookOrderPage />}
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
          path="/admin/migration"
          element={<PermissionGate resource="EXCEL_IMPORT" action="READ">
            <MigrationReviewPage />
          </PermissionGate>}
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

      {passwordDialog}
    </AppLayout>
  );
}
