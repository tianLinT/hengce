# 给 AI 的构建与发包手册

这份文档用于把任务直接交给 AI 编程助手。AI 只在本地 Windows 项目目录构建和打包，不直接登录服务器，不修改线上 `.env`，不执行线上 SQL，除非用户明确授权。

## 1. 项目和目标

项目根目录：

```text
D:\guupiao\smart-admin\smart-admin-master
```

组件：

- Java 8/Spring Boot 2 后端：`smart-admin-api-java8-springboot2`
- PC Vue 前端：`smart-admin-web-javascript`
- 移动网页：`smart-admin-mobile`
- AKShare 服务：`akshare-service`
- 发布目录：`deploy`

默认线上目录：

```text
/opt/hengce-quant/deploy
```

## 2. AI 开始前必须确认

1. 阅读 `deploy/README.md` 和 `deploy/发布运维手册.md`。
2. 执行 `git status --short`，保留用户已有修改，不回滚无关文件。
3. 明确本次发布组件：`backend`、`pc`、`mobile`、`backend-pc`、`all` 或 `akshare`。
4. 明确是否有数据库变更。没有 SQL 变更时，发布包不得自行添加全量数据库。
5. 不读取、不输出 `.env`、生产密码、PushPlus SecretKey、微信 AppSecret。
6. 构建失败时停止打包并报告原因，不生成“看起来成功”的包。

## 3. 标准打包提示词

### 3.1 后端

```text
请在 D:\guupiao\smart-admin\smart-admin-master 构建生产后端。
只构建 backend，不构建 PC、移动端和 AKShare。
执行 deploy/scripts/prepare-local.ps1 -SkipPc -SkipMobile，
然后执行 deploy/scripts/package-update.ps1 -Component backend。
构建成功后检查 deploy/release/hengce-update-backend.tar.gz，
报告文件大小、生成时间和包内文件，不修改线上服务器。
```

### 3.2 PC 端

```text
请在 D:\guupiao\smart-admin\smart-admin-master 构建生产 PC 前端。
只构建 PC，不构建后端、移动端和 AKShare。
执行 deploy/scripts/prepare-local.ps1 -SkipBackend -SkipMobile，
然后执行 deploy/scripts/package-update.ps1 -Component pc。
检查包内是否存在 pc/index.html，报告最终压缩包路径和大小。
```

### 3.3 移动端

```text
请在 D:\guupiao\smart-admin\smart-admin-master 构建生产移动网页。
只构建 mobile，不构建后端和 PC。
执行 deploy/scripts/prepare-local.ps1 -SkipBackend -SkipPc，
然后执行 deploy/scripts/package-update.ps1 -Component mobile。
检查包内是否存在 mobile/index.html，报告最终压缩包路径和大小。
```

### 3.4 后端 + PC

```text
请在 D:\guupiao\smart-admin\smart-admin-master 构建生产 backend 和 PC。
执行 deploy/scripts/prepare-local.ps1 -SkipMobile，
然后执行 deploy/scripts/package-update.ps1 -Component backend-pc。
如果本次包含数据库结构变更，再把指定的增量 SQL 放入包内 sql/ 目录，
并在 manifest.txt 标记 SQL 文件名；没有明确 SQL 时不要添加数据库文件。
最后检查 backend/backend.jar、pc/index.html 和 manifest.txt。
```

### 3.5 全部应用

```text
请在 D:\guupiao\smart-admin\smart-admin-master 构建生产后端、PC 和移动端。
执行 deploy/scripts/prepare-local.ps1，
然后执行 deploy/scripts/package-update.ps1 -Component all。
不包含全量数据库，不构建 AKShare，除非我明确要求。
```

## 4. 增量 SQL 发包提示词

```text
请检查本次代码修改是否需要数据库变更。
如果需要，只生成 MySQL 5.7/8.0 兼容的幂等增量 SQL，
文件放在 D:\guupiao\smart-admin\smart-admin-master\sql\，
不要修改全量数据库备份，不要删除历史数据。
同时说明：执行顺序、是否需要停机、验证 SQL、是否应通过 apply-sql-upgrade.sh 登记执行，以及回滚风险。
如果我要把 SQL 与应用包一起发布，请将指定 SQL 复制到发布包的 sql/ 目录，
更新 manifest.txt，并检查压缩包内确实存在该 SQL。
```

本次 K 线查询索引 SQL 文件为：

```text
sql/quant_kline_query_index_upgrade.sql
```


## 4.1 已有基准包后的补发包

当用户明确说明某个包已经发过线上，例如：

```text
hengce-release-20260826-1656.tar.gz 已经发过了
```

AI 必须以该包为基准，只整理之后的新改动。规则：

1. 不重复打已经发过的 SQL；如果本轮没有新增 SQL，必须明确写“本包不包含 SQL”。
2. 包名使用 `post基准时间` 或类似可读命名，例如 `hengce-release-post1656-YYYYMMDD-HHMM.tar.gz`。
3. 总包内至少包含应用更新包、必要的运维脚本包、`README.md` 和 `SERVER_COMMANDS.md`。
4. `SERVER_COMMANDS.md` 必须先更新脚本，再执行 `backup.sh` 和 `apply-update.sh`，最后执行 `post-deploy-verify.sh`。
5. 最终回复用户时，必须说明：基准包已发、本包只补发后续改动、是否包含 SQL、服务器执行命令。
## 5. 全量包提示词

```text
请生成新服务器首次部署用的全量包。
执行 deploy/scripts/prepare-local.ps1，
执行 deploy/scripts/export-database.ps1，
再执行 deploy/scripts/package-release.ps1。
确认 deploy/release/hengce-quant-server.tar.gz 同时包含 deploy/artifacts、
deploy/backups、akshare-service、Docker 配置和脚本。
全量包只用于首次部署或灾备恢复，不能作为日常更新包。
不要把 .env 或生产密钥放入包内。
```

## 6. AI 交付前验证

AI 必须执行并报告：

```powershell
git diff --check
tar.exe -tzf deploy\release\包名.tar.gz
```

后端相关变更执行：

```powershell
cd smart-admin-api-java8-springboot2
mvn -pl sa-admin -am -DskipTests compile
```

PC 相关变更执行：

```powershell
cd smart-admin-web-javascript
npm run build:prod
```

如果是移动网页，则执行对应项目的 `npm run build`。

报告必须包含：

- 实际修改文件。
- 实际执行的构建命令。
- 构建是否成功。
- 发布包绝对路径和大小。
- 包内目录清单。
- 是否包含 SQL，以及 SQL 是否需要人工执行。
- 未执行的测试或已知警告。

## 7. 给用户的线上操作说明模板

```text
请用 OrcaTerm 将发布包上传到 /opt/hengce-quant/deploy/。
进入 /opt/hengce-quant/deploy 后，先执行 docker compose ps。
如果包内含 SQL，先执行备份，优先使用 bash scripts/apply-sql-upgrade.sh sql/xxx.sql 版本号 "说明" 执行并登记；脚本不可用时才通过 docker compose exec -T mysql 手工执行 SQL。
SQL 执行成功后，再执行：
sudo bash scripts/apply-update.sh /opt/hengce-quant/deploy/包名.tar.gz
最后执行：
docker compose ps
bash scripts/health-check.sh
docker compose logs --tail=100 backend
docker compose logs --tail=100 nginx
```

## 8. 禁止事项

- 不要把解压目录传给 `apply-update.sh`，它要求传 `.tar.gz` 文件。
- 不要在宿主机直接执行 `mysql -u root -p`；MySQL 在 Docker 容器内。
- 不要用增量包执行全量数据库恢复。
- 不要删除 `/opt/hengce-quant/deploy/data`。
- 不要为了修复 AKShare 503 删除数据库或重装项目。
- 不要覆盖用户未要求修改的前端、移动端、小程序和配置。
