# 衡策量化部署与更新手册（腾讯云 + OrcaTerm）

## 快速入口

- [发布运维手册](./发布运维手册.md)：日常 PC、移动端、后端、SQL 发布，以及线上状态、日志、重启和回滚。
- [给 AI 的构建发包手册](./给AI的构建发包手册.md)：可直接复制给 AI 的构建、验包和线上交付提示词。

## 域名与 HTTPS（hengce.cloud）

当前生产入口统一为：

- PC：`https://hengce.cloud/`
- 移动端：`https://hengce.cloud/mobile/`
- API：`https://hengce.cloud/api/`
- `http://hengce.cloud`、`http://www.hengce.cloud` 和
  `https://www.hengce.cloud` 会跳转到主域名。

前端生产配置使用相对地址 `/api`，因此切换域名不需要重新修改或构建前端；
Java、AKShare、MySQL 和 Redis 也继续使用 Docker 内网地址。

### 首次从 IP 切换到域名

1. 确认 `hengce.cloud` 和 `www.hengce.cloud` 的 A 记录都指向
   `124.223.103.178`。截图中两条记录已经正常，但仍建议从本地执行
   `nslookup hengce.cloud` 再确认公网解析结果。
2. 在腾讯云申请一张同时包含这两个域名的证书。若控制台分别申请证书，
   应合并使用能覆盖两个名称的证书，否则访问 `https://www.hengce.cloud`
   会先出现证书名称不匹配，无法依靠跳转修复。
3. 下载 Nginx 格式证书，通过 OrcaTerm 上传到服务器并重命名为：

```text
/opt/hengce-quant/deploy/certs/fullchain.pem
/opt/hengce-quant/deploy/certs/private.key
```

4. 将本次更新过的 `docker-compose.yml`、`nginx/default.conf`、
   `scripts/enable-domain.sh` 上传到服务器的对应位置。该操作不需要上传
   数据库、JAR 或前端产物。
5. 在腾讯云防火墙/安全组中放行 TCP `443`，然后执行：

```bash
cd /opt/hengce-quant/deploy
sudo ufw allow 443/tcp
bash scripts/enable-domain.sh
```

6. 验证主站、移动端、API 转发和跳转：

```bash
curl -I https://hengce.cloud
curl -I https://hengce.cloud/mobile/
curl -I http://www.hengce.cloud
docker compose logs --tail=100 nginx
```

确认 HTTPS 正常后，可以继续保留 IP 的 80 端口用于健康检查；普通 IP 页面
访问会被 Nginx 拒绝匹配域名或跳转，不再作为正式入口。证书到期前必须续期，
替换两个证书文件后执行 `docker compose restart nginx` 即可生效。

本文档适用于当前项目：Java 8/Spring Boot 2 后端、PC Vue 前端、移动端 Vue、AKShare FastAPI、MySQL 8.0、Redis 和 Nginx。服务器为 Ubuntu 24.04，使用腾讯 OrcaTerm 登录及上传文件。

### 香港服务器检查分时行情延迟

Java 后端通过 Docker 内网 `http://akshare:18081` 调用 AKShare，只有 AKShare
访问新浪或东方财富公开行情时经过公网。上线或网络调整后执行：

```bash
cd /opt/hengce-quant/deploy
bash scripts/benchmark-akshare.sh
```

`cold(ms)` 是跳过缓存、实际访问公开行情源的耗时，`warm(ms)` 是 10 秒缓存
响应耗时。建议盘中连续执行 3 次：冷请求多数低于 3000ms、缓存请求低于
100ms 可正常使用；若冷请求持续高于 5000ms，先查看 `source` 是否频繁切换，
再执行 `docker compose logs --tail=200 akshare` 排查公开源或香港线路波动。

生产默认参数：Java 内网缓存5秒、Python有效缓存10秒、到期前5秒后台刷新；
若刷新尚未完成，120秒内立即返回最近快照并继续后台刷新。首次查看一个从未缓存的
标的仍需等待一次公开源请求，普通轮询不会因为4至5秒的冷请求而阻塞或置灰。

## 1. 访问与容器结构

- PC端：`http://服务器IP/`
- 移动端：`http://服务器IP/mobile/`
- 浏览器接口：`/api/`，由 Nginx 转发到 Java
- Java、AKShare、MySQL、Redis只在 Docker 内部网络访问
- 公网只开放 `22`、`80`，有域名和证书后再开放 `443`
- 不要开放 `3306`、`6379`、`1024`、`18081`

## 2. 第一次完整部署

### 2.1 本地生成完整安装包

在项目根目录的 Windows PowerShell 执行：

```powershell
.\deploy\scripts\prepare-local.ps1
.\deploy\scripts\export-database.ps1
.\deploy\scripts\package-release.ps1
```

生成文件：

```text
deploy\release\hengce-quant-server.tar.gz
```

完整安装包包含现有数据库，只用于首次迁移或新服务器灾备恢复。后续更新不要重新上传数据库。

### 2.2 使用 OrcaTerm 上传

1. 在 OrcaTerm 中连接服务器。
2. 打开右侧“文件管理器/SFTP”。
3. 进入服务器目录 `/home/ubuntu/`。
4. 将 `hengce-quant-server.tar.gz` 拖入右侧窗口。
5. 等待上传完成，不要在上传过程中关闭 OrcaTerm。

在 OrcaTerm 终端检查：

```bash
ls -lh /home/ubuntu/hengce-quant-server.tar.gz
cd /home/ubuntu
tar -xzf hengce-quant-server.tar.gz
```

### 2.3 初始化腾讯云服务器

```bash
sudo bash /home/ubuntu/hengce-quant/deploy/scripts/init-server.sh
```

脚本使用腾讯云 Ubuntu 软件源安装 Docker，并配置腾讯云/DaoCloud 镜像加速、Swap、防火墙和 `/opt/hengce-quant`。完成后退出 OrcaTerm 连接并重新连接：

```bash
exit
```

重新连接后验证：

```bash
docker ps
docker compose version
swapon --show
sudo ufw status
```

### 2.4 安装项目和生成密码

```bash
sudo cp -a /home/ubuntu/hengce-quant/. /opt/hengce-quant/
sudo chown -R ubuntu:ubuntu /opt/hengce-quant
cd /opt/hengce-quant/deploy
cp .env.example .env

MYSQL_ROOT_PW=$(openssl rand -hex 24)
MYSQL_APP_PW=$(openssl rand -hex 24)
REDIS_PW=$(openssl rand -hex 24)
sed -i "s/CHANGE_ME_ROOT_32_CHARS/$MYSQL_ROOT_PW/" .env
sed -i "s/CHANGE_ME_APP_32_CHARS/$MYSQL_APP_PW/" .env
sed -i "s/CHANGE_ME_REDIS_32_CHARS/$REDIS_PW/" .env
chmod 600 .env
unset MYSQL_ROOT_PW MYSQL_APP_PW REDIS_PW
grep CHANGE_ME .env || echo "环境密码配置完成"
bash -n scripts/*.sh
```

不要显示、上传或发送 `.env` 内容。

### 2.5 首次启动和恢复数据库

```bash
cd /opt/hengce-quant/deploy
bash scripts/first-deploy.sh
bash scripts/health-check.sh
```

首次部署只在数据库为空时导入 SQL；已有表时会跳过，避免重复数据。确认页面和数据正常后：

```bash
bash scripts/backup.sh
rm -f backups/smart_admin_v3.sql /home/ubuntu/hengce-quant-server.tar.gz
rm -rf /home/ubuntu/hengce-quant
```

## 3. 后续更新的统一方式

后续更新不迁移数据库。流程固定为：本地构建 -> 生成小型更新包 -> OrcaTerm 上传 -> 服务器一键应用。更新脚本会先备份旧产物到 `deploy/backups/releases/时间/`。

### 3.0 当前服务器一次性启用更新工具

当前服务器首次安装包生成时间早于新版发布工具时，只需操作一次：使用 OrcaTerm 文件管理器，将本地这些脚本上传并覆盖到服务器 `/opt/hengce-quant/deploy/scripts/`：

```text
D:\guupiao\smart-admin\smart-admin-master\deploy\scripts\apply-update.sh
D:\guupiao\smart-admin\smart-admin-master\deploy\scripts\import-table-data.sh
D:\guupiao\smart-admin\smart-admin-master\deploy\scripts\health-check.sh
D:\guupiao\smart-admin\smart-admin-master\deploy\scripts\ops-alert-check.sh
D:\guupiao\smart-admin\smart-admin-master\deploy\scripts\post-deploy-verify.sh
D:\guupiao\smart-admin\smart-admin-master\deploy\scripts\rollback-release.sh
```

然后在 OrcaTerm 终端验证：

```bash
cd /opt/hengce-quant/deploy
bash -n scripts/apply-update.sh scripts/import-table-data.sh scripts/health-check.sh scripts/ops-alert-check.sh scripts/post-deploy-verify.sh scripts/rollback-release.sh
```

没有输出就表示脚本有效。以后新生成的完整安装包已经包含该脚本，不需要重复操作。

### 3.1 整个项目一起更新

本地 PowerShell：

```powershell
.\deploy\scripts\prepare-local.ps1
.\deploy\scripts\package-update.ps1 -Component all
```

使用 OrcaTerm 上传：

```text
deploy\release\hengce-update-all.tar.gz
```

上传到 `/home/ubuntu/` 后，在 OrcaTerm 终端执行：

```bash
cd /opt/hengce-quant/deploy
bash scripts/apply-update.sh /home/ubuntu/hengce-update-all.tar.gz
bash scripts/health-check.sh
bash scripts/post-deploy-verify.sh --public-url https://hengce.cloud
rm -f /home/ubuntu/hengce-update-all.tar.gz
```

### 3.2 只更新 Java 后端

本地：

```powershell
.\deploy\scripts\prepare-local.ps1 -SkipPc -SkipMobile
.\deploy\scripts\package-update.ps1 -Component backend
```

上传 `hengce-update-backend.tar.gz`，服务器执行：

```bash
cd /opt/hengce-quant/deploy
bash scripts/apply-update.sh /home/ubuntu/hengce-update-backend.tar.gz
bash scripts/health-check.sh
bash scripts/post-deploy-verify.sh --public-url https://hengce.cloud
rm -f /home/ubuntu/hengce-update-backend.tar.gz
```

后端容器会重建，MySQL、Redis、PC、移动端和 AKShare 不重启。

### 3.3 只更新 PC 前端

本地：

```powershell
.\deploy\scripts\prepare-local.ps1 -SkipBackend -SkipMobile
.\deploy\scripts\package-update.ps1 -Component pc
```

上传 `hengce-update-pc.tar.gz`，服务器执行：

```bash
cd /opt/hengce-quant/deploy
bash scripts/apply-update.sh /home/ubuntu/hengce-update-pc.tar.gz
bash scripts/health-check.sh
bash scripts/post-deploy-verify.sh --public-url https://hengce.cloud
rm -f /home/ubuntu/hengce-update-pc.tar.gz
```

只重建 Nginx 容器，不影响后端和数据库。

### 3.4 只更新移动端

本地：

```powershell
.\deploy\scripts\prepare-local.ps1 -SkipBackend -SkipPc
.\deploy\scripts\package-update.ps1 -Component mobile
```

上传 `hengce-update-mobile.tar.gz`，服务器执行：

```bash
cd /opt/hengce-quant/deploy
bash scripts/apply-update.sh /home/ubuntu/hengce-update-mobile.tar.gz
bash scripts/health-check.sh
bash scripts/post-deploy-verify.sh --public-url https://hengce.cloud
rm -f /home/ubuntu/hengce-update-mobile.tar.gz
```


### 3.6 post1656 补发包

当某个 release 已经发过线上，只补发后续改动时，使用 `post1656` 这类补发包。以 `hengce-release-post1656-20260826-1734.tar.gz` 为例，上传到 `/opt/hengce-quant/deploy/` 后执行：

```bash
cd /opt/hengce-quant/deploy

tar -xzf hengce-release-post1656-20260826-1734.tar.gz
cp hengce-release-post1656-20260826-1734/hengce-update-all-post1656-20260826-1734.tar.gz .
cp hengce-release-post1656-20260826-1734/hengce-ops-scripts-post1656-20260826-1734.tar.gz .

mkdir -p /tmp/hengce-ops-scripts-post1656-20260826-1734
tar -xzf hengce-ops-scripts-post1656-20260826-1734.tar.gz -C /tmp/hengce-ops-scripts-post1656-20260826-1734
cp -a /tmp/hengce-ops-scripts-post1656-20260826-1734/hengce-ops-scripts-post1656-20260826-1734/deploy/scripts/. scripts/
chmod +x scripts/*.sh
bash -n scripts/ops-dashboard.sh scripts/health-check.sh scripts/post-deploy-verify.sh scripts/apply-update.sh

bash scripts/backup.sh
bash scripts/apply-update.sh /opt/hengce-quant/deploy/hengce-update-all-post1656-20260826-1734.tar.gz
bash scripts/post-deploy-verify.sh --public-url https://hengce.cloud
```

该类补发包如果 README 写明“不包含 SQL”，不要重复执行之前已经上线过的增量 SQL。
### 3.5 只更新 AKShare

AKShare 不需要本地构建，更新包直接包含 Python 源码和依赖文件：

```powershell
.\deploy\scripts\package-update.ps1 -Component akshare
```

上传 `hengce-update-akshare.tar.gz`，服务器执行：

```bash
cd /opt/hengce-quant/deploy
bash scripts/apply-update.sh /home/ubuntu/hengce-update-akshare.tar.gz
bash scripts/health-check.sh
bash scripts/post-deploy-verify.sh --public-url https://hengce.cloud
rm -f /home/ubuntu/hengce-update-akshare.tar.gz
```

该流程重新构建并重启 AKShare，不修改数据库。

## 4. 单表或部分数据迁移

单表数据迁移不会重建数据库。标准流程为：本地导出数据包 -> OrcaTerm 上传 -> 服务器完整备份 -> 事务导入。不要使用完整安装包处理单表数据。

### 4.1 冲突策略

- `Strict`：默认策略，服务器存在相同主键时整体导入失败并回滚，适合首次迁移或确认无重复的数据。
- `Ignore`：跳过服务器已有主键，只补充缺失行，适合历史行情等不可变增量数据。
- `Replace`：相同主键时使用本地整行覆盖服务器，风险最高，只能在明确需要覆盖且已备份时使用。

`Ignore` 不会更新服务器已有行；需要同步已有行的字段变化时，必须确认后使用 `Replace`，或编写业务字段明确的 `UPDATE/UPSERT` SQL。

### 4.2 迁移整张表的数据

本地 Windows PowerShell：

```powershell
.\deploy\scripts\export-table-data.ps1 -Tables t_quant_example -ConflictMode Strict
```

迁移多个有关联的表：

```powershell
.\deploy\scripts\export-table-data.ps1 -Tables t_quant_parent,t_quant_child -ConflictMode Ignore
```

生成文件位于：

```text
deploy\release\table-data-YYYYMMDD-HHMMSS.tar.gz
```

### 4.3 只迁移满足条件的记录

`Where` 仅支持单表，条件使用 MySQL SQL 语法。例如只迁移指定日期之后的日K：

```powershell
.\deploy\scripts\export-table-data.ps1 `
  -Tables t_quant_daily_quote `
  -Where "trade_date >= '2026-07-31'" `
  -ConflictMode Ignore
```

按标的迁移：

```powershell
.\deploy\scripts\export-table-data.ps1 `
  -Tables t_quant_daily_quote `
  -Where "security_id = 10001" `
  -ConflictMode Replace
```

### 4.4 使用 OrcaTerm 导入服务器

在 OrcaTerm 文件管理器中把生成的 `table-data-*.tar.gz` 上传到 `/home/ubuntu/`，然后执行：

```bash
cd /opt/hengce-quant/deploy
bash scripts/import-table-data.sh /home/ubuntu/table-data-YYYYMMDD-HHMMSS.tar.gz
```

脚本会显示目标数据库，输入 `IMPORT` 后先创建服务器全量备份，再在一个事务中导入；发生主键或 SQL 错误时不会提交该批数据。成功后删除上传包：

```bash
rm -f /home/ubuntu/table-data-YYYYMMDD-HHMMSS.tar.gz
```

如果导入的是策略配置、基础资料等带缓存的数据，执行：

```bash
docker compose restart backend
```

### 4.5 迁移表结构

表结构新增或修改不能使用数据导入脚本，应创建单独、可重复执行的版本化 SQL，例如 `ALTER TABLE ... ADD COLUMN ...`，先备份数据库，再在服务器人工执行。不要从本地直接覆盖服务器整张表结构，也不要重新执行整个 `sql` 目录。

迁移前必须确认关联表、外键、唯一键、自增主键和数据字典。用户、角色、菜单、策略版本、持仓及交易记录等强关联表不建议单独迁移，应同时迁移依赖表或通过系统功能录入。

## 5. 生产数据源配置

prod 已与 dev 保持相同的数据源结构和业务参数，包括 TickFlow、知兔、ETF资金数据和 AKShare。当前项目按个人闭源使用方式，将 TickFlow Key 和知兔 Token 的实际值配置在：

```text
smart-admin-api-java8-springboot2/sa-admin/src/main/resources/prod/application.yaml
```

生产构建后密钥会进入后端 JAR，因此该 YAML、JAR、后端更新包和完整安装包都不能发送给他人或提交到公开仓库。聊天、日志和截图中也不要展示实际值。

修改 prod YAML 后，必须在本地重新构建后端：

```powershell
.\deploy\scripts\prepare-local.ps1 -SkipPc -SkipMobile
.\deploy\scripts\package-update.ps1 -Component backend
```

通过 OrcaTerm 上传 `hengce-update-backend.tar.gz`，服务器执行：

```bash
cd /opt/hengce-quant/deploy
bash scripts/apply-update.sh /home/ubuntu/hengce-update-backend.tar.gz
bash scripts/health-check.sh
docker compose logs --tail=200 backend
```

`.env` 仍可控制 `TICKFLOW_ENABLED`、`ZHITU_ENABLED`、额度以及缓存等非密钥参数。未使用某个数据源时，把对应的 `ENABLED` 改为 `false`，避免无效请求和错误日志。AKShare在容器内部使用 `http://akshare:18081`，无需配置公网地址。
## 6. 日常管理

```bash
cd /opt/hengce-quant/deploy

# 查看容器
docker compose ps

# 持续查看后端日志，Ctrl+C退出
docker compose logs --tail=300 -f backend

# 查看AKShare、Nginx、MySQL或Redis日志
docker compose logs --tail=300 -f akshare
docker compose logs --tail=300 -f nginx
docker compose logs --tail=300 -f mysql
docker compose logs --tail=300 -f redis

# 慢接口、慢 SQL
tail -n 200 logs/slow-api/slow-api.log
tail -n 200 logs/slow-sql/slow-sql.log

# 查看全部容器最近30分钟日志
docker compose logs --since=30m --tail=500

# 使用项目封装命令持续查看，参数可换成其他服务名
bash scripts/logs.sh backend

# 查询定时任务、同步和异常相关日志
docker compose logs --since=24h backend | grep -Ei 'job|schedule|sync|error|exception|定时|同步'

# 健康、内存和磁盘检查
bash scripts/health-check.sh
bash scripts/ops-alert-check.sh
bash scripts/akshare-watchdog.sh
bash scripts/post-deploy-verify.sh --public-url https://hengce.cloud

# 数据库备份，推荐增强脚本：保留每日/周备份，失败时可推送管理员
bash scripts/daily-db-backup.sh
cat backups/LATEST_DB_BACKUP

手工执行 `bash scripts/backup.sh` 也会在正式落盘前校验最小体积和 gzip 完整性，并输出 SHA-256；成功后会更新 `backups/LATEST_DB_BACKUP`，中断的导出不会留下可误用的正式备份文件。

# 停止和启动
docker compose stop
docker compose start
```

每日凌晨3点自动备份：

```bash
crontab -e
```

加入：

```cron
0 3 * * * cd /opt/hengce-quant/deploy && bash scripts/daily-db-backup.sh >> logs/db-backup-cron.log 2>&1
*/5 * * * * cd /opt/hengce-quant/deploy && bash scripts/akshare-watchdog.sh >> logs/akshare-watchdog.log 2>&1
```

## 7. 常见故障

### Docker Hub 超时

```bash
sudo cat /etc/docker/daemon.json
docker info | sed -n '/Registry Mirrors/,+4p'
sudo systemctl restart docker
```

然后重新运行部署或更新命令。脚本可以重复执行，已下载镜像层会复用。

### 页面打不开

```bash
docker compose ps
curl -v http://127.0.0.1/health
sudo ufw status
```

同时确认腾讯云安全组已开放 TCP `80`。

### 查看启动错误

```bash
bash scripts/logs.sh backend
bash scripts/logs.sh akshare
```

### MySQL 5.7 提示未知排序规则

当前本地数据库备份包含 MySQL 8 的 `utf8mb4_0900_ai_ci`，服务器必须使用 Compose 中配置的 MySQL 8.0。首次恢复若曾误用 MySQL 5.7 并中途失败，不要直接重跑，应先确认服务器没有新增业务数据，再执行：

```bash
cd /opt/hengce-quant/deploy
docker compose down
rm -rf data/mysql
sed -i 's/image: mysql:5.7/image: mysql:8.0/' docker-compose.yml
bash scripts/first-deploy.sh
```

该清理命令只适用于首次部署失败、尚未投入使用的数据库。系统正式运行后禁止删除 `data/mysql`。

### 数据库恢复

恢复会覆盖当前数据库，需要输入 `RESTORE` 二次确认：

```bash
bash scripts/restore.sh backups/smart_admin_v3-YYYYMMDD-HHMMSS.sql.gz
```

生产环境不要重新执行整个 `sql` 目录；迁移和恢复应使用全量备份文件。

## 8. 回滚说明

每次 `apply-update.sh` 会把旧文件保存在：

```text
/opt/hengce-quant/deploy/backups/releases/更新时间/
```

需要回滚时先停止继续更新，找到对应备份，再按组件恢复。不要删除最近一次可正常运行的备份。40GB系统盘达到75%时，应清理过旧更新包、日志和历史发布备份，或增加数据盘。

推荐使用脚本回滚应用组件：

```bash
cd /opt/hengce-quant/deploy
bash scripts/rollback-release.sh "$(cat backups/releases/LAST_BACKUP)"
```

该脚本只回滚应用文件和对应容器，不回滚数据库。数据库必须使用 `bash scripts/restore.sh backups/xxx.sql.gz` 单独恢复。
