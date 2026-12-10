import type { ThemeConfig } from 'antd';

export const WARM_PALETTE = {
  pageBg: '#FCFAF7',
  sidebarBg: '#F5F0E9',
  sidebarBorder: '#E9E1D8',
  activeBg: '#E9DDCF',
  primaryBtnBg: '#E8CBBB',
  primaryBtnHover: '#E0C2AF',
  primaryBtnText: '#50392E',
  tableHeaderBg: '#F1E9DF',
  tableOddBg: '#FFFFFF',
  tableEvenBg: '#FAF5EE',
  tableHoverBg: '#F4ECE2',
  tableSelectedBg: '#EFE2D3',
  tableTotalBg: '#F1E7DB',
  textBody: '#50463E',
  textStrong: '#44352E',
  textMuted: '#77695E',
  border: '#E8DACB',
  inputBorder: '#DFCDBD',
  lateText: '#A12424',
  lateBg: '#FCE9E7',
} as const;

export const warmAntdTheme: ThemeConfig = {
  token: {
    colorPrimary: '#96705D',
    colorBgLayout: WARM_PALETTE.pageBg,
    colorBgContainer: '#FFFFFF',
    colorBgElevated: '#FFFDFA',
    colorText: WARM_PALETTE.textBody,
    colorTextHeading: WARM_PALETTE.textStrong,
    colorTextSecondary: WARM_PALETTE.textMuted,
    colorBorder: WARM_PALETTE.border,
    colorBorderSecondary: '#E9DED2',
    colorError: WARM_PALETTE.lateText,
    colorErrorBg: WARM_PALETTE.lateBg,
    borderRadius: 8,
    fontFamily: "'Malgun Gothic', 'Apple SD Gothic Neo', Arial, sans-serif",
    fontSize: 14,
  },
  components: {
    Button: {
      primaryColor: WARM_PALETTE.primaryBtnText,
      colorPrimary: WARM_PALETTE.primaryBtnBg,
      colorPrimaryHover: WARM_PALETTE.primaryBtnHover,
      colorPrimaryActive: '#D8B8A6',
      defaultBorderColor: '#E5D6C7',
      defaultColor: '#594437',
    },
    Input: {
      colorBorder: WARM_PALETTE.inputBorder,
      activeBorderColor: '#96705D',
      hoverBorderColor: '#C7A58F',
    },
    Select: {
      colorBorder: WARM_PALETTE.inputBorder,
    },
    Card: {
      colorBgContainer: '#FFFFFF',
      colorBorderSecondary: WARM_PALETTE.border,
    },
    Modal: {
      contentBg: '#FFFFFF',
      headerBg: '#FFFFFF',
    },
  },
};
