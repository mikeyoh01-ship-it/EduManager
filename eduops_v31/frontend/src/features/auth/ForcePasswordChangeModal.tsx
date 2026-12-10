import React, { useState } from 'react';
import { Alert, Button, Form, Input, Modal } from 'antd';
import { ApiClientError, apiRequest, clearCachedCsrf } from '../../api/client';
import { useAuth } from '../../app/AuthContext';
import type { AuthMeResponse } from '../../types/api';

interface Props {
  open: boolean;
  forced: boolean;
  onClose: () => void;
}

export const ForcePasswordChangeModal: React.FC<Props> = ({ open, forced, onClose }) => {
  const { setUser } = useAuth();
  const [form] = Form.useForm();
  const [submitting, setSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const handleSubmit = async (values: {
    currentPassword: string;
    newPassword: string;
    confirmPassword: string;
  }) => {
    setErrorMessage(null);
    setSubmitting(true);
    try {
      const updated = await apiRequest<AuthMeResponse>('/api/auth/change-password', {
        method: 'POST',
        body: JSON.stringify({
          currentPassword: values.currentPassword,
          newPassword: values.newPassword,
        }),
      });
      clearCachedCsrf();
      setUser(updated);
      form.resetFields();
      onClose();
    } catch (err) {
      if (err instanceof ApiClientError) {
        setErrorMessage(err.message);
      } else {
        setErrorMessage('비밀번호 변경 중 오류가 발생했습니다.');
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Modal
      open={open}
      title={forced ? '초기 비밀번호 변경 필수' : '비밀번호 변경'}
      closable={!forced}
      maskClosable={!forced}
      footer={null}
      onCancel={onClose}
    >
      <div className="edu-notice">
        비밀번호는 영문, 숫자, 특수문자를 모두 포함하여 최소 12자 이상이어야 합니다.
      </div>
      {errorMessage && (
        <Alert type="error" showIcon message={errorMessage} style={{ marginBottom: 12 }} />
      )}
      <Form form={form} layout="vertical" onFinish={handleSubmit}>
        <Form.Item
          label="현재 비밀번호"
          name="currentPassword"
          rules={[{ required: true, message: '현재 비밀번호를 입력해 주세요.' }]}
        >
          <Input.Password autoComplete="current-password" />
        </Form.Item>

        <Form.Item
          label="새 비밀번호"
          name="newPassword"
          rules={[
            { required: true, message: '새 비밀번호를 입력해 주세요.' },
            { min: 12, message: '최소 12자 이상 입력해 주세요.' },
          ]}
        >
          <Input.Password autoComplete="new-password" />
        </Form.Item>

        <Form.Item
          label="새 비밀번호 확인"
          name="confirmPassword"
          dependencies={['newPassword']}
          rules={[
            { required: true, message: '새 비밀번호를 다시 입력해 주세요.' },
            ({ getFieldValue }) => ({
              validator(_, value) {
                if (!value || getFieldValue('newPassword') === value) {
                  return Promise.resolve();
                }
                return Promise.reject(new Error('새 비밀번호가 일치하지 않습니다.'));
              },
            }),
          ]}
        >
          <Input.Password autoComplete="new-password" />
        </Form.Item>

        <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
          {!forced && <Button onClick={onClose}>취소</Button>}
          <Button type="primary" htmlType="submit" loading={submitting} className="edu-primary-btn">
            비밀번호 저장
          </Button>
        </div>
      </Form>
    </Modal>
  );
};
