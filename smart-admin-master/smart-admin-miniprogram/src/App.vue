<script>
import { TOKEN_KEY } from '@/lib/session';

export default {
  onLaunch() {
    if (uni.getStorageSync(TOKEN_KEY)) {
      setTimeout(() => uni.switchTab({ url: '/pages/home/index' }), 0);
    }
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
