<script>
import { ensureTabBarVisible, reportRuntimeError } from './lib/runtime-guard';

export default {
  onShow() {
    ensureTabBarVisible();
  },
  onError(error) {
    reportRuntimeError(error, '小程序运行异常');
  },
  onUnhandledRejection(event) {
    reportRuntimeError(event?.reason || event, '小程序未处理请求异常');
  },
};
</script>

<style>
page {
  min-height: 100%;
  background: #f3f5f7;
  color: #242a31;
  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", "PingFang SC", "Microsoft YaHei", sans-serif;
  font-size: 28rpx;
}
button::after { border: 0; }
</style>
