<template>
  <div class="projection-wrap">
    <div class="chart-caption"><strong>历史收盘与模型采样路径</strong><span>灰线：{{ snapshot.request.sample_count }}条采样 · 紫色：中位线及P05～P95逐日分位带</span></div>
    <div ref="chartElement" class="projection-chart" role="img" aria-label="Kronos离线研究走势图，历史实线、未来采样虚线与逐日分位带"></div>
    <div class="horizon-grid">
      <div v-for="item in snapshot.summaries" :key="item.horizon">
        <span>T+{{ item.horizon }} 采样中位收益</span>
        <strong :class="item.medianPct > 0 ? 'positive' : item.medianPct < 0 ? 'negative' : ''">{{ pct(item.medianPct) }}</strong>
        <small>P05 {{ pct(item.p05Pct) }} / P95 {{ pct(item.p95Pct) }}</small>
        <small>采样上涨比例 {{ (item.sampleUpFraction * 100).toFixed(1) }}% · 非真实胜率</small>
      </div>
    </div>
    <p>逐日分位带不是整条路径的联合置信范围；收益相对输入最后收盘，未计成交限制、费用和滑点。</p>
  </div>
</template>

<script setup>
  import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
  import * as echarts from 'echarts';
  const props = defineProps({ snapshot: { type: Object, required: true } });
  const chartElement = ref();
  let chart, observer;
  const pct = (value) => `${value > 0 ? '+' : ''}${value.toFixed(2)}%`;
  function render() {
    if (!chartElement.value) return;
    chart ||= echarts.init(chartElement.value);
    const snapshot = props.snapshot, history = snapshot.request.bars.slice(-60);
    const count = history.length, anchor = history.at(-1).close;
    const dates = [...history.map((bar) => bar.date), ...snapshot.request.prediction_dates];
    const projected = (values) => [...Array(count - 1).fill(null), anchor, ...values];
    const series = [{ name: '历史收盘', type: 'line', showSymbol: false, data: [...history.map((bar) => bar.close), ...Array(20).fill(null)],
      lineStyle: { color: '#67c5f1', width: 2 }, itemStyle: { color: '#67c5f1' },
      markLine: { symbol: 'none', data: [{ xAxis: snapshot.request.data_cutoff }], lineStyle: { color: '#c6b3ed', type: 'dotted' }, label: { formatter: '推演起点', color: '#c6b3ed' } } }];
    snapshot.response.paths.forEach((path, index) => series.push({ name: `采样${index + 1}`, type: 'line', showSymbol: false,
      data: projected(path.map((bar) => bar.close)), lineStyle: { color: '#a2a4b6', width: 1, opacity: .18, type: 'dashed' }, silent: true }));
    series.push({ name: 'P05', type: 'line', showSymbol: false, stack: 'band', stackStrategy: 'all',
      data: projected(snapshot.projection.map((point) => point.p05)), lineStyle: { color: '#9372ce', width: 1, type: 'dashed' } },
    { name: '分位宽度', type: 'line', showSymbol: false, stack: 'band', stackStrategy: 'all',
      data: [...Array(count - 1).fill(null), 0, ...snapshot.projection.map((point) => point.p95 - point.p05)],
      lineStyle: { opacity: 0 }, areaStyle: { color: '#a783ec', opacity: .16 }, silent: true },
    { name: 'P95', type: 'line', showSymbol: false, data: projected(snapshot.projection.map((point) => point.p95)), lineStyle: { color: '#9372ce', width: 1, type: 'dashed' } },
    { name: '采样中位线', type: 'line', showSymbol: false, data: projected(snapshot.projection.map((point) => point.median)),
      lineStyle: { color: '#d1a9ff', width: 2, type: 'dashed' } });
    chart.setOption({ animation: false, backgroundColor: 'transparent', grid: { left: 70, right: 24, top: 32, bottom: 48 },
      tooltip: { trigger: 'axis', backgroundColor: '#20242d', textStyle: { color: '#e0e4ef', fontSize: 11 },
        formatter: (items) => [items[0]?.axisValue || '', ...items.filter((item) => ['历史收盘', 'P05', 'P95', '采样中位线'].includes(item.seriesName) && typeof item.value === 'number')
          .map((item) => `${item.seriesName}：${item.value.toFixed(3)}`)].join('<br>') },
      xAxis: { type: 'category', data: dates, boundaryGap: false, axisLabel: { color: '#a5afc0', fontSize: 10 }, axisLine: { lineStyle: { color: '#3c4452' } } },
      yAxis: { type: 'value', scale: true, axisLabel: { color: '#a5afc0', fontSize: 10 }, splitLine: { lineStyle: { color: '#2a3240' } } }, series }, true);
  }
  onMounted(() => { render(); observer = new ResizeObserver(() => chart?.resize()); observer.observe(chartElement.value); });
  watch(() => props.snapshot.id, async () => { await nextTick(); render(); });
  onBeforeUnmount(() => { observer?.disconnect(); chart?.dispose(); });
</script>

<style scoped>
  .projection-wrap { margin: 0 12px 12px; padding: 12px; border: 1px solid #3a3a51; border-radius: 10px; background: #171c26; }
  .chart-caption { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 8px; font-size: 12px; color: #d7dced; }
  .chart-caption span, small { color: #a6b1c4; font-size: 11px; }
  .projection-chart { height: 330px; width: 100%; }
  .horizon-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px; }
  .horizon-grid > div { padding: 12px; border: 1px solid #363d4f; border-radius: 8px; }
  .horizon-grid span, small { display: block; font-size: 11px; }
  .horizon-grid strong { display: block; margin: 5px 0; color: #d9deed; font-size: 18px; }
  .horizon-grid .positive { color: #ff656b; } .horizon-grid .negative { color: #41d69b; }
  p { color: #ada4c4; font-size: 11px; margin: 10px 0 0; }
</style>
