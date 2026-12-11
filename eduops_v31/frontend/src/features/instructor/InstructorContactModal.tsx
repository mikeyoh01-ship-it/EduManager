import { useEffect, useState } from 'react';
import { Alert, Button, Form, Input, Modal, Spin } from 'antd';
import { ApiClientError, apiRequest } from '../../api/client';

interface ContactFields {
  phone: string | null;
  email: string | null;
}

interface Contact extends ContactFields {
  version: number;
}

export function InstructorContactModal({ id, name, canUpdate, onClose, onSaved }: {
  id: string;
  name: string;
  canUpdate: boolean;
  onClose: () => void;
  onSaved: () => void;
}) {
  const [form] = Form.useForm<ContactFields>();
  const [version, setVersion] = useState<number>();
  const [saving, setSaving] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [loadError, setLoadError] = useState('');
  const [refresh, setRefresh] = useState(0);
  const [stale, setStale] = useState(false);
  const path = `/api/instructors/${id}/contact`;

  useEffect(() => {
    const request = new AbortController();
    setLoading(true);
    setLoadError('');
    setVersion(undefined);
    apiRequest<Contact>(path, { signal: request.signal, cache: 'no-store' })
      .then((contact) => {
        if (request.signal.aborted) return;
        form.setFieldsValue({ phone: contact.phone ?? '', email: contact.email ?? '' });
        setVersion(contact.version);
      })
      .catch((cause: unknown) => {
        if (!request.signal.aborted) {
          setLoadError(cause instanceof ApiClientError ? cause.message : '연락처를 불러오지 못했습니다.');
        }
      })
      .finally(() => { if (!request.signal.aborted) setLoading(false); });
    return () => request.abort();
  }, [form, path, refresh]);

  async function save(fields: ContactFields) {
    if (!canUpdate || version === undefined || saving || stale) return;
    setSaving(true);
    setError('');
    try {
      await apiRequest<void>(path, {
        method: 'PATCH',
        cache: 'no-store',
        body: JSON.stringify({
          version,
          phone: fields.phone?.trim() || null,
          email: fields.email?.trim() || null,
        }),
      });
      onSaved();
    } catch (cause) {
      if (cause instanceof ApiClientError && cause.status === 409) {
        setStale(true);
        setError('다른 변경 사항이 저장되었습니다. 연락처 창을 닫고 다시 열어 주세요.');
      } else {
        setError(cause instanceof ApiClientError ? cause.message : '연락처를 저장하지 못했습니다.');
      }
    } finally {
      setSaving(false);
    }
  }

  return (
    <Modal open forceRender title={`${name} · 연락처`} onCancel={() => { if (!saving) onClose(); }}
      closable={!saving} footer={canUpdate ? undefined : null} okText="저장" cancelText="닫기"
      onOk={() => form.submit()} confirmLoading={saving}
      okButtonProps={{ disabled: version === undefined || stale }} cancelButtonProps={{ disabled: saving }}>
      {error && <Alert type="error" showIcon message={error} />}
      {loadError && <Alert type="error" showIcon message={loadError}
        action={<Button size="small" disabled={loading} onClick={() => setRefresh((value) => value + 1)}>다시 시도</Button>} />}
      <Spin spinning={loading}>
        <Form form={form} layout="vertical" autoComplete="off" onFinish={save}
          disabled={!canUpdate || version === undefined || stale || saving}>
          <Form.Item label="전화번호" name="phone" rules={[{
            pattern: /^[0-9+(). /#-]*$/, message: '전화번호에 사용할 수 있는 문자만 입력해 주세요.',
          }]}>
            <Input type="tel" maxLength={50} />
          </Form.Item>
          <Form.Item label="이메일" name="email" rules={[{
            type: 'email', transform: (value: string | null) => value?.trim(),
            message: '이메일 형식을 확인해 주세요.',
          }]}>
            <Input type="email" maxLength={254} />
          </Form.Item>
        </Form>
      </Spin>
    </Modal>
  );
}
