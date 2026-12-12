import React, { useState } from 'react';
import { Alert, Button, Form, Input, Typography } from 'antd';
import { ApiClientError, LoginPreparationError } from '../../api/client';
import { useAuth } from '../../app/AuthContext';

export const LoginPage: React.FC = () => {
  const { login, sessionState } = useAuth();
  const [form] = Form.useForm<{ loginId: string; password: string }>();
  const [submitting, setSubmitting] = useState(false);
  const [loginError, setLoginError] = useState<string | null>(null);
  const errorMessage = loginError ?? (!submitting && sessionState === 'loginMissing'
    ? '로그인 상태를 확인했지만 활성 세션이 없습니다. 다시 로그인해 주세요.' : null);

  const handleFinish = async (values: { loginId: string; password: string }) => {
    setLoginError(null);
    setSubmitting(true);
    try {
      const session = await login(values.loginId, values.password);
      if (!session) form.resetFields(['password']);
    } catch (err) {
      if (err instanceof LoginPreparationError) form.resetFields(['password']);
      if (err instanceof ApiClientError || err instanceof LoginPreparationError) {
        setLoginError(err.message);
      } else {
        setLoginError('로그인 요청 중 오류가 발생했습니다.');
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <section className="edu-login-screen">
      <div className="edu-login-card">
        <Typography.Title level={2} style={{ margin: 0, color: '#44352e' }}>
          EDU<span style={{ color: '#96705d' }}>IN</span>SOFT
        </Typography.Title>
        <Typography.Paragraph style={{ color: '#79665a', marginTop: 4, marginBottom: 18 }}>
          교육사업 통합관리 시스템 V3.1 · 직원 로그인
        </Typography.Paragraph>

        <div className="edu-notice">
          부여받은 개인 계정으로 로그인하세요. 15분 미사용 시 자동 로그아웃되며 5회 연속 실패 시 일시 잠금됩니다.
        </div>

        {errorMessage && (
          <Alert
            type="error"
            showIcon
            message={errorMessage}
            style={{ marginBottom: 16 }}
          />
        )}

        <Form form={form} layout="vertical" onFinish={handleFinish} autoComplete="on">
          <Form.Item
            label="아이디"
            name="loginId"
            rules={[{ required: true, message: '아이디를 입력해 주세요.' }]}
          >
            <Input autoComplete="username" placeholder="직원 아이디" />
          </Form.Item>

          <Form.Item
            label="비밀번호"
            name="password"
            rules={[{ required: true, message: '비밀번호를 입력해 주세요.' }]}
          >
            <Input.Password autoComplete="current-password" placeholder="비밀번호 (12자 이상)" />
          </Form.Item>

          <Button
            type="primary"
            htmlType="submit"
            block
            loading={submitting}
            className="edu-primary-btn"
            style={{ height: 42, marginTop: 6 }}
          >
            로그인
          </Button>
        </Form>
      </div>
    </section>
  );
};
