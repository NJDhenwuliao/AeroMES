# AeroMES · 航空零部件制造执行系统与工厂运营 Agent

AeroMES 是一个面向航空零部件机加工场景的制造执行系统（MES）演示项目。主系统管理零件、工单、领料、派工、报工和进度。扩展工作台提供批次供料、冻结待办、异常跟踪和工厂运营 Agent，用同一套演示数据串起从生产执行到问题调查的流程。

**Java 17 · Spring Boot 3.2 · Spring Cloud 2023 · Vue 3 · PostgreSQL · Redis · Python · LangGraph**

## 架构与功能

```mermaid
flowchart LR
    UI["MES 管理端 :5174"] --> GW["Spring Cloud Gateway :8080"]
    GW --> MES["工单 / 物料 / 工序 / 工时 / 看板"]
    MES --> BASE[("各业务 PostgreSQL 数据库")]
    GW --> CACHE[(Redis)]
    EXT["扩展工作台 :5175"] --> GW
    EXT --> EX["异常与任务服务 :8091"]
    EXT --> SUP["批次供料服务 :8094"]
    EX --> AG["Python / LangGraph :8092"]
    EX --> GW
    SUP --> GW
    EX --> EDB[("异常与任务数据库")]
    SUP --> SDB[("批次库存数据库")]
    SUP -. 冻结事件 .-> MQ["RabbitMQ，可选"]
    MQ -. 待办投影 .-> EX
```

| 模块 | 本机端口 | 职责 |
| --- | --- | --- |
| `aero-gateway` | 8080 | 统一 API 入口、JWT 验证和业务路由 |
| `aero-order-service` | 8081 | 登录、零件主数据、BOM、工艺路线、工单审批与下达 |
| `aero-material-service` | 8082 | 材料需求、库存预留、领料审批和发料扣减 |
| `aero-process-service` | 8083 | 下料、加工、热处理、检验等工序流转，设备及工装占用 |
| `aero-labor-service` | 8084 | 工人台账、人员派工、工时审核与结算 |
| `aero-board-service` | 8085 | 按工单、车间、月份看进度，延期预警、赶工、质量与交付统计、日报月报 |
| `aero-web` | 5174 | MES 管理端 |
| `extensions/terminal-web` | 5175 | 扩展工作台，包含生产终端、异常中心、批次供料、风险分诊、保障任务、知识库和工厂运营 Agent |
| `extensions/exception-service` | 8091 | 异常、证据和会话存档、任务状态与人工确认、冻结待办 |
| `extensions/agent-service` | 8092 | 意图识别、工具编排、证据补查和中文回复 |
| `extensions/supply-service` | 8094 | 批次收货与质检、预留与发料、冻结影响追溯、换批试算和提交 |

`aero-api` 维护 Feign 接口和跨服务数据契约，`aero-common` 提供鉴权和响应等公共代码。主系统使用固定回环地址联调。扩展使用独立数据库，调用主系统接口读取来源工单等业务记录。课程物料库存与扩展批次库存分别维护。

## 本地启动

以下命令使用 **Windows PowerShell**。需要 JDK 17、Maven 3.9、Node.js 22 或 24，以及运行 Linux 容器的 Docker Desktop。启动扩展时还需要 Python 3.11 或以上版本。先把 `JAVA_HOME` 指向 JDK 17，并确认 `mvn -v` 使用该版本。

### 1. 克隆并配置

```powershell
git clone https://github.com/NJDhenwuliao/AeroMES.git
Set-Location AeroMES
Copy-Item ./bin/dev-env.example.ps1 ./bin/dev-env.local.ps1
```

打开 `bin/dev-env.local.ps1`，为 PostgreSQL、Redis 和扩展数据库填写各自的本机密码，为 `JWT_SECRET` 设置至少 32 字符的随机值。此文件已加入忽略规则。每个运行启动命令的 PowerShell 窗口都先读取它。

```powershell
. ./bin/dev-env.local.ps1
docker compose up -d --wait postgres redis
```

Compose 默认将 PostgreSQL 映射到 `127.0.0.1:15432`，Redis 映射到 `127.0.0.1:16379`，使用独立 Docker 卷。PostgreSQL 首次初始化按编号执行 `sql/`，创建 5 个业务库及演示数据。脚本包含 `DROP DATABASE` 和 `TRUNCATE`，请仅在新建的演示实例执行。保留卷时沿用原数据库密码。

### 2. 启动 MES

```powershell
mvn -B verify
./bin/start-full.ps1
npm ci --prefix aero-web
npm run dev --prefix aero-web
```

服务就绪后，打开 [MES 管理端](http://127.0.0.1:5174/)。新演示库可用 `admin` / `123456` 登录。启动日志在 `logs/`，也可访问 [网关健康检查](http://127.0.0.1:8080/actuator/health)。如果端口被占用，启动脚本会退出。

### 3. 启动扩展工作台

保持主系统运行，在新 PowerShell 窗口从仓库根目录执行。

```powershell
. ./bin/dev-env.local.ps1
docker compose exec -T -e EXT_DB_PASSWORD -e SUPPLY_DB_PASSWORD postgres psql -X -U $env:DB_USER -d postgres -f /opt/aeromes/init-databases.sql

mvn -B -f extensions/exception-service/pom.xml -DskipTests package
mvn -B -f extensions/supply-service/pom.xml -DskipTests package
python -m venv extensions/agent-service/.venv
& ./extensions/agent-service/.venv/Scripts/python.exe -m pip install -r extensions/agent-service/requirements.txt

npm ci --prefix extensions/terminal-web
npm run build --prefix extensions/terminal-web
./extensions/tools/start-extensions.ps1 -WithSupply
```

初始化命令创建 `aeromes_extension_db`、`aeromes_supply_db` 和对应的应用账号，并在异常库启用 `vector`。保留已有密码与数据库。Java 扩展首次启动时应用各自的迁移。即使暂时不体验知识库问答，异常服务也需要 pgvector 来创建知识库表。

访问 [扩展工作台](http://127.0.0.1:5175/) 和 [工厂运营 Agent](http://127.0.0.1:5175/factory-agent)。使用同一演示账号登录。未配置模型时可体验规则回答和证据查询。

#### 可选能力

- **接入模型**　设置 `AGENT_MODEL_URL`、`AGENT_MODEL_NAME`、`AGENT_MODEL_KEY` 后重启扩展。URL 填支持 Chat Completions 与工具调用的完整接口地址。启用远程模型后，涉及模型判断或组织回复的调查会向配置的服务发送问题及相关证据片段。
- **冻结消息联动**　先在本机环境设置 `EXT_MQ_PASSWORD`，执行 `docker compose --profile messaging up -d --wait rabbitmq`，然后用 `./extensions/tools/start-extensions.ps1 -WithSupply -WithMessaging` 启动已停止的扩展。默认 AMQP 端口为 `5673`，管理页面为 `15673`。
- **规程检索**　安装 `extensions/agent-service/requirements-knowledge.txt`，再用 Agent 的虚拟环境运行 `extensions/tools/prepare-knowledge-model.py` 下载中文嵌入模型。启动扩展后执行 `python extensions/tools/seed-knowledge.py`，将 `extensions/knowledge/` 中的演示规程建索引并发布。

### 4. 停止

在运行 MES 前端的窗口按 `Ctrl+C`。然后从仓库根目录执行。

```powershell
. ./bin/dev-env.local.ps1
./extensions/tools/stop-extensions.ps1  # 已启动扩展时执行
./bin/stop-full.ps1
docker compose --profile messaging down
```

## 演示流程

1. **生产执行**　先审批工艺路线、发布零件和 BOM。创建工单并展开材料需求，审批下达后查看库存预留。领料审批通过后实发扣减库存。逐道工序派工、开工、报工、检验和转序，最后在看板核对进度与质量统计。
2. **跨服务调查**　在工厂运营 Agent 中问「工单 WO-2026-10-0143 目前做到哪一步，领料齐了吗？」。点击回答中的证据编号查看查询结果。也可问「为什么报工了但看板没更新？」并提供工单与工序，观察 Agent 如何核对实绩与看板版本。
3. **批次冻结**　在扩展批次供料中心引用一笔工单材料需求，完成补料审批、到货、质检、预留和部分发料。冻结原批次后，分别核对已发料涉及的工单和尚未发出的预留。通过保障任务比较换批方案，选定方案后由有权限的用户确认。

| 演示身份 | 登录名 | 代表操作 |
| --- | --- | --- |
| 管理员 | `admin` | 演示设置和全流程查看 |
| 计划员 | `hanmei` | 建工单、展开材料需求、制订补料计划 |
| 主管 | `zhouli` | 审批下达、审核赶工、工时结算 |
| 仓库员 | `wumin` | 审批领料、收货、发料与对账 |
| 班组长 | `liwei` | 派工、代报工、审核工时、预留 |
| 操作工 | `chenhao` | 本人工序开工与报工 |
| 检验员 | `sunfang` | 检验、签认、冻结与解冻 |

除管理员外，表中演示账号的初始口令为 `Aero@2026`。账号、工单、批次和规程均为演示数据。启动配置面向本机开发和演示。

## Agent 与库存设计

- **可追溯调查**　工厂运营 Agent 将报工、工序、交付、批次追溯等查询封装为 28 个只读工具。LangGraph 编排意图识别、首轮并行取证和按需补查。Java 校验工具参数、登录身份和数据访问范围。工序实绩与看板副本版本不一致时，可补查同步状态。最终回答关联证据快照，模型回复中的引用经过校验，失败时展示规则结果。
- **可恢复的保障任务**　冻结调查区分已发数量和未发预留。程序检查证据是否足够，模型可以在候选项内选择补查。任务步骤、证据和等待状态保存在 PostgreSQL。查询暂停等待用户选择后可继续，也支持通过 SSE 补收任务进度。
- **库存一致性**　Java 在同一库存快照上生成三种换批策略：保留健康预留后按到期日补齐、全部按到期日重排、优先减少承接批次数。Vue 展示调整数量和影响范围。提交时由数据库事务复核版本、锁定相关库存并更新预留。原命令号可查提交回执，用于响应丢失后的核对。
- **冻结待办同步**　供料服务在冻结事务中写入 Outbox，后台将事件投递到 RabbitMQ。异常服务按事件 ID 去重，并按来源版本更新待办，处理重复投递和乱序到达。

## 构建与测试

```powershell
mvn -B verify
mvn -B -f extensions/exception-service/pom.xml verify '-Dtest=!*LiveTest'
mvn -B -f extensions/supply-service/pom.xml verify '-Dtest=!*LiveTest'
npm run build --prefix aero-web
npm run build --prefix extensions/terminal-web
npm test --prefix extensions/terminal-web
& ./extensions/agent-service/.venv/Scripts/python.exe -m unittest discover -s extensions/tests
& ./extensions/agent-service/.venv/Scripts/python.exe extensions/tests/evaluate_investigation.py
```

先安装前端依赖并构建扩展工作台，再运行 Python 测试。静态代理测试会读取 `extensions/terminal-web/dist`。Java 的 `*LiveTest` 需要独立的 PostgreSQL 测试实例，消息测试还需要隔离的 RabbitMQ vhost。

供料调查回放包含 **18 类合成场景，每类 2 种变体**。固定顺序与最新版都覆盖了 94 项预期证据。最新版将平均工具调用从 **5.44 次降到 3.44 次**，正确停止从 **22/36 提升到 36/36**。回放使用脚本模拟路由及工具响应，衡量的是调查流程在这些样例中的表现。复现入口见 [评估脚本](extensions/tests/evaluate_investigation.py)。

发布验证覆盖两个前端的构建和 **191 项离线测试**（Java 37 项、Python 145 项、终端前端 9 项）。在独立的本机 PostgreSQL 与 Redis 实例中，验证了数据库初始化、网关登录、演示工单查询，以及无模型模式下 Agent 完成一次调查。Docker Compose 配置通过解析校验，容器启动、RabbitMQ 消息联调和远程模型调用未在本次发布验证中运行。

## 许可证

本项目以 [MIT License](LICENSE) 发布。
