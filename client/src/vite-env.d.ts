/// <reference types="vite/client" />
interface Window {
  airshare: {
    selectFiles: () => Promise<{
      canceled: boolean;
      files: {
        path: string;
        name: string;
        size: number;
      }[];
    }>;
  };
}