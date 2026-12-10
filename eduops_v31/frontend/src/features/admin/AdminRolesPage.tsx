import React, { useCallback, useEffect, useState } from 'react';
import { Button, Checkbox, Select, Space, Tag, Typography, message } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import type { RolesOverviewResponse } from '../../types/api';

export const AdminRolesPage: React.FC = () => {
  const { hasPermission } = useAuth();
  const [data, setData] = useState<RolesOverviewResponse | null>(null);
  const [selectedRole, setSelectedRole] = useState<string>('STAFF');
  const [draftPermissions, setDraftPermissions] = useState<string[]>([]);
  const [saving, setSaving] = useState(false);

  const canUpdate = hasPermission('ADMIN_ROLE', 'UPDATE');

  const loadRoles = useCallback(async () => {
    try {
      const res = await apiRequest<RolesOverviewResponse>('/api/admin/roles');
      setData(res);
      setDraftPermissions(res.rolePermissions[selectedRole] ?? []);
    } catch (err) {
      message.error(err instanceof ApiClientError ? err.message : '역할 권한 정보를 불러오지 못했습니다.');
    }
  }, [selectedRole]);

  useEffect(() => {
    void loadRoles();
  }, [loadRoles]);

  const handleRoleChange = (roleCode: string) => {
    setSelectedRole(roleCode);
    setDraftPermissions(data?.rolePermissions[roleCode] ?? []);
  };

  const handleToggle = (permKey: string, checked: boolean) => {
    setDraftPermissions((prev) =>
      checked ? Array.from(new Set([...prev, permKey])) : prev.filter((p) => p !== permKey),
    );
  };

  const handleSave = async () => {
    setSaving(true);
    try {
      await apiRequest(`/api/admin/roles/${encodeURIComponent(selectedRole)}/permissions`, {
        method: 'PUT',
        body: JSON.stringify({ permissions: draftPermissions }),
      });
      message.success(`${selectedRole} 역할 권한을 저장했습니다. 해당 역할 사용자의 세션이 갱신됩니다.`);
      await loadRoles();
    } catch (err) {
      message.error(err instanceof ApiClientError ? err.message : '권한 저장에 실패했습니다.');
    } finally {
      setSaving(false);
    }
  };

  if (!data) {
    return <div className="edu-panel">권한 매트릭스를 불러오는 중입니다...</div>;
  }

  return (
    <div className="edu-panel">
      <div className="edu-notice">
        기본 거부 원칙이 적용됩니다. 민감정보(주민번호/계좌/예금주) 복호화 권한은 관리자 및 슈퍼관리자에게도 자동 부여되지 않으며, 권한 변경 시 해당 역할 사용자의 활성 세션은 즉시 재인증을 요구합니다.
      </div>

      <div className="edu-grid-toolbar">
        <Space>
          <Typography.Text strong>대상 역할:</Typography.Text>
          <Select
            aria-label="대상 역할 선택"
            value={selectedRole}
            style={{ width: 220 }}
            options={data.roles.map((r) => ({ value: r.code, label: `${r.name} (${r.code})` }))}
            onChange={handleRoleChange}
          />
          <Tag>{draftPermissions.length}개 권한 활성</Tag>
        </Space>

        {canUpdate && (
          <Button
            type="primary"
            className="edu-primary-btn"
            loading={saving}
            onClick={() => void handleSave()}
          >
            역할 권한 저장
          </Button>
        )}
      </div>

      <div className="edu-table-wrap">
        <table className="edu-table">
          <colgroup>
            <col style={{ width: '90px' }} />
            <col style={{ width: '180px' }} />
            <col style={{ width: '160px' }} />
            <col />
          </colgroup>
          <thead>
            <tr>
              <th className="edu-align-center">허용</th>
              <th className="edu-align-left">리소스</th>
              <th className="edu-align-center">행위</th>
              <th className="edu-align-left">설명</th>
            </tr>
          </thead>
          <tbody>
            {data.catalog.map((item) => {
              const key = `${item.resource}:${item.action}`;
              const checked = draftPermissions.includes(key);
              return (
                <tr key={key}>
                  <td className="edu-align-center">
                    <Checkbox
                      checked={checked}
                      disabled={!canUpdate}
                      onChange={(e) => handleToggle(key, e.target.checked)}
                    />
                  </td>
                  <td className="edu-align-left">{item.resource}</td>
                  <td className="edu-align-center">
                    <Tag>{item.action}</Tag>
                  </td>
                  <td className="edu-align-left">{item.label}</td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
    </div>
  );
};
