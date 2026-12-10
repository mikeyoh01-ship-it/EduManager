import React from 'react';
import { Card, Descriptions, Tag } from 'antd';

interface PlaceholderPageProps {
  title: string;
  phase: string;
  description: string;
  features: string[];
}

export const PlaceholderPage: React.FC<PlaceholderPageProps> = ({
  title,
  phase,
  description,
  features,
}) => {
  return (
    <Card>
      <Descriptions title={title} column={1} bordered size="small">
        <Descriptions.Item label="구현 단계">
          <Tag color="gold">{phase}</Tag>
        </Descriptions.Item>
        <Descriptions.Item label="모듈 설명">{description}</Descriptions.Item>
        <Descriptions.Item label="포함 기능">
          <ul style={{ margin: 0, paddingLeft: 18 }}>
            {features.map((f) => (
              <li key={f}>{f}</li>
            ))}
          </ul>
        </Descriptions.Item>
      </Descriptions>
    </Card>
  );
};
