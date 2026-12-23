# 面试追问与回答要点

以下回答都对应本仓库的实现，建议先自己跑一遍 compose + 检索 API，再按自己的语言改写。

## 1. 为什么上 Kafka？是不是过度设计？

- 真实痛点：采集线程同时做翻译、Playwright 抓标签、写库、发钉钉，任何一步慢都会拖住整轮采集；失败没有重试/死信；后续还要加 LLM 打标和 ES 索引，继续串行会更脆。
- Kafka 带来：三个阶段解耦、可独立扩容、可重放、统一积压/延迟观测。
- 不是所有项目都该上：如果只是日几百条的 demo，直接事务 + 定时任务可能更简单。这个项目的业务目标是“资讯数据精准性平台”，链路需要重放、隔离坏数据、跨语言打标，Kafka 是有收益的。
- 代价：消息语义从“方法调用”变成“至少一次”，需要幂等、DLQ、对账；这些代码都在仓库里。

## 2. 怎么保证消息幂等？是不是 exactly-once？

不是 exactly-once，而是 **at-least-once + 业务幂等**：

- 精确去重：URL 归一化后算 SHA-256，写 `url_hash` 唯一键；并发重复插入会被数据库 `DuplicateKeyException` 拦截，按 DUPLICATE 处理。
- ES 文档 id 固定为 MySQL 主键，`index` 操作天然 upsert，重复索引不产生新文档。
- 消费端手动 commit；先 produce 成功再 commit，异常 seek 回原 offset。
- DingTalk 用 `notified_at` 防止重复推送。
- Python LLM 结果用 Redis 缓存；即使重复打标，downstream 仍幂等。
- 取舍：没有做 Kafka 事务和完整事务 outbox。写库成功后、发 `news.clean` 前崩溃，用 `clean_published_at` 为空 + 重放消息来补发；如果生产要求严格 exactly-once，需要 outbox 表与状态变更同事务。

## 3. Kafka 分区、消费组怎么设？为什么 key 这么选？

- `news.raw`/`news.clean`/`news.tagged` 各 3 分区，单机副本 1；本地开发环境，生产应 3 副本并跨机架。
- `news.raw` key 是归一化 URL hash（拿不到合法 URL 时退化为股票代码），同一篇文章落同一分区，避免并发插入竞争；`news.clean/tagged` key 是 articleId，保持单篇文章阶段内有序。
- Java 两个消费组：`news-cleaner`、`news-indexer`；Python 一个 `news-tagger`。Consumer concurrency 3 与分区数对齐；再大不会提升单组吞吐。
- 消费组重平衡期间可能重复消费（未提交 offset），这正是业务幂等要兜底的场景。

## 4. 消息丢失、重复、积压分别怎么处理？

- 丢失：生产端 `acks=all` + 幂等生产；消费端禁止自动提交；生产成功后才提交；Java 写入重试，失败进 DLT；Python 处理异常 seek 回退。剩余风险是 DLQ 需要监控，不能当“已处理”。
- 重复：唯一键、确定性 ES id、Redis 缓存、notified_at。
- 积压：`KafkaLagMonitor` 计算 `latest - committed` 暴露到 Prometheus；可看 `news_kafka_consumer_lag{group=...}`；扩展 consumer 数（<=分区数）、检查 LLM 延迟/ES 写入/DB 锁；DLQ 里若有大量消息说明重试耗尽，要修消费逻辑并重放。Python 慢时优先加 LLM 缓存而不是盲目加分区。

## 5. 重试与死信队列的具体配置？

- Java：`DefaultErrorHandler` + `FixedBackOff(1000ms, 3)`；`IllegalArgumentException`（JSON/参数错误）配置为不可重试，直接 DLT；`DeadLetterPublishingRecoverer` 发到 `news.dlq`，保留原分区和异常头。
- Python：Schema/LLM 失败重试 2 次后降级为规则，不阻塞；只有消息本身无法处理（JSON 非法、缺 articleId/title）才写 DLQ 并 commit；Kafka produce/flush 失败 seek 回原 offset。
- DLQ 不是终点：面试可以讲“下一步给 news.dlq 配监控告警和手动重放接口（按 original topic 重投）”。当前已经落错误原因和原始消息。

## 6. ES 里 text 和 keyword 的区别？为什么 mapping 这么设计？

- `text` 会分词，用于全文检索，不能直接聚合/精确过滤；`keyword` 不分词，用于精确过滤、排序、聚合。
- title/titleZh/summary/content 使用 IK（建索引 ik_max_word，搜索 ik_smart）；stockCode/source/sentiment/topics/entities 用 keyword。
- `title.keyword` 子字段用于需要按完整标题精确匹配/排序的场景；`publishedAt` 是 date，`publishedAtMillis` 是 long 用于稳定排序/游标。
- `dynamic=strict` 防止脏字段悄悄写入，字段变更走新索引版本而不是线上改 mapping。

## 7. 为什么用 IK？有没有考虑过中文分词效果？

- 股票资讯标题多为英文，中文主要来自翻译；IK 适合中文标题/摘要的召回。
- ik_max_word 提高召回，ik_smart 降低查询噪声；查询时用 `multi_match` 并对 title 加权，避免正文/摘要权重压过标题。
- 分词不是银弹：需要词典（公司名/产品名）和同义词，后续可以加自定义词典、同义词图、query 改写；这些是上线后的迭代项。

## 8. 为什么不用深分页？search_after 解决了什么？

- `from+size` 深分页需要在每个分片取 from+size 条、协调节点汇总排序，翻到第 N 页成本随 N 增大，内存/CPU 爆炸，且结果不稳定。
- `search_after` 用上一页最后一条排序值作为下一页起点，每个分片只取 size 条，不需要全局 offset；需要稳定的唯一 tie-breaker（这里用 `publishedAtMillis desc, id asc`）。
- 代价：不能随机跳页，只适合“下一页/滚动”；游标由服务端编码排序键，客户端不解析内部结构。

## 9. 为什么搜索条件放 filter context？

- `must.multi_match` 参与相关性打分；`stockCode`/`source`/`sentiment`/`topic`/时间范围对评分无意义，放 `filter` 可以跳过打分，并利用 filter cache，降低延迟。
- 聚合字段必须是 keyword；ES 会自动 cache 聚合结果（可以配合请求缓存）。
- 查询不使用通配符/脚本；只按索引字段查。

## 10. 分片、副本、refresh、segment merge 怎么理解？

- 分片决定并行度和单分片数据量；副本提高可用性和读吞吐但占存储。本地单节点 1 分片 0 副本；生产 3 分片 1 副本，避免小索引分片过多导致集群状态和文件句柄开销。
- refresh 把内存 buffer 变成可搜索的 segment，默认 1s，所以 ES 不是实时数据库；本系统用 ES 读、MySQL 事实源保证最终一致。
- refresh 不等于持久化：写入先写 translog，segment flush 才持久化；节点异常重启会回放 translog。
- segment merge 在后台合并小段、回收删除文档；会消耗 IO/CPU，批量导入可临时调大 refresh_interval、关闭副本再恢复。

## 11. MySQL 和 ES 怎么保持一致？

- 当前：MySQL 是事实源；Java 消费 `news.tagged` 时先更新 MySQL 标签并记录 `tagged_at`，再 upsert ES，成功后更新 `indexed_at`；失败重试/DLQ。
- 定期对账：按 fetched_at 窗口（排除 5 分钟 grace）比较数量，再做 mget/回查抽样，记录 missing/extra；这样能发现异步链路滞后或丢索引。
- 重建：`POST /api/admin/search/reindex?targetIndex=...` 批量从 MySQL 回填到新索引，成功后原子切别名，读流量不中断。
- 未来：`Canal/Debezium` 或本地消息表（outbox）把 DB 变更与 ES 索引放进一条可靠事件流；当前项目没上完整 outbox，是明确取舍。

## 12. 质量指标如何定义？五类规则各是什么？

- 完整性：必填字段齐全、可选字段缺失（中文标题）告警。
- 有效性：格式/枚举/时间合法/来源白名单。
- 唯一性：URL 精确重复（ERROR）与 SimHash 近似重复（WARN）。
- 时效性：采集时间 - 发布时间超过阈值（24h WARN）。
- 一致性：GMT 与北京时间偏移 8 小时；MySQL↔ES 对账是系统级一致性。
- 报告：每维度通过率 = 通过规则结果数 / 执行规则结果数；整体同理。文章日期按 `pub_date_gmt` 归属。
- 为什么 ERROR 隔离而 WARN 放行：隔离标题为空/来源非法这类无法安全消费的数据；翻译失败、近似重复未必是脏数据，直接隔离会造成漏召回，所以先告警并保留，后续人工/任务修复。

## 13. 规则引擎为什么不用 Drools？

- 当前规则是字段级判断/少量跨字段比较/数据库去重，类型有限且需要强可解释性；自己写“读取 YAML → 执行 → 逐条结果”代码量小、单测容易、性能可预测。
- Drools 适合复杂条件组合、规则热更新、风控场景，但会引入规则编译、会话、外部依赖和排障成本。
- 如果要扩展：把 `QualityRuleEngine` 的 switch 拆成策略工厂，加规则优先级、规则版本和规则执行链；数据量和规则复杂度上来后再评估规则引擎中间件。

## 14. LLM 打标准确率怎么评估？200 条怎么标？

- 抽样要覆盖不同情绪/主题/来源/时间；人工标注基线由人独立完成，模型输出与之比对，不能用模型生成的标签再评模型。
- 指标：情绪 accuracy + 95% Wilson 区间、macro-F1；主题/实体 micro P/R/F1 及 exact match；重要度 MAE；摘要人工评分（当前脚本只检查非空，不能替代质量评分）。
- 固定模型、prompt 版本、temperature=0、缓存策略；对无法判定的样本用 UNKNOWN，不要硬猜。
- 当前仓库有评估脚本和合成示例，真实 200 条需要自己标；示例报告不得当简历数字。
- 工程保障：JSON Schema、失败重试、规则降级、Redis 缓存，降级模型明确标 `rule-fallback-v1`。

## 15. P99 怎么测？怎么判断瓶颈？

- 用 k6 固定并发/时长打 `/api/news/search`，看 k6 p95/p99、失败率；同时看 ES `took`、应用 CPU/GC、ES CPU/堆、MySQL 连接和 Kafka lag。
- 先确认瓶颈在哪一层：网络/线程池？ES query 慢？GC？refresh 太频繁？数据量/分片？
- 优化顺序：filter 上下文、IK/字段、去掉深分页、批量写入、减少 refresh、扩副本/分片；不要先加机器掩盖慢查询。
- 本项目 `perf/k6-search.js` 提供脚本；没有实测数据前不要写具体毫秒/QPS。

## 16. 为什么 MySQL 用 url_hash 唯一键而不是 link 唯一键？

- 同一文章可能带 utm/不同 query/尾斜杠，原始 link 不同但语义相同；只对原始 link 建唯一键无法达到业务幂等。
- 归一化规则：scheme/host 小写、去默认端口、去 fragment、去跟踪参数、query 排序；path 不做小写，避免合并不同大小写敏感资源。
- 历史库用 SHA256(TRIM(link)) 回填主记录；应用写入统一使用归一化 hash。注意历史重复记录保留且标 DUPLICATE，不会静默删除，便于审计。

## 17. 新项目里有哪些 AI 辅助生成的代码？你 review 时发现了什么？

诚实回答“用了 AI 辅助”并不减分，关键是能讲出审查过程。可讲：

- 让 AI 生成 JUnit 用例后，发现 `searchAfter` 游标测试用了合法游标却断言抛异常，改成真正非法 token 用例；
- Kafka 4 的 `NewTopic` 从 Spring 包变成 `org.apache.kafka.clients.admin.NewTopic`，编译错误暴露版本迁移差异；
- ES Java Client 8 的 range 数值参数是 Double，不是 Long，编译期修正；
- 应用启动时 Boot KafkaAdmin 在 broker 不可用时阻塞启动，于是关闭 auto-create，改为自定义 `NewsKafkaInitializer` 延迟/重试创建 topic；
- 真机联调 reindex 切别名时发现：ES Java Client 的 `Action.Builder` 一次只能装一种 action，`add` 后再 `remove` 会覆盖，导致“旧别名删了、新别名没建”。改成显式构建多条 `Action` 一次性原子提交，并增加 v1→v2→v3 切换与重启跟随别名的验证；
- RSS 源现在返回 gzip，ROME `XmlReader(URL)` 直接解析会报“前言中不允许有内容”；改为 HttpURLConnection + 手动解压 + 测试覆盖；
- 单测里 mock 的 `NewsProperties` 若用纯 mock 会返回 null，改用 Spy，测试更真实。
- 还会讲：AI 不给生产指标数字，压测/标注结论必须自己跑数据。

## 18. 如果 Kafka 或 ES 挂了，系统会怎样？

- Kafka 挂了：采集定时任务记录错误并等下一轮；业务消费停；应用可启动（已关闭启动期 broker 依赖）；Kafka 恢复后 topic 初始化重试、消费者按 offset 继续；期间 MySQL 数据和 ES 之间可能滞后，对账会暴露。
- ES 挂了：检索 API 返回 503；Java 索引消费者重试后进 DLQ；MySQL 继续保存；ES 恢复后可用 reindex 全量回填并切别名；对账报告 missing。
- LLM 挂了/无 key：Python 重试 2 次后规则降级并标记模型；不影响链路可用性。
- Redis 挂了：tagger 使用进程内缓存或重复调用 LLM，不影响正确性。

## 19. 为什么选 MySQL+ES 双写，而不是只用一个？

- MySQL 作为交易/事实库保证写入业务规则、事务和质量事实；ES 用于全文检索/聚合/高亮，读多写少。
- 单用 MySQL 做中文全文/聚合不合适，单用 ES 做事实源难保证事务和去重。
- 双写带来一致性问题，所以有对账/重放/别名重建；这是本项目的核心工程权衡。

## 20. 如果让你继续优化，优先级是什么？

1. 事务 outbox/CDC，消除 MySQL→Kafka→ES 的缝隙，并补 DLQ 重放接口。
2. LLM 真实 200 条标注+分层评估，补提示词版本、失败样本分析和成本监控。
3. 正文抓取/授权数据源，让 `content` 字段真正有值，补充同义词/自定义词典。
4. 批量消费/批量 index、Kafka 分区扩展、Grafana 质量/积压看板。
5. 安全：接口鉴权、限流、只读演示账号、Kafka/ES TLS、密钥管理。

## 21. CI/CD 怎么设计的？

- 工作流在 `.github/workflows/ci-cd.yml`：PR/push 触发 Java 单测+打包、Python pytest+离线评估、`docker compose config` 校验；`images` job 用 matrix 构建 web/tagger/es 三个镜像。
- `push main` 时才会登录 GHCR 并推送镜像，tag 推送发布带 tag 的镜像；PR 只构建不推送。
- 部署默认关闭，通过仓库变量 `DEPLOY_ENABLED=true` 显式打开；SSH 的 host/user/path/key 全部放 GitHub `production` environment 的 Secrets，不进仓库。
- CD 在服务器上执行 `git fetch/checkout main` + `git pull --ff-only`，顺序 `docker compose build stocks-web/news-tagger/elasticsearch`，再 `docker compose up -d --no-build`，通过 `docker compose exec stocks-web curl` 轮询 `/actuator/health`；健康检查超过 5 分钟失败则 job 失败。
- 为什么在服务器上构建而不是拉 GHCR：这台服务器访问 GitHub 的 CDN 只有几十 KB/s，拉几 GB 镜像会非常久；实测 Docker Hub 镜像源很快。构建产物仍推 GHCR 作为可审计 artifact，部署则使用服务器本地缓存构建。Dockerfile 的 BuildKit Maven 缓存、顺序构建和 Maven 堆上限 `-Xmx512m` 用于控制 3.3GB 服务器上的内存与耗时。
- 旧 Playwright/Selenium 爬虫已不再使用，因此删除了相关类和约 176MB 依赖，减少构建时间/镜像体积，也避免无用的浏览器相关组件进入生产镜像。
- 密钥方面：历史 Gitee 仓库里曾提交过 `.env`，所以公开 GitHub 仓库使用干净历史；旧百度翻译/DingTalk 凭据应全部轮换，新的凭据只放服务器 `.env` 或 GitHub Secrets。

## 22. CD 失败时怎么回滚、怎么保证安全？

- 代码回滚优先 `git revert` 后重新 push 让工作流重建；GHCR 保留旧 `sha-*` 镜像可作为额外回滚材料。
- 部署策略使用 `git pull --ff-only`，服务器本地改动导致 pull 失败会直接让 job 失败，而不是静默覆盖。服务器访问 GitHub 443 异常时，使用只读 Deploy Key 的 SSH remote，仍是同一套 `git pull`。
- MySQL/ES 数据在 named volume 中，代码回滚不动数据卷；数据库 migration 要有备份与单独步骤，不放进自动部署脚本。
- 服务器只暴露 SSH 和反向代理的 80/443；MySQL/Redis/Kafka/ES 与 Java 端口默认绑定 `127.0.0.1`，公网访问走 Nginx/Caddy。

## 23. Agent 可以直接问答股票，为什么还需要这个系统和 MCP？

- **Agent 是交互层，数据平台是数据和工具层。** 通用 Agent 能生成语言答案，但要回答“今天某只股票有什么新闻、消息来自哪里、数据是否通过质量规则”，它需要实时、可靠、可追溯的数据来源；模型自身知识可能过时，也容易编造来源。
- **这个系统不是聊天壳。** 它从 RSS 采集开始，经 Kafka 异步链路、MySQL 事实存储、五维质量规则、去重/隔离、LLM 打标、ES 检索、对账，最终才通过看板、REST 或 MCP 对外提供数据。优势是可追溯、可审计、质量可控、可复用，而不是“能回答一句话”。
- **MCP 的价值是标准工具协议。** 它让 Claude、Cursor 等外部 Agent 能发现并调用搜索、质量、结构化查询等工具，不用为每个客户端重复写集成；MCP 不提供数据，也不替代后端系统。
- 当前仓库的 `sotcks-mcp` 是旧的 MySQL 查询模块，仍可演示 MCP 工具接入，但不在新 Kafka/ES 主链路上；新系统目前主要通过 Java REST API 对外服务。如果要让外部 Agent 使用新的 ES 检索/质量结果，应将 MCP 工具改接新服务。
- 站内问答 Agent 直接复用内部 ES 检索和模型调用，不绕 MCP，降低延迟和链路复杂度；MCP 主要服务于外部 Agent 接入场景。

## 24. 站内问答 Agent 怎么控制 token 成本？

- 模型用独立配置 `AGENT_LLM_*`，不会因为配置问答而顺带开启 tagger 的全量 LLM 打标。
- 每问最多检索 3 条资讯作为上下文，限制问题长度，`max_tokens=700`，降低无关上下文和输出成本。
- 每个浏览器会话在服务端 `HttpSession` 计数 3 次；第 4 次在调用模型前直接返回固定提示，不消耗 token。
- 没有配置 `AGENT_LLM_API_KEY` 时走检索降级，不调用模型；Key 不进入前端或日志。
- 这是按浏览器会话的软额度，清 cookie 可重置；已有全站登录后额度仍按 Session 计数，退出重登也会重置。如果要防刷，需要按账号/用户/IP 配额和网关限流。

## 25. 全站登录怎么实现的？安全边界是什么？

- 单账号 Session 登录：`AuthFilter` 统一拦截页面和业务 API，只放行登录页、登录/退出/登录状态接口和 `/actuator/health`；未登录页面 302 到登录页并带 `next`，API 返回 401。
- `AuthController` 提供登录、退出、`me`；登录成功后把用户名写入 `HttpSession`，并调用 `changeSessionId()` 缓解 Session Fixation；Cookie 设置 `HttpOnly`、`SameSite=Lax`，12 小时无活动过期。
- 用户名/密码来自 `SITE_AUTH_USERNAME` / `SITE_AUTH_PASSWORD`，密码不写进代码、前端或日志；密码为空时站点保持锁定而不是放开访问。
- 边界：当前是单共享账号，没有角色/多用户隔离，也没有登录限流；线上是 HTTP，密码仍可能被链路窃听，正式部署必须用 HTTPS，进一步可换 BCrypt 持久化、SSO 和网关限流。
