# V63 线上发布命令

```bash
cd /opt/hengce-quant/deploy

# 1. 先备份数据库和当前发布产物
sudo bash scripts/backup.sh

# 2. 应用后端、PC、移动端、AKShare、运维文件，并把 SQL 落盘到 sql-releases/<时间>/
sudo bash scripts/apply-update.sh /opt/hengce-quant/deploy/hengce-update-all.tar.gz

# 3. 查看容器状态和健康检查
sudo bash scripts/health-check.sh
sudo bash scripts/post-deploy-verify.sh --public-url https://hengce.cloud
sudo docker compose ps
```

`apply-update.sh` 不会自动执行 SQL。确认备份成功后，先查看脚本目录，再逐个执行：

```bash
cd /opt/hengce-quant/deploy
ls -lhdt sql-releases/* | head

SQL_DIR=$(find sql-releases -mindepth 1 -maxdepth 1 -type d | sort | tail -n 1)
for f in "$SQL_DIR"/*.sql; do
  sudo bash scripts/apply-sql-upgrade.sh "$f" 20261015-v63 "V63 概念板块与研判升级" || exit 1
done

sudo docker compose restart backend
sudo bash scripts/health-check.sh
sudo bash scripts/post-deploy-verify.sh --public-url https://hengce.cloud
```

SQL 已执行过的脚本会按文件名和 SHA-256 自动跳过；同名但内容变化会中止，需要先确认，不要直接强制重跑。

本次概念功能上线后，进入标的中心执行一次“概念板块成分同步”。由于本次包含 AKShare Python 代码，`apply-update.sh` 会自动构建并重建 `akshare` 容器，不需要再手工单独重启；若日志显示构建失败，应先处理构建错误再执行同步。
