import React from 'react';
import { ConfigProvider } from 'antd';
import koKR from 'antd/locale/ko_KR';
import { AuthProvider } from './app/AuthContext';
import { AppRouter } from './routes/AppRouter';
import { warmAntdTheme } from './theme/warmTheme';
import './theme/warm.css';

export const App: React.FC = () => {
  return (
    <ConfigProvider locale={koKR} theme={warmAntdTheme}>
      <AuthProvider>
        <AppRouter />
      </AuthProvider>
    </ConfigProvider>
  );
};

export default App;
