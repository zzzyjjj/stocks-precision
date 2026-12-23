# Stocks Precision：股票资讯数据精准性平台

[![ci-cd](https://github.com/zzzyjjj/stocks-precision/actions/workflows/ci-cd.yml/badge.svg)](https://github.com/zzzyjjj/stocks-precision/actions/workflows/ci-cd.yml)

GitHub：<https://github.com/zzzyjjj/stocks-precision>

在原有 **StockTitan RSS → 百度翻译 → MySQL → 钉钉** 股票资讯系统上，保留采集与通知能力，升级为面向“资讯/舆情数据精准性平台”方向的工程：**Kafka 异步链路、MySQL 事实源、Elasticsearch 检索、配置化质量规则、MySQL↔ES 对账、Python LLM 打标与评估、站内股票问答 Agent、单账号全站登录**。

> 这是个人项目，与蜜度无隶属关系；升级方向参考了蜜度“数据精准性平台”岗位对数据同步、打标、检索、质量监控的要求。

![数据精准性看板](docs/dashboard.png)

手机端自适应（390px 视口）：

<img src="docs/dashboard-mobile.png" alt="手机端数据精准性看板" width="320">

_桌面端为本机联调截图；手机端为线上版本实测。640px 以下表单纵向铺满、指标两列（≤360px 单列）、差错表格转为卡片，320/360/390px 视口均无横向溢出。_

## 1. 解决什么问题

原系统的核心问题不是“能不能抓到”，而是数据进入之后不可解释：

- 3925 条历史数据里只有 **3051 个不同 URL**，存在 858 条重复记录；16 条记录没有链接、3755 条没有中文标题、3512 条没有标签。精确去重只靠采集线程里一次 `selectCount`，并发下不可靠。
- 采集、翻译、Playwright 抓标签、写 MySQL、发钉钉在同一个调度线程里串行执行；任何一步慢或失败都会拖住整轮采集。
- 没有全文检索、状态查询、质量指标、重试/死信、索引与服务的一致性校验。

升级后的系统围绕三件事：

1. **同步**：RSS 原始事件进入 Kafka，Java 消费者完成归一化、去重、翻译、规则校验、落库，再交给 Python 打标，最后回写 MySQL 并写入 ES。
2. **打标**：Python 消费者调用 OpenAI-compatible LLM，严格 JSON Schema 校验、失败重试、Redis 缓存、无 key 时确定性降级。
3. **精准性**：配置化五维规则引擎、逐条差错明细、质量报告、MySQL↔ES 数量+样本对账、消费组积压指标。

## 2. 架构

```mermaid
flowchart LR
    RSS[StockTitan RSS] --> C[Java RSS 采集<br/>只发送事件]
    C -->|news.raw| R[RawNewsConsumer<br/>URL 归一化/幂等/翻译/规则/落库]
    R --> DB[(MySQL<br/>us_stock_rss)]
    R -->|news.clean| PY[Python LLM Tagger<br/>Schema 校验/重试/Redis 缓存]
    PY -->|news.tagged| I[TaggedNewsConsumer<br/>更新 MySQL / 写 ES / 通知]
    DB --> Q[规则结果表<br/>data_quality_result]
    I --> ES[(Elasticsearch<br/>stock_news_read alias)]
    DB <-->|定时 + 手工对账| ES
    Q --> API[质量报告 API]
    ES --> API2[检索 API]
    R -.超过重试.-> DQ[news.dlq]
    I -.超过重试.-> DQ
    PY -.无法处理.-> DQ
```

关键设计：

- **MySQL 是事实源，ES 是可重建读模型**；检索别名 `stock_news_read` 指向具体版本索引 `stock_news_v1`。
- **不引入 Drools**：规则种类有限，用“YAML 配置 → 执行器 → 逐条结果”更容易解释和排查。
- **精确去重强一致**：`url_hash`（归一化 URL 的 SHA-256）唯一键兜底；**近似去重只告警**：SimHash 命中 WARN，不误杀。
- **每个阶段可独立重放**：消息幂等、先发后标记、失败可重试/进 DLQ。对比 Kafka 事务与完整 outbox，这里选择了“唯一键 + clean 补发指针”的轻量补偿，并在第 7 节说明边界。

## 3. 快速开始

### 3.1 前置条件

- Docker Desktop（推荐）：运行完整 MySQL / Redis / Kafka / ES / Python tagger / Java 服务
- 仅本地开发时：Java 21、Maven 3.9+、Python 3.13

### 3.2 一键启动全栈

```powershell
Copy-Item .env.example .env
# 先填写 SITE_AUTH_PASSWORD（否则站点锁定）；百度翻译、钉钉、LLM 可留空；LLM 留空会自动走规则降级
docker compose up -d --build
docker compose ps
```

Compose 会启动：

- `mysql:8.0`（初始化 `stocks` 库与完整 schema）
- `redis:7.4`（Python tagger 的 LLM 结果缓存）
- `apache/kafka:4.1.2`（KRaft 单节点；宿主机 `localhost:9092`，容器网络 `kafka:29092`）
- `elasticsearch:8.15.0 + IK 8.15.0`（自定义镜像，地址 `http://localhost:9200`）
- `news-tagger`（Python 消费者）
- `stocks-web`（Java API + 采集调度 + 质量/检索/对账，<http://localhost:6060>）

首次构建 Java 镜像会下载 Maven 依赖，耗时数分钟。等 `docker compose ps` 中 `stocks-web` 健康后打开 <http://localhost:6060>，首次会跳转到登录页，用 `.env` 中的 `SITE_AUTH_USERNAME` / `SITE_AUTH_PASSWORD` 登录。

### 3.3 升级已有 MySQL 库

如果已有旧版 `us_stock_rss` 表和 3900+ 行历史数据，Docker 初始化脚本不会改它，需要显式迁移一次：

```powershell
$env:MYSQL_PWD='123456'
# 先备份
mysqldump --host=127.0.0.1 --user=root --no-tablespaces stocks us_stock_rss > backup_us_stock_rss.sql
# 再执行升级（不会删除历史行；重复数据标 DUPLICATE，缺链接数据标 QUARANTINED）
mysql --host=127.0.0.1 --user=root --default-character-set=utf8mb4 -e "source infra/mysql/migrations/001_news_platform_upgrade.sql"
```

升级结果（本机实测）：

| 状态 | 数量 | 含义 |
|---|---:|---|
| ACTIVE | 3051 | 每个 URL 保留的最早主记录 |
| DUPLICATE | 858 | 历史重复，保留但不再进入主链路 |
| QUARANTINED | 16 | 无链接，不能生成 URL 幂等键 |

升级后 `url_hash` 唯一索引生效，新数据并发重复会被数据库直接拦截。

### 3.4 本地开发（不用容器跑 Java）

Compose 已包含 `stocks-web`。只在本地开发 Java 时，可先只启动基础设施与 tagger，再在宿主机运行：

```powershell
docker compose up -d mysql redis kafka elasticsearch news-tagger
mvn -f stocks-web/pom.xml test
mvn -f stocks-web/pom.xml spring-boot:run
```

或者打包运行：

```powershell
mvn -f stocks-web/pom.xml -DskipTests package
java -jar stocks-web/target/stocks-web-0.0.1-SNAPSHOT.jar
```

服务默认端口 `6060`。先在 `.env` 设置 `SITE_AUTH_PASSWORD`，然后访问 <http://127.0.0.1:6060/login.html>，登录后进入看板和问答页。启动后：

- 采集调度默认每 59 秒拉一次 RSS，发送 `news.raw`。
- `NEWS_RSS_URL` 默认 `https://www.stocktitan.net/rss`；多个源用 `;` 分隔，每个源可写成 `SYMBOL|URL` 为它指定 `stockCode`（例如 `AAPL|https://feeds.finance.yahoo.com/rss/2.0/headline?s=AAPL&region=US&lang=en-US`），同时把 `NEWS_SOURCE` 设为对应来源并加入质量规则 `SOURCE_WHITELIST`。
- Java 侧消费 `news.raw`，并按 `news.tagged` 回写 ES。
- Python tagger 在 Compose 中自动运行；如果本机关闭了 Compose 的 tagger，可以单独启动：

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r ai\tagging\requirements.txt
$env:KAFKA_BOOTSTRAP_SERVERS='127.0.0.1:9092'
$env:REDIS_URL='redis://127.0.0.1:6379/0'
Push-Location ai\tagging
..\..\.venv\Scripts\python.exe -m app.worker
Pop-Location
```

> 无 LLM key 时 tagger 使用 `rule-fallback-v1`，链路仍能跑通；不会伪装成 LLM 结果。

### 3.5  Smoke check

健康检查不需要登录；页面和业务 API 需要先登录（把 `<SITE_AUTH_PASSWORD>` 换成 `.env` 里的值）：

```powershell
curl.exe "http://127.0.0.1:6060/actuator/health"
curl.exe -s -c cookies.txt -H "Content-Type: application/json" -d '{"username":"admin","password":"<SITE_AUTH_PASSWORD>"}' "http://127.0.0.1:6060/api/auth/login"
curl.exe -s -b cookies.txt "http://127.0.0.1:6060/api/news/search?q=AI&pageSize=5"
curl.exe -s -b cookies.txt "http://127.0.0.1:6060/api/quality/report"
curl.exe -s -b cookies.txt "http://127.0.0.1:6060/api/quality/reconcile/latest"
```

## 4. Kafka 设计

Topic（Java 启动后由 `NewsKafkaInitializer` 创建，Kafka 不可用时不阻塞应用启动）：

| Topic | 分区 | 作用 |
|---|---:|---|
| `news.raw` | 3 | 采集原始事件，key 为归一化 URL hash（异常时为股票代码） |
| `news.clean` | 3 | 清洗/翻译/规则通过后的资讯数据，key 为 articleId |
| `news.tagged` | 3 | Python 打标后的完整事件，key 为 articleId |
| `news.dlq` | 3 | Java 重试耗尽 + Python 无法处理的消息（与源 topic 分区一致） |

保障机制：

- 生产端：`acks=all`、`enable.idempotence=true`；同步等待 broker ack，发送失败向上抛。
- 消费端：手动 ack、每批最多 50 条；`DefaultErrorHandler` 最多重试 3 次，之后 `DeadLetterPublishingRecoverer` 写入 `news.dlq`。
- 业务幂等：`us_stock_rss.url_hash` 唯一键；`DbQualityDataProvider` 做 URL/SimHash 校验；ES 文档 id 固定为 articleId，重复写为 upsert。
- 重放恢复：`clean_published_at` 为空且状态为 ACTIVE 的旧记录，在重复消息到来时会补发 clean，修复“写库成功但发消息失败”的缝隙。
- 积压监控：`KafkaLagMonitor` 用 AdminClient 计算 `latest - committed`，暴露 `news_kafka_consumer_lag{group="news-cleaner|news-indexer|news-tagger"}`。

DLQ 排查：查看 `news.dlq` 的 `kafka_dlt-original-topic` 等 header（Java）或 `sourceTopic/error/original`（Python）。

## 5. 数据质量规则

规则配置在 [`quality-rules.yml`](stocks-web/src/main/resources/quality-rules.yml)，新增同类型规则只改 YAML，不需要改 Java。

| 维度 | 规则示例 | 拦截级别 |
|---|---|---|
| COMPLETENESS | 股票代码、标题、链接、来源、发布时间、采集时间必填；中文标题缺失 | ERROR / WARN |
| VALIDITY | 股票代码格式、URL 合法性、来源白名单、发布时间不能在未来 | ERROR |
| UNIQUENESS | URL 精确去重、标题 SimHash 近似重复 | URL ERROR；SimHash WARN |
| TIMELINESS | 采集延迟超过 24 小时 | WARN |
| CONSISTENCY | GMT 与北京时间偏移 8 小时一致 | ERROR |

执行策略：

- 文章 + 规则结果在同一事务写入 `us_stock_rss` 与 `data_quality_result`。
- 任一 ERROR 失败：`status=QUARANTINED`，不进入 clean→tagged→ES，另可在质量明细查到原因。
- 仅 WARN 失败：正常入主链路，质量报告体现风险。
- 质量报告公式：某维度通过率 = 该维度通过规则数 / 该维度评估规则数；整体通过率同理。时间统一按文章 `pub_date_gmt` 归属（API 时间参数使用 UTC Instant）。
- 历史数据可重算：`POST /api/admin/quality/reaudit?limit=1000`。注意，历史行缺少 SimHash/标签时会被标为 WARN，这是审计事实，不是系统故障。

API：

```http
GET /api/quality/report?from=2026-12-01T00:00:00Z&to=2026-12-22T00:00:00Z
GET /api/quality/violations?limit=50
GET /api/quality/articles/{articleId}/violations
```

## 6. Elasticsearch 设计

- 索引：`stock_news_v1`，读别名 `stock_news_read`；初始化映射在 `stocks-web/src/main/resources/elasticsearch/stock-news-index.json`。
- 分词：`title` / `titleZh` / `summary` / `content` 使用 `ik_max_word` 建索引、`ik_smart` 搜索；过滤/排序字段全部 `keyword` 或数值。
- 检索 API：

```http
GET /api/news/search?q=AI&stockCode=HIVE&sentiment=POSITIVE&pageSize=20
```
```json
{
  "total": 42,
  "pageSize": 20,
  "cursor": "MTc5Nzg2ODgwMDAwMHwyMDM5...",
  "hits": [
    {
      "id": "2039333140164317185",
      "title": "HIVE Digital ...",
      "titleZh": "...",
      "highlights": { "title": ["... <em>AI</em> ..."] }
    }
  ],
  "aggregations": {
    "sources": [{"key": "stocktitan", "docCount": 42}],
    "sentiments": [{"key": "POSITIVE", "docCount": 12}]
  }
}
```

- 分页：只支持 `search_after` 游标，不暴露 `from`；排序键 `publishedAtMillis desc, id asc`。请求 `pageSize+1` 判断是否还有下一页，避免返回无效游标。
- 查询优化：全文走 `must.multi_match`（title^3 / titleZh^2 / summary^1.5 / content），精确筛选全部放 `filter` 上下文；聚合字段为 `keyword`；避免通配符和 `from+size` 深分页。
- 索引升级：`POST /api/admin/search/reindex?targetIndex=stock_news_v2` 会创建目标索引、批量回填 ACTIVE 数据、成功后原子切换别名。失败保留旧别名；不传 targetIndex 时重建当前写索引。重启时优先跟随别名，避免管理端切到 v2 后又回到 v1。
- 单节点本地配置 1 分片 0 副本；生产可改为 3 分片 / 1 副本，并设置 `action.auto_create_index=false`，防止消费者在索引初始化失败时写出无 IK mapping 的裸索引。

## 7. Python LLM 打标与评估

位置：`ai/tagging`、`ai/eval`。

- 消费者读 `news.clean`，写 `news.tagged`；不直接写 MySQL/ES。
- Prompt 要求只输出 JSON；字段：`sentiment`、`topics`、`entities`、`importance`、`summary`。
- Schema 校验失败/LLM 超时会重试（默认 2 次）；仍失败则降级为确定性规则，并写 `llmModel=rule-fallback-v1`。
- Redis key = `news:tagger:{sha256(prompt_version|model|contentHash|titleZh|title)}`，默认缓存 7 天；无 Redis 退化为进程内缓存。
- 手动提交 offset；先 produce 成功再 commit，异常时 seek 回原 offset，至少一次语义。tagged 重复由 Java 的幂等写兜底。
- 评估脚本：

```powershell
.\.venv\Scripts\python.exe ai\eval\evaluate.py `
  --input ai\eval\labeled_sample.example.jsonl --predict fallback
```

输出情绪 accuracy + 95% Wilson 区间、情绪 macro-F1、主题 micro P/R/F1 与 exact match、实体 micro-F1、重要度 MAE。示例文件是**合成示例**，不代表真实 200 条标注的模型效果。真实评估方法：

1. 从 `us_stock_rss` 抽样 200 行，导出 `id/title/titleZh/stockCode`。
2. 人工填写 `label.sentiment`、`label.topics`、`label.entities`、`label.importance`。
3. 用同一套 LLM 配置跑预测，合并为包含 `label` + `prediction` 的 JSONL。
4. 执行 `--predict provided`，保存 `--output eval-report.json`；把使用的模型、prompt 版本、样本数和报告一起留档。

> 不要在没有真实标注和报告时把示例输出或 fallback 结果写进简历。

### 7.1 站内问答 Agent

- 入口：看板顶部导航「股票问答」→ `/chat.html`（独立聊天窗口）；API：`POST /api/agent/chat`、`GET /api/agent/usage`。
- 先用现有 Elasticsearch 检索出最多 3 条相关资讯作为上下文；无命中时提取问题中的股票代码再检索。模型可以回答站内股票资讯，也可以回答 agent/MCP/LLM 等通用问题，但站内事实必须引用检索结果。
- 模型配置独立于 tagger，避免只配置问答时开启全量文章打标：`AGENT_LLM_BASE_URL`、`AGENT_LLM_API_KEY`、`AGENT_LLM_MODEL`。默认 `https://api.deepseek.com` / `deepseek-chat`。
- 未配置 Key 时降级为站内检索结果，不调用任何 token。
- 额度按浏览器 `HttpSession` 在服务端计数，每个会话 3 次；第 4 次不调用模型，直接返回指定提示。清 cookie/换浏览器会重置，这不是强反滥用配额。
- 旧的 `sotcks-mcp` 模块保留为外部 Agent 工具接入示例；站内问答直接调用内部服务。

### 7.2 登录与访问控制

- 单账号全站登录：`/login.html` 是唯一公开页面；除 `/api/auth/login`、`/api/auth/me`、`/api/auth/logout`、`/actuator/health` 外，页面和业务 API 均需登录。未登录访问页面会跳转登录页，API 返回 401。
- 账号来自 `SITE_AUTH_USERNAME` / `SITE_AUTH_PASSWORD`；密码为空时站点保持锁定。密码只放服务器 `.env`，不进入仓库、前端或日志。
- 登录态使用服务端 `HttpSession`，Cookie 设置 `HttpOnly`、`SameSite=Lax`，12 小时无活动过期；导航栏有退出登录。
- 登录成功仍沿用原有 3 次问答会话额度；退出或清 Cookie 会重开 session，额度重置。当前不是多用户权限系统，也没有登录限流。
- 线上目前是 HTTP，登录密码没有 TLS 保护；正式公开部署必须加 HTTPS。

## 8. MySQL ↔ ES 对账

`news.reconcile.enabled=true` 时每 10 分钟运行一次（可手工 `POST /api/admin/reconcile/run`）：

1. 取 `fetched_at` 最近 24h 内、已过 5 分钟 grace 的 ACTIVE 文章作为时间窗口。
2. 比对 MySQL 数量与 ES `count`。
3. MySQL 抽样 id 用 ES `mget` 查 missing；ES 抽样 id 回查 MySQL 查 extra。
4. 结果落库 `es_reconcile_record`，`passed = 数量一致 && 无 missing && 无 extra`；差集 id 放在 `detail`。
5. `GET /api/quality/reconcile/latest` 返回最近一次结果。

这能发现：tagger 未消费、索引失败进 DLQ、ES 重启丢数据、消费者长时间积压等。

## 9. 测试、观测与性能

```powershell
# Java 单元测试
mvn -f stocks-web/pom.xml test
# Python 单元测试
.\.venv\Scripts\python.exe -m pytest ai\tagging\tests -q
# 观测
curl "http://127.0.0.1:6060/actuator/prometheus" | findstr news_kafka
# k6（需先安装 k6）
k6 run -e BASE_URL=http://127.0.0.1:6060 -e QUERY=FDA perf/k6-search.js
```

测试覆盖（当前 41 个 Java 单测 + 6 个 Python 单测）：URL 归一化/追踪参数、SimHash 稳定性与近似距离、规则引擎五维规则与告警/阻断语义、游标编解码、Kafka 消费服务的幂等补发/隔离/告警不阻断、RSS gzip 解析与多源规格解析、ES 别名 add/remove 多 action 回归、问答会话 3 次额度与第 4 次提示、OpenAI-compatible 客户端请求、登录校验/全站过滤器/会话失效、采集同步接口 gtoken 鉴权、Python Schema 与降级。

### 本机联调实测（2026-12-22）

环境：Windows + JDK 21 + MySQL 8.0.19 + Kafka 4.1.2（Maven 分发启动）+ Elasticsearch 8.15.0 + IK 8.15.0；不含 Docker。数据是真实 StockTitan RSS + 历史库迁移。

| 项目 | 结果 |
|---|---|
| 历史库迁移 | 3925 行 → 3051 ACTIVE / 858 DUPLICATE / 16 QUARANTINED |
| 端到端首轮 | RSS 97 条 → 新入库 97 条；clean/tagged/indexed 均 97 |
| 全量索引 | 3148 个文档（3051 历史 + 97 新）；本地连续 reindex 到 v2/v3，别名 `stock_news_read` 最终指向 v3，v1/v2 保留用于回滚；重启后仍跟随 v3 |
| 检索 API 抽查 | q=AI 页面 2 与页面 1 无重叠；filter `stockCode=CTSH&sentiment=POSITIVE` 命中；中文“合作/激光器”经 IK 命中；“security” 不再被误标 LEGAL |
| 规则报告（新数据） | 97 篇、1455 条规则结果，通过率 95.74%；完整性 90.87%，其余四维 100% |
| 压测 | 20 并发、2000 请求、0 错误；QPS 964.85，P95 31.25ms，P99 39.95ms（`perf/search_load.py`，热索引；原始结果 `perf/result-local-2026-12-22.json`） |
| 消费积压指标 | `news_kafka_consumer_lag{group=news-cleaner|news-indexer|news-tagger} = 0` |
| 对账 | MySQL 97 / ES 97，mget 抽样 97，missing=0、extra=0，`passed=true` |

> 压测数字只代表这台本机在热索引、单分片、20 并发下的读接口表现，不应写成年日均量/QPS；正式简历请在目标部署环境用 k6 复测。ApacheBench 会因响应体中 `tookMs` 数字位数变化报 `Length` failed，这不等于 HTTP 失败；请用校验状态码的脚本或关掉长度检查。

> 本机没有 Docker，上面表格里的业务联调是用本机 MySQL、Maven 分发的 Kafka 4.1.2、ES 8.15.0 + IK 手动完成的；Compose 配置与三个 Docker 镜像由 GitHub Actions 的 `compose-config` 和 `images` job 在容器环境中验证。
>
> Windows 上如果 Java 访问 StockTitan 报 `PKIX path building failed`，是 JDK 自带 CA 没包含该证书链；可先更新 JDK，或临时用 `-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT -Djavax.net.ssl.trustStore=NUL` 启动（本次联调采用后者，未修改应用安全策略）。

观测指标：

- `news_kafka_consumer_lag{group=...}`：消费积压。
- Actuator health：数据库等已配置组件的健康；Kafka/ES 的可用性通过业务接口、对账和指标观察（ES 不可用时检索 API 返回 503，Kafka 不可用时队列消费者重试并体现在积压/DLQ）。
- ES `took`：检索 API 返回体 `tookMs`。
- MySQL 质量事实表；Prometheus 采集后可接 Grafana 做质量与积压看板。

## 10. GitHub Actions、CI/CD 与部署

工作流：[`.github/workflows/ci-cd.yml`](.github/workflows/ci-cd.yml)。触发器：`pull_request`、推送 `main`、推送 `v*` tag、手工 `workflow_dispatch`。

| Job | 做什么 | 何时 |
|---|---|---|
| `java` | 41 个 JUnit 5 单测、Maven 打包 | PR / push / 手工 |
| `python` | pytest、合成样例上的规则基线评估 | PR / push / 手工 |
| `compose-config` | `docker compose config --quiet` 校验全栈 Compose | PR / push / 手工 |
| `images` | 构建 web、tagger、ES+IK 三个 Docker 镜像；push 时推 GHCR | PR 只构建；push 时发布 |
| `deploy` | SSH 到服务器 `git pull --ff-only`，基于 Docker Hub 镜像源构建三个镜像，`up -d --no-build` + 健康检查 | 仅 main 且 `DEPLOY_ENABLED=true` |

镜像发布到 GitHub Container Registry：

- `ghcr.io/zzzyjjj/stocks-precision-web`
- `ghcr.io/zzzyjjj/stocks-precision-tagger`
- `ghcr.io/zzzyjjj/stocks-precision-es`

标签包含 `latest`（默认分支）、完整 `sha-<commit>`，tag 推送还包含 tag 名。**GHCR 包默认私有**。当前部署服务器访问 GHCR 的 CDN 很慢，但 Docker Hub 镜像源正常，因此 `deploy` job **不在服务器上拉 GHCR**，而是 `git pull` 后用 Dockerfile 顺序构建三个镜像再启动；GHCR 镜像继续作为 CI 构建产物和回滚材料。镜像里的 Playwright/Selenium 从旧爬虫代码中移除后，Web 镜像的构建时间和体积也明显下降。

启用真正的服务器部署需要一次性配置服务器和 GitHub Secrets，步骤见 [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md)。没有配置 `DEPLOY_ENABLED` 时，工作流仍然会跑测试、校验 Compose 和发布镜像，不会误触发服务器部署。

Compose 已对容器设置 `mem_limit`、JVM 堆上限（Web/Kafka）和 `ES_JAVA_OPTS=-Xms256m -Xmx256m`，也给 MySQL 调低了 buffer pool，适合 3–4GB 内存的小服务器；启动后请用 `docker stats` 关注与同机其他服务的资源占用。国内服务器可在 `.env` 设置可选 `MAVEN_MIRROR_URL=https://maven.aliyun.com/repository/public` 和 `PIP_INDEX_URL=https://mirrors.tencentyun.com/pypi/simple`，Docker 构建 Web/tagger 镜像时会自动使用；不设置则沿用 Maven Central / PyPI。

## 11. 已知边界与取舍

- StockTitan RSS 目前只提供标题/链接/时间，没有正文；article 页面直接抓取返回 403。因此 `content` 字段与 IK mapping 已就绪，但当前真实正文为空，检索主要基于 title/titleZh/LLM summary。下一步可加允许的正文抓取/授权数据源。
- 部分网络环境（如境内服务器）无法解析或访问 StockTitan；此时可通过 `NEWS_RSS_URL` 配置多个可访问的 RSS 源，并用 `SYMBOL|URL` 显式标注股票代码。当前质量规则白名单包含 `stocktitan` 与 `yahoo`，添加新源时需同步更新 `quality-rules.yml`。
- 未落完整 Outbox：写库与发消息的缝隙用 `clean_published_at` + 重放补发补偿；如果未来要严格 exactly-once，可加事务 outbox 表并把状态变更与 outbox 写入同一事务。
- 历史 3925 行未自动重算 SimHash/翻译/标签；`quality/reaudit` 会如实暴露缺失，不会伪造完整率。需要时可写一次性回填任务。
- LLM 评估样本需要人工标注；当前示例只是合成样例，不能当作准绳。
- Python tagger 的 Redis 缓存是旁路；Redis 不可用不影响链路，只会增加重复调用费用。
- 认证：全站页面和业务 API 现由单账号 Session 登录保护，登录页、认证接口和 `/actuator/health` 除外；`NEWS_ADMIN_TOKEN` 和 `COLLECT_SYNC_GTOKEN` 仍在登录后继续生效，不能绕过站点登录。当前只有共享账号，没有用户注册、角色和多用户数据隔离；线上是 HTTP，登录密码需等后续 HTTPS 才能防止链路窃听。

## 12. 目录

```text
stocks-web/                    Spring Boot 服务（采集、Kafka、MySQL、质量、ES、对账）
  src/main/resources/static/dashboard.html  只读演示看板
  src/main/resources/static/chat.html       独立股票问答聊天窗口
  src/main/resources/static/login.html      单账号登录页
  src/main/java/com/yajing/auth/            登录过滤器、Session 登录与认证接口
  src/main/resources/quality-rules.yml
  src/main/resources/elasticsearch/stock-news-index.json
stocks-web/src/test/           JUnit 5 单测
sotcks-mcp/                    原有 MCP 数据查询模块（旧 MySQL，独立示例）
ai/tagging/                    Python LLM 打标消费者
ai/eval/                       JSONL 标注评估脚本
infra/mysql/                   初始化 schema + 存量迁移
infra/elasticsearch/           IK 插件镜像
Dockerfile                      Java 服务多阶段构建
docker-compose.yml              一键启动 MySQL/Redis/Kafka/ES/tagger/Java
.github/workflows/ci-cd.yml     CI + 镜像发布 + 可选 SSH CD
docs/DEPLOYMENT.md              GitHub Actions、GHCR、服务器部署与密钥说明
perf/search_load.py            无 k6 时的标准库压测脚本（本次实测来源）
perf/result-local-2026-12-22.json  本次本机压测结果
perf/k6-search.js              检索压测脚本
docs/RESUME.md                 简历素材（不虚报数字）
docs/INTERVIEW.md              面试追问与回答要点
```
