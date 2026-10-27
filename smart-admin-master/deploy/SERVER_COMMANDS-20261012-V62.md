# 2026-10-12 V54-V62 整体发布命令

本包默认上传到 `/opt/hengce-quant/deploy`，包含后端、PC、移动网页、AKShare、Nginx、运维脚本和小程序源码快照。

本次包包含 4 份用于补齐智能研判数据库结构和菜单的 SQL。必须先备份，再按文档顺序执行 SQL，最后发布应用。不要删除线上 MySQL 数据目录、备份目录或 `.env`。

## 上传后检查

```bash
cd /opt/hengce-quant/deploy
ls -lh hengce-update-all.tar.gz
sudo sha256sum hengce-update-all.tar.gz
sudo tar -tzf hengce-update-all.tar.gz | sed -n '1,100p'
sudo docker compose ps
```

如果包先上传到了 `/home/ubuntu/`：

```bash
sudo cp /home/ubuntu/hengce-update-all.tar.gz /opt/hengce-quant/deploy/
cd /opt/hengce-quant/deploy
```

## 备份和执行 SQL

```bash
cd /opt/hengce-quant/deploy
sudo bash scripts/backup.sh

SQL_STAGE="$(mktemp -d /tmp/hengce-sql.XXXXXX)"
sudo tar -xzf hengce-update-all.tar.gz -C "$SQL_STAGE"
sudo mkdir -p /opt/hengce-quant/deploy/sql
sudo cp "$SQL_STAGE/hengce-update/sql/"*.sql /opt/hengce-quant/deploy/sql/
sudo rm -rf "$SQL_STAGE"

for f in \
  sql/20260922_quant_pattern_manual_review.sql \
  sql/20260922_quant_pattern_manual_review_forward.sql \
  sql/20261010_quant_pattern_sample_task.sql \
  sql/20261010_quant_pattern_sample_menu.sql
do
  sudo bash scripts/apply-sql-upgrade.sh "$f" "20261012-pattern-sample" "补齐智能研判留痕、前向字段、行业样本任务和独立菜单"
done
```

## 发布和验收

```bash
cd /opt/hengce-quant/deploy
sudo bash scripts/backup.sh
sudo bash scripts/apply-update.sh /opt/hengce-quant/deploy/hengce-update-all.tar.gz
sudo bash scripts/health-check.sh
sudo bash scripts/post-deploy-verify.sh --public-url https://hengce.cloud
sudo docker compose ps
```

发布后查看日志：

```bash
cd /opt/hengce-quant/deploy
sudo docker compose logs --tail=120 backend
sudo docker compose logs --tail=120 nginx
sudo docker compose logs --tail=120 akshare
```

验证菜单和表结构：

```bash
cd /opt/hengce-quant/deploy
sudo docker compose exec -T mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"' <<'SQL'
SHOW TABLES LIKE 't_quant_pattern_manual_review';
SHOW TABLES LIKE 't_quant_pattern_sample_task';
SHOW TABLES LIKE 't_quant_pattern_sample_member';
SHOW COLUMNS FROM t_quant_pattern_manual_review LIKE 'review_source';
SELECT menu_id, menu_name, path, deleted_flag FROM t_menu WHERE menu_id IN (3060, 3061);
SELECT script_name, execute_status, finish_time
FROM t_quant_sql_upgrade_record
WHERE script_name IN (
  '20260922_quant_pattern_manual_review.sql',
  '20260922_quant_pattern_manual_review_forward.sql',
  '20261010_quant_pattern_sample_task.sql',
  '20261010_quant_pattern_sample_menu.sql'
)
ORDER BY record_id;
SQL
```

确认发布完成且不需要回滚后，可删除临时上传文件；不要删除 `/opt/hengce-quant/deploy` 下的生产包、备份或数据目录：

```bash
sudo rm -f /home/ubuntu/hengce-update-all.tar.gz
```

