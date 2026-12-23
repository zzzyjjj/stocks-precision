# 简历素材（基于本次升级的代码与复现结果）

> 下面的数字标记为 `<...>` 的项必须在跑完压测/标注后填写；不要把示例文件、fallback 或合成数据的结果当真实指标。

## 项目名称

**股票资讯数据精准性平台（Java / Spring Boot / Kafka / MySQL / Elasticsearch / Python / LLM）**

GitHub：<https://github.com/zzzyjjj/stocks-precision>

## 一句话定位

把原有 RSS 股票资讯采集系统升级为面向资讯/舆情场景的数据精准性平台：采集、清洗、去重、打标、检索、质量监控、对账全链路，可重放、可解释、可度量。

## 可直接改成 4 条简历

1. **数据同步链路**：设计并实现“RSS 采集 → Kafka → Spring Boot 清洗入库 → Python LLM 打标 → Elasticsearch 检索”的近实时资讯数据链路；以归一化 URL 的 SHA-256 唯一键 + 消费端补发指针实现幂等与故障恢复，覆盖日增 `<X>` 条资讯（当前历史库 3925 行，已迁移 3051 条 ACTIVE 主记录）。
2. **检索与索引**：基于 Elasticsearch 完成资讯索引与查询设计（IK 分词、text/keyword 多字段 mapping、filter 上下文、聚合、高亮、search_after 游标分页、别名切换与 bulk 回填）；本机 20 并发/2000 请求压测 QPS 964.85，P95 31.25ms，P99 39.95ms，0 错误；全量回填 3148 篇 Active 资讯并验证两页 search_after 无重叠。
3. **质量规则与对账**：实现 YAML 配置驱动的五维数据质量规则引擎（完整性、有效性、唯一性、时效性、一致性），逐条记录质量结果，ERROR 阻断/隔离、WARN 只告警；实现 MySQL↔ES 定时对账（数量 + mget 抽样 + 回查），输出 missing/extra 明细与通过结果；对 3925 行历史数据重算质量规则，暴露 858 条 URL 重复、16 条缺链接、3755 条缺中文标题等问题；首轮新数据 97 篇质量通过率 95.74%。
4. **LLM 打标与工程化**：实现 Python LLM 打标消费者（JSON Schema 校验、重试、Redis 缓存、无 key 规则降级、至少一次消费）及人工标注评估脚本（accuracy 置信区间、macro-F1、主题/实体 micro-F1、重要度 MAE）；补充 41 个 JUnit 5 与 6 个 pytest 单测、Docker Compose、Prometheus 消费积压指标、桌面/手机自适应只读看板、单账号全站 Session 登录、站内问答 Agent（ES 检索上下文 + DeepSeek 兼容模型 + 每会话 3 次服务端限额）与 k6 压测脚本。

## 备选第 5 条

- 使用 GitHub Actions 完成 Java/Python 单测、Compose 配置校验、三镜像构建与 GHCR 发布；SSH CD 在服务器上自动 `git pull`，基于 Docker Hub 镜像源顺序构建三个镜像，再执行 `docker compose up -d --no-build` 并做健康检查。Docker Compose 一键启动 MySQL、Redis、Kafka、带 IK 插件的 ES、tagger 与 Java 服务。

## 面试前必须补齐的数据

- `<X>`：每日新增消息量（按 Kafka 生产/消费条数或 MySQL 日增量算；当前实测是单轮 RSS 97 条，不是日均量）。
- 压测数字口径：本机 20 并发、2000 请求、热索引、单分片；QPS 964.85、P95 31.25ms、P99 39.95ms。投递前在目标机器用 k6 复测，不要把本机数字说成生产容量。
- LLM 真实 200 条标注评估报告：模型、prompt 版本、样本数、accuracy、macro-F1；当前只有合成示例，正式评估必须先人工标 200 条，否则删掉 LLM 准确率表述，只写“Schema 校验 + 缓存 + 降级 + 评估框架”。
- 历史重复/缺失数字来自本次真实库（3925/3051/858/16/3755/3512），可写。
- 当前实测环境能讲的闭环：真实 Kafka + ES 8.15.0/IK + MySQL，97 条 RSS 经 Java 清洗/翻译、Python 打标、Java 索引，MySQL 与 ES 数量一致；消费组积压指标为 0。

## 面试讲法（30 秒版本）

“原来这个项目是一分钟抓一次 StockTitan RSS，翻译后写 MySQL、发钉钉；查重只靠采集线程里的 selectCount。升级时我先把写入口收敛成 Kafka，raw 消费者只做归一化、幂等、翻译、规则和落库，clean 交给 Python 做 LLM 打标，tagged 再由 Java 写 ES，最后用 MySQL 作为事实源做读模型回填和定时对账。质量规则做成 YAML 配置，ERROR 进隔离、WARN 仅告警；检索用 search_after，不暴露 from 深分页。历史数据我做了迁移和审计，3925 行里暴露了 858 条重复和 16 条缺链接。最大的取舍是没有上完整事务 outbox，而是用唯一键 + clean 补发指针补偿写库和发消息之间的缝隙，这个边界我能在面试里讲清楚。”
