import assert from 'node:assert/strict';
import test from 'node:test';
import { createI18n } from 'vue-i18n';

test('vue-i18n 11 在 Composition 模式下保持中英文切换与回退行为', () => {
  const i18n = createI18n({
    legacy: false,
    locale: 'zh-CN',
    fallbackLocale: 'zh-CN',
    missingWarn: false,
    fallbackWarn: false,
    messages: {
      'zh-CN': {
        common: {
          status: '状态',
          fallbackOnly: '中文回退',
        },
      },
      'en-US': {
        common: {
          status: 'Status',
        },
      },
    },
  });

  assert.equal(i18n.mode, 'composition');
  assert.equal(i18n.global.t('common.status'), '状态');

  i18n.global.locale.value = 'en-US';
  assert.equal(i18n.global.t('common.status'), 'Status');
  assert.equal(i18n.global.t('common.fallbackOnly'), '中文回退');
});
