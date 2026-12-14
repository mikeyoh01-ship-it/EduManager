import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, Button, Form, Input, Modal, Select, Space, Switch, Tag, message } from 'antd';
import dayjs from 'dayjs';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import { CommonDataGrid, type GridColumnMeta } from '../../components/CommonDataGrid/CommonDataGrid';
import type { AdminUserDto, ApiPageResponse, RoleDto } from '../../types/api';

export const AdminUsersPage: React.FC = () => {
  const { hasPermission } = useAuth();
  const [rows, setRows] = useState<AdminUserDto[]>([]);
  const [roles, setRoles] = useState<RoleDto[]>([]);
  const [rolesLoading, setRolesLoading] = useState(false);
  const [rolesError, setRolesError] = useState('');
  const [rolesRefresh, setRolesRefresh] = useState(0);
  const [totalCount, setTotalCount] = useState(0);
  const [totals, setTotals] = useState<Record<string, unknown>>({});
  const [loading, setLoading] = useState(true);
  const [listError, setListError] = useState('');
  const [refresh, setRefresh] = useState(0);

  const [keyword, setKeyword] = useState('');
  const [activeFilter, setActiveFilter] = useState<string>('ALL');
  const [roleFilter, setRoleFilter] = useState<string>('');
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(20);
  const [sort, setSort] = useState('createdAt,desc');
  const [selectedId, setSelectedId] = useState<string | null>(null);

  const [createOpen, setCreateOpen] = useState(false);
  const [editTarget, setEditTarget] = useState<AdminUserDto | null>(null);
  const [resetTarget, setResetTarget] = useState<AdminUserDto | null>(null);
  const [modalError, setModalError] = useState<string | null>(null);

  const [createForm] = Form.useForm();
  const [editForm] = Form.useForm();
  const [resetForm] = Form.useForm();

  const canCreate = hasPermission('ADMIN_USER', 'CREATE');
  const canUpdate = hasPermission('ADMIN_USER', 'UPDATE');
  const canDeactivate = hasPermission('ADMIN_USER', 'DEACTIVATE');
  const canManageSuperAdmin = hasPermission('ADMIN_USER', 'MANAGE_SUPER_ADMIN');
  const canReadRoles = hasPermission('ADMIN_ROLE', 'READ');
  const rolesUnavailable = canReadRoles && (rolesLoading || Boolean(rolesError));

  const fetchUsers = useCallback(async (signal: AbortSignal) => {
    setLoading(true);
    setListError('');
    setRows([]);
    setTotalCount(0);
    setTotals({});
    try {
      const params = new URLSearchParams({
        page: String(page),
        size: String(pageSize),
        sort,
      });
      if (keyword.trim()) params.set('keyword', keyword.trim());
      if (activeFilter === 'ACTIVE') params.set('active', 'true');
      if (activeFilter === 'INACTIVE') params.set('active', 'false');
      if (roleFilter) params.set('role', roleFilter);

      const res = await apiRequest<ApiPageResponse<AdminUserDto>>(`/api/admin/users?${params.toString()}`, { signal });
      if (signal.aborted) return;
      setRows(res.rows);
      setTotalCount(res.totalCount);
      setTotals(res.totals);
    } catch (err) {
      if (!signal.aborted) setListError(err instanceof ApiClientError ? err.message : '직원 목록 조회에 실패했습니다.');
    } finally {
      if (!signal.aborted) setLoading(false);
    }
  }, [page, pageSize, sort, keyword, activeFilter, roleFilter]);

  useEffect(() => {
    const request = new AbortController();
    void fetchUsers(request.signal);
    return () => request.abort();
  }, [fetchUsers, refresh]);

  useEffect(() => {
    if (!canReadRoles) {
      setRoles([]);
      setRolesError('');
      setRolesLoading(false);
      return;
    }
    const request = new AbortController();
    setRolesLoading(true);
    setRolesError('');
    apiRequest<{ roles: RoleDto[] }>('/api/admin/roles', { signal: request.signal })
      .then((res) => { if (!request.signal.aborted) setRoles(res.roles); })
      .catch((err: unknown) => {
        if (!request.signal.aborted) setRolesError(err instanceof ApiClientError ? err.message : '역할 목록 조회에 실패했습니다.');
      })
      .finally(() => { if (!request.signal.aborted) setRolesLoading(false); });
    return () => request.abort();
  }, [canReadRoles, rolesRefresh]);

  const rolesAlert = rolesError && <Alert type="error" showIcon message={rolesError} style={{ marginBottom: 12 }}
    action={<Button size="small" onClick={() => setRolesRefresh((value) => value + 1)}>역할 목록 다시 시도</Button>} />;

  const roleOptions = useMemo(
    () =>
      roles
        .filter((r) => canManageSuperAdmin || r.code !== 'SUPER_ADMIN')
        .map((r) => ({ value: r.code, label: `${r.name} (${r.code})` })),
    [roles, canManageSuperAdmin],
  );

  const columns = useMemo<GridColumnMeta<AdminUserDto>[]>(
    () => [
      {
        key: 'loginId',
        title: '아이디',
        align: 'left',
        width: 150,
        sortable: true,
        footerValue: () => `총 ${totalCount.toLocaleString('ko-KR')}명`,
      },
      {
        key: 'displayName',
        title: '이름',
        align: 'left',
        width: 140,
        sortable: true,
      },
      {
        key: 'roles',
        title: '역할',
        align: 'center',
        width: 200,
        renderCell: (row) => (
          <Space wrap size={4}>
            {row.roles.map((r) => (
              <Tag key={r} color={r === 'SUPER_ADMIN' ? 'volcano' : 'default'}>
                {r}
              </Tag>
            ))}
          </Space>
        ),
      },
      {
        key: 'active',
        title: '계정 상태',
        align: 'center',
        width: 110,
        renderCell: (row) =>
          row.active ? <Tag color="green">사용중</Tag> : <Tag color="red">중지</Tag>,
        footerValue: (t) => `활성 ${Number(t.activeUsers ?? 0).toLocaleString('ko-KR')}명`,
      },
      {
        key: 'mustChangePassword',
        title: '초기변경',
        align: 'center',
        width: 100,
        renderCell: (row) => (row.mustChangePassword ? <Tag color="orange">필요</Tag> : '완료'),
      },
      {
        key: 'failedLoginAttempts',
        title: '실패횟수',
        align: 'right',
        width: 95,
      },
      {
        key: 'lastLoginAt',
        title: '최근 로그인',
        align: 'center',
        width: 165,
        sortable: true,
        renderCell: (row) =>
          row.lastLoginAt ? dayjs(row.lastLoginAt).format('YYYY-MM-DD HH:mm') : <span className="edu-unconfirmed">미확인</span>,
      },
      {
        key: 'createdAt',
        title: '등록일',
        align: 'center',
        width: 150,
        sortable: true,
        renderCell: (row) => dayjs(row.createdAt).format('YYYY-MM-DD HH:mm'),
      },
      {
        key: 'actions',
        title: '관리',
        align: 'center',
        width: 220,
        renderCell: (row) => {
          const targetIsSuper = row.roles.includes('SUPER_ADMIN');
          const disabledByTier = targetIsSuper && !canManageSuperAdmin;
          return (
            <Space size="small" onClick={(e) => e.stopPropagation()}>
              {canUpdate && (
                <Button
                  size="small"
                  disabled={disabledByTier}
                  onClick={() => {
                    setModalError(null);
                    setEditTarget(row);
                    editForm.setFieldsValue({
                      displayName: row.displayName,
                      active: row.active,
                      roles: row.roles,
                    });
                  }}
                >
                  수정
                </Button>
              )}
              {canUpdate && (
                <Button
                  size="small"
                  disabled={disabledByTier}
                  onClick={() => {
                    setModalError(null);
                    setResetTarget(row);
                    resetForm.resetFields();
                  }}
                >
                  비번초기화
                </Button>
              )}
              {canDeactivate && row.active && (
                <Button
                  size="small"
                  danger
                  disabled={disabledByTier}
                  onClick={() => void handleDeactivate(row)}
                >
                  중지
                </Button>
              )}
            </Space>
          );
        },
      },
    ],
    [totalCount, canUpdate, canDeactivate, canManageSuperAdmin, editForm, resetForm],
  );

  const handleDeactivate = async (userRow: AdminUserDto) => {
    try {
      await apiRequest(`/api/admin/users/${userRow.id}/deactivate`, { method: 'POST' });
      message.success(`${userRow.displayName} 계정을 중지했습니다.`);
      setRefresh((value) => value + 1);
    } catch (err) {
      message.error(err instanceof ApiClientError ? err.message : '계정 중지에 실패했습니다.');
    }
  };

  const handleCreate = async (values: {
    loginId: string;
    displayName: string;
    initialPassword: string;
    roles: string[];
  }) => {
    setModalError(null);
    try {
      await apiRequest('/api/admin/users', {
        method: 'POST',
        body: JSON.stringify(values),
      });
      message.success('직원을 등록했습니다.');
      setCreateOpen(false);
      createForm.resetFields();
      setRefresh((value) => value + 1);
    } catch (err) {
      setModalError(err instanceof ApiClientError ? err.message : '직원 등록에 실패했습니다.');
    }
  };

  const handleEdit = async (values: {
    displayName: string;
    active: boolean;
    roles: string[];
  }) => {
    if (!editTarget) return;
    setModalError(null);
    try {
      await apiRequest(`/api/admin/users/${editTarget.id}`, {
        method: 'PATCH',
        body: JSON.stringify(values),
      });
      message.success('직원 정보를 수정했습니다.');
      setEditTarget(null);
      setRefresh((value) => value + 1);
    } catch (err) {
      setModalError(err instanceof ApiClientError ? err.message : '직원 수정에 실패했습니다.');
    }
  };

  const handleResetPassword = async (values: { temporaryPassword: string }) => {
    if (!resetTarget) return;
    setModalError(null);
    try {
      await apiRequest(`/api/admin/users/${resetTarget.id}/reset-password`, {
        method: 'POST',
        body: JSON.stringify(values),
      });
      message.success('임시 비밀번호를 설정했습니다. 다음 로그인 시 변경이 필요합니다.');
      setResetTarget(null);
    } catch (err) {
      setModalError(err instanceof ApiClientError ? err.message : '비밀번호 초기화에 실패했습니다.');
    }
  };

  return (
    <div className="edu-panel">
      {!createOpen && !editTarget && rolesAlert}
      {listError && <Alert type="error" showIcon message={listError}
        action={<Button size="small" disabled={loading} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
      <CommonDataGrid
        canDownload={hasPermission('ADMIN_USER', 'DOWNLOAD')}
        printFilters={[keyword.trim() && `검색어 ${keyword.trim()}`, roleFilter, activeFilter !== 'ALL' && (activeFilter === 'ACTIVE' ? '활성' : '비활성')]}
        menuKey="admin-users"
        columns={columns}
        rows={rows}
        totalCount={totalCount}
        totals={totals}
        page={page}
        pageSize={pageSize}
        sort={sort}
        keyword={keyword}
        loading={loading}
        loadFailed={!!listError}
        selectedRowId={selectedId}
        onKeywordChange={setKeyword}
        onPageChange={setPage}
        onPageSizeChange={setPageSize}
        onSortChange={setSort}
        onRowClick={(r) => setSelectedId(r.id)}
        onSearchSubmit={() => {
          setPage(1);
          setRefresh((value) => value + 1);
        }}
        filters={
          <>
            <Select
              aria-label="상태 필터"
              value={activeFilter}
              style={{ width: 120 }}
              options={[
                { value: 'ALL', label: '전체 상태' },
                { value: 'ACTIVE', label: '사용중' },
                { value: 'INACTIVE', label: '중지' },
              ]}
              onChange={(v) => {
                setActiveFilter(v);
                setPage(1);
              }}
            />
            <Select
              aria-label="역할 필터"
              allowClear
              loading={rolesLoading}
              placeholder="전체 역할"
              value={roleFilter || undefined}
              style={{ width: 160 }}
              options={roles.map((r) => ({ value: r.code, label: r.name }))}
              onChange={(v) => {
                setRoleFilter(v || '');
                setPage(1);
              }}
            />
          </>
        }
        actions={
          canCreate ? (
            <Button
              type="primary"
              className="edu-primary-btn"
              onClick={() => {
                setModalError(null);
                createForm.resetFields();
                setCreateOpen(true);
              }}
            >
              신규 직원 등록
            </Button>
          ) : undefined
        }
      />

      <Modal
        open={createOpen}
        title="신규 직원 등록"
        footer={null}
        onCancel={() => setCreateOpen(false)}
      >
        {modalError && <Alert type="error" showIcon message={modalError} style={{ marginBottom: 12 }} />}
        {createOpen && rolesAlert}
        <Form form={createForm} layout="vertical" onFinish={handleCreate}>
          <Form.Item label="아이디" name="loginId" rules={[{ required: true, message: '아이디를 입력해 주세요.' }]}>
            <Input />
          </Form.Item>
          <Form.Item label="이름" name="displayName" rules={[{ required: true, message: '이름을 입력해 주세요.' }]}>
            <Input />
          </Form.Item>
          <Form.Item
            label="초기 비밀번호 (12자 이상, 영문+숫자+특수문자)"
            name="initialPassword"
            rules={[{ required: true, min: 12, message: '최소 12자 이상 입력해 주세요.' }]}
          >
            <Input.Password />
          </Form.Item>
          <Form.Item label="역할" name="roles" rules={[{ required: true, message: '최소 1개 역할을 선택해 주세요.' }]}>
            <Select mode="multiple" options={roleOptions} loading={rolesLoading} disabled={rolesUnavailable} />
          </Form.Item>
          <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
            <Button onClick={() => setCreateOpen(false)}>취소</Button>
            <Button type="primary" htmlType="submit" className="edu-primary-btn" disabled={rolesUnavailable}>
              등록
            </Button>
          </div>
        </Form>
      </Modal>

      <Modal
        open={!!editTarget}
        title={`직원 정보 수정 (${editTarget?.loginId ?? ''})`}
        footer={null}
        onCancel={() => setEditTarget(null)}
      >
        {modalError && <Alert type="error" showIcon message={modalError} style={{ marginBottom: 12 }} />}
        {!!editTarget && rolesAlert}
        <Form form={editForm} layout="vertical" onFinish={handleEdit}>
          <Form.Item label="이름" name="displayName" rules={[{ required: true, message: '이름을 입력해 주세요.' }]}>
            <Input />
          </Form.Item>
          <Form.Item label="사용 여부" name="active" valuePropName="checked">
            <Switch checkedChildren="사용중" unCheckedChildren="중지" />
          </Form.Item>
          <Form.Item label="역할" name="roles" rules={[{ required: true, message: '최소 1개 역할을 선택해 주세요.' }]}>
            <Select mode="multiple" options={roleOptions} loading={rolesLoading} disabled={rolesUnavailable} />
          </Form.Item>
          <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
            <Button onClick={() => setEditTarget(null)}>취소</Button>
            <Button type="primary" htmlType="submit" className="edu-primary-btn" disabled={rolesUnavailable}>
              저장
            </Button>
          </div>
        </Form>
      </Modal>

      <Modal
        open={!!resetTarget}
        title={`비밀번호 초기화 (${resetTarget?.loginId ?? ''})`}
        footer={null}
        onCancel={() => setResetTarget(null)}
      >
        {modalError && <Alert type="error" showIcon message={modalError} style={{ marginBottom: 12 }} />}
        <Form form={resetForm} layout="vertical" onFinish={handleResetPassword}>
          <Form.Item
            label="임시 비밀번호 (12자 이상, 영문+숫자+특수문자)"
            name="temporaryPassword"
            rules={[{ required: true, min: 12, message: '최소 12자 이상 입력해 주세요.' }]}
          >
            <Input.Password />
          </Form.Item>
          <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
            <Button onClick={() => setResetTarget(null)}>취소</Button>
            <Button type="primary" htmlType="submit" className="edu-primary-btn">
              초기화
            </Button>
          </div>
        </Form>
      </Modal>
    </div>
  );
};
