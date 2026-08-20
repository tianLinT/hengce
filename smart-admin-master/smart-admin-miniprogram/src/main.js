import { createSSRApp } from 'vue';
import App from './App.vue';
import './styles/common.css';
import { reportRuntimeError } from './lib/runtime-guard';

export function createApp() {
  const app = createSSRApp(App);
  app.config.errorHandler = (error, instance, info) => {
    reportRuntimeError(error, info || 'Vue页面异常');
  };
  return { app };
}
