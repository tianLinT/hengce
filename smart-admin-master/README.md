# 衡策量化

衡策量化是面向 A 股、ETF 和基金的个人量化分析系统，包含 PC 管理端、移动端、Java 后端与 AKShare 行情服务。

## 核心功能

- 标的中心：股票与基金资料、历史日 K、数据质量和增量同步。
- 自选管理：维护关注的股票、ETF 和基金并查看实时行情。
- 个股决策：多因子评分、买卖/观望建议、策略调整和风险说明。
- 量化候选池：按行业、评分与盘中条件筛选候选标的，支持 Excel 导出。
- 策略与因子：策略版本、因子权重、回测验证和版本治理。
- 持仓与模拟盘：持仓成本、浮盈浮亏、次日计划和日线撮合。
- 行情分析：主要指数、行业热点、资金流向、ETF 资金与财经事件。
- 风险监控：风险规则、信号追踪、组合回测和实盘前验证。
- 帮助文档：系统操作手册、模块关系和单标的完整操作示例。

## 项目结构

- `smart-admin-api-java8-springboot2`：Java 8 + Spring Boot 2 后端。
- `smart-admin-web-javascript`：Vue 3 PC 管理端。
- `smart-admin-mobile`：Vue 3 移动端网页。
- `akshare-service`：Python AKShare 分时行情服务。
- `sql`：量化系统建表与增量升级脚本。
- `docs`：操作手册、功能说明和后续开发计划。

## 本地启动

### AKShare 行情服务

```powershell
Set-Location .\akshare-service
.\start.bat
```

健康检查：`http://127.0.0.1:18081/health`

### Java 后端

在 `smart-admin-api-java8-springboot2` 目录执行：

```powershell
mvn -pl sa-admin -am spring-boot:run
```

也可以在 IDEA 中启动 `AdminApplication`。

### PC 管理端

```powershell
Set-Location .\smart-admin-web-javascript
npm run localhost
```

### 移动端

```powershell
Set-Location .\smart-admin-mobile
npm run dev
```

## 统一验证

在项目根目录执行：

```powershell
.\tools\verify-project.ps1 -Mode Quick
```

快速模式运行推荐核心后端回归、PC 测试构建、AKShare 单元测试和发布输入完整性检查。发布前使用 `-Mode Full` 执行后端完整回归。AKShare 首次使用前需按其 README 创建 `.venv` 并安装依赖。

## 数据源说明

系统目前按用途组合使用 Tushare、知兔、AKShare 及公开行情源。分钟行情支持上游失败自动回退；公开行情不等同于交易所直连数据，仅用于研究、回测和辅助判断。

详细操作说明见 [`docs/衡策量化系统操作手册.md`](docs/衡策量化系统操作手册.md)。

## 开源声明

本项目基于 Smart Admin 二次开发。原框架许可信息保留在 `LICENSE` 中。
