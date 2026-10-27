<template>
  <main class="pattern-sample-page">
    <header class="page-head">
      <div>
        <div class="eyebrow"><ExperimentOutlined /> 研究验证</div>
        <h1>行业样本验证</h1>
        <p>按行业均衡抽取真实标的，独立运行 K 线智能研判并持续积累 T+5、T+10、T+20 表现。</p>
      </div>
      <a-button @click="goMonitor"><SafetyCertificateOutlined />运行监控</a-button>
    </header>

    <a-alert class="purpose-alert" type="info" show-icon>
      <template #message>这个页面用于验证研判规则，不会直接改变推荐结果</template>
      <template #description>样本任务会按行业分层抽取标的，保存每次抽取、研判和失败原因。等前向表现成熟后，再用于比较规则和因子效果。</template>
    </a-alert>

    <section class="workflow-grid" aria-label="使用流程">
      <article v-for="(step, index) in steps" :key="step.title" class="workflow-step">
        <span class="step-index">0{{ index + 1 }}</span>
        <div>
          <h2>{{ step.title }}</h2>
          <p>{{ step.description }}</p>
        </div>
      </article>
    </section>

    <section class="guide-band">
      <div class="guide-head">
        <div>
          <h2>操作建议</h2>
          <span>首次使用按默认配置即可，样本越连续，前向验证越有参考价值。</span>
        </div>
        <div class="guide-tags">
          <a-tag color="blue">行业均衡</a-tag>
          <a-tag color="green">T+5 / T+10 / T+20</a-tag>
          <a-tag color="orange">独立留痕</a-tag>
        </div>
      </div>
      <div class="guide-columns">
        <div><strong>开始前</strong><span>先点“预览行业分布”，确认候选数量和行业覆盖正常。</span></div>
        <div><strong>执行中</strong><span>可暂停、继续或重试失败；失败记录不会阻断后续标的。</span></div>
        <div><strong>成熟后</strong><span>前向日期到齐后点“回填成熟表现”，再到因子配置比较规则。</span></div>
      </div>
    </section>

    <PatternSamplePanel />
  </main>
</template>

<script setup>
  import { useRouter } from 'vue-router';
  import { ExperimentOutlined, SafetyCertificateOutlined } from '@ant-design/icons-vue';
  import PatternSamplePanel from '../components/pattern-sample-panel.vue';

  const router = useRouter();
  const steps = [
    { title: '预览行业分布', description: '选择样本日期和目标数量，先检查候选标的与行业覆盖。' },
    { title: '启动样本任务', description: '系统按行业均衡抽取并运行 K 线智能研判，自动保存每个标的的结果。' },
    { title: '积累前向表现', description: '等待 T+5、T+10、T+20 到期，再回填成熟表现用于规则验证。' },
  ];

  function goMonitor() {
    router.push('/quant/monitor');
  }
</script>

<style scoped lang="less">
  .pattern-sample-page { min-height: 100%; padding: 20px 24px 36px; background: #f5f7f9; color: #20242a; }
  .page-head { display: flex; align-items: flex-end; justify-content: space-between; gap: 20px; margin-bottom: 16px; }
  .eyebrow { display: flex; align-items: center; gap: 6px; color: #1677ff; font-size: 12px; font-weight: 600; }
  h1 { margin: 6px 0 4px; font-size: 24px; line-height: 1.3; }
  .page-head p { margin: 0; color: #707780; font-size: 13px; }
  .purpose-alert { margin-bottom: 14px; }
  .workflow-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; margin-bottom: 14px; }
  .workflow-step { display: flex; gap: 12px; min-height: 94px; padding: 16px; border: 1px solid #e7ebf0; background: #fff; }
  .step-index { flex: 0 0 34px; height: 34px; border-radius: 50%; background: #e6f4ff; color: #1677ff; font-size: 13px; font-weight: 700; line-height: 34px; text-align: center; }
  .workflow-step h2 { margin: 0 0 6px; font-size: 14px; }
  .workflow-step p { margin: 0; color: #707780; font-size: 12px; line-height: 1.6; }
  .guide-band { margin-bottom: 14px; padding: 16px; border: 1px solid #e7ebf0; background: #fff; }
  .guide-head { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-bottom: 14px; }
  .guide-head h2 { margin: 0 0 4px; font-size: 15px; }
  .guide-head span { color: #707780; font-size: 12px; }
  .guide-tags { display: flex; flex-wrap: wrap; gap: 6px; justify-content: flex-end; }
  .guide-columns { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
  .guide-columns > div { display: flex; flex-direction: column; gap: 5px; padding: 11px 12px; background: #f8fafc; }
  .guide-columns strong { font-size: 12px; }
  .guide-columns span { color: #707780; font-size: 12px; line-height: 1.55; }
  @media (max-width: 900px) { .workflow-grid, .guide-columns { grid-template-columns: 1fr; } .page-head, .guide-head { align-items: flex-start; flex-direction: column; } .guide-tags { justify-content: flex-start; } }
  @media (max-width: 600px) { .pattern-sample-page { padding: 12px; } h1 { font-size: 21px; } }
</style>
