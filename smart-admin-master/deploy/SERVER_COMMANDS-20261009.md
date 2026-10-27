# 2026-10-09 本次发布线上执行命令

本包是应用增量发布包，包含后端、PC、移动网页、AKShare、Nginx、运维脚本、增量 SQL，以及微信小程序源码快照；不包含全量数据库、不包含 `.env`、密钥或本地数据。默认线上目录为 `/opt/hengce-quant/deploy`。

> 发布状态：用户已确认本包完成线上发布。以下命令保留为复核、重发或回滚用；不要在未确认备份和当前容器状态前重复执行整套发布。

## 1. 上传并检查

```bash
cd /opt/hengce-quant/deploy
ls -lh hengce-release-20261009-1740.tar.gz
tar -tzf hengce-release-20261009-1740.tar.gz | sed -n '1,80p'
sudo docker compose ps
```

## 2. 先备份

```bash
cd /opt/hengce-quant/deploy
sudo bash scripts/backup.sh
```

## 3. 执行包内增量 SQL

SQL 由 `scripts/apply-sql-upgrade.sh` 按脚本名和 SHA-256 登记，已经成功执行过的同 checksum 脚本会自动跳过。

```bash
cd /opt/hengce-quant/deploy
for f in \
  sql/20260903_quant_candidate_drift_monitor_upgrade.sql \
  sql/20260903_quant_intraday_replay_metrics_upgrade.sql \
  sql/20260908_quant_close_confirmation_job_upgrade.sql \
  sql/20260920_quant_research_forward_run.sql \
  sql/20260920_quant_research_portfolio_snapshot.sql \
  sql/20260921_quant_research_promotion_review.sql \
  sql/20260922_quant_candidate_manual_review.sql \
  sql/20260922_quant_pattern_manual_review.sql \
  sql/20260922_quant_pattern_manual_review_forward.sql
do
  sudo bash scripts/apply-sql-upgrade.sh "$f" "20261009-all" "2026-10-09 本次量化系统增量升级"
done
```

如果某个 SQL 提示同名但 checksum 不同并中止，不要强制重放；先核对线上已经执行的脚本版本。

## 4. 应用发布

```bash
cd /opt/hengce-quant/deploy
sudo bash scripts/apply-update.sh /opt/hengce-quant/deploy/hengce-release-20261009-1740.tar.gz
```

脚本会自动备份当前应用文件、替换后端/PC/移动网页/AKShare/Nginx/运维脚本，并执行发布后检查。

## 5. 发布后验收

```bash
cd /opt/hengce-quant/deploy
sudo docker compose ps
sudo bash scripts/post-deploy-verify.sh --public-url https://hengce.cloud
sudo docker compose logs --tail=120 backend
sudo docker compose logs --tail=120 nginx
sudo docker compose logs --tail=120 akshare
```

本次发布不会启动日K、财务或历史状态同步任务，也不会修改正式因子权重、候选排序或交易配置。

## 6. 微信小程序

包内 `miniprogram/` 是源码快照，不会被服务器 Docker 发布脚本自动替换。由于本机本轮未执行可用的 `uni` 构建，需在有小程序依赖的环境中单独构建并上传微信体验版/正式版：

```bash
cd miniprogram
npm ci
npm run build:mp-weixin
```
