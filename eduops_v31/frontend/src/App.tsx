import React from 'react';
import { BrowserRouter } from 'react-router-dom';
import { ConfigProvider } from 'antd';
import koKR from 'antd/locale/ko_KR';
import dayjs from 'dayjs';
import 'dayjs/locale/ko';
import { AuthProvider } from './app/AuthContext';
import { AppRouter } from './routes/AppRouter';
import { warmAntdTheme } from './theme/warmTheme';
import './theme/warm.css';

dayjs.locale('ko');

export const App: React.FC = () => {
  return (
    <ConfigProvider locale={koKR} theme={warmAntdTheme}>
      <BrowserRouter>
        <AuthProvider>
          <AppRouter />
        </AuthProvider>
      </BrowserRouter>
    </ConfigProvider>
  );
};

export default App;
