# GitHub Actions、CI/CD 与服务器部署

仓库：<https://github.com/zzzyjjj/stocks-precision>

## 1. CI/CD 概览

唯一工作流：[`.github/workflows/ci-cd.yml`](../.github/workflows/ci-cd.yml)。

触发条件：

- `pull_request`：只做测试和镜像构建，不发布、不部署。
- 推送 `main`：测试 → 构建并推送 GHCR 镜像 → 如果 `DEPLOY_ENABLED=true`，SSH 部署到服务器。
- 推送 `v*` tag：测试 → 构建并推送带 tag 名的 GHCR 镜像，不自动 SSH 部署。
- 手工 `workflow_dispatch`：只验证，不推送/部署。

### Jobs

| Job | 作用 |
|---|---|
| `java` | `mvn -B -pl stocks-web -am test`，然后打包 |
| `python` | tagger 的 pytest + 合成样例上的 fallback 基线评估 |
| `compose-config` | 用 `.env.example` 校验 `docker-compose.yml` |
| `images` | 构建 web / tagger / es-ik 三个镜像；push 时推 GHCR |
| `deploy` | SSH 到服务器更新代码、顺序构建三个本地镜像、Compose 启动、等待健康检查 |

## 2. GitHub Container Registry

推送 main 后会生成：

```text
ghcr.io/zzzyjjj/stocks-precision-web:latest
ghcr.io/zzzyjjj/stocks-precision-web:sha-<full commit sha>
ghcr.io/zzzyjjj/stocks-precision-tagger:latest
ghcr.io/zzzyjjj/stocks-precision-tagger:sha-<full commit sha>
ghcr.io/zzzyjjj/stocks-precision-es:latest
ghcr.io/zzzyjjj/stocks-precision-es:sha-<full commit sha>
```

tag 推送还会生成对应的 tag 名。

GHCR 包默认是 **Private**。它在这条流水线里作为可审计的 CI 产物和回滚材料；当前服务器的 `deploy` job **不拉 GHCR 镜像**，原因是这台服务器访问 GitHub 的 CDN 只有几十 KB/s，拉数 GB 镜像会阻塞部署，而 Docker Hub 镜像源和 Maven 源速度可以接受。因此 CD 采用：

- `git pull --ff-only` 获取代码；
- `docker compose build stocks-web`、`build news-tagger`、`build elasticsearch` 顺序构建（Dockerfile 使用了 BuildKit 的 Maven cache mount，Maven JVM 限 `-Xmx512m`）；
- `docker compose up -d --no-build` 启动。

如果想让别人直接 `docker pull`，打开 GitHub → 个人主页 → Packages → 对应 package → Package settings → Change visibility → Public。

如果手工在服务器上使用 GHCR 镜像，可在根目录 `.env` 设置：

```dotenv
WEB_IMAGE=ghcr.io/zzzyjjj/stocks-precision-web:latest
TAGGER_IMAGE=ghcr.io/zzzyjjj/stocks-precision-tagger:latest
ES_IMAGE=ghcr.io/zzzyjjj/stocks-precision-es:latest
```

然后 `docker compose pull && docker compose up -d --no-build`。私有包需要先 `docker login ghcr.io`。

## 3. 服务器一次性准备

需要：

- Linux 服务器，已安装 Docker Engine 与 Docker Compose v2
- Git
- 一个专用部署用户（不建议 root）；该用户需在 `docker` 组中，并能免密访问 GitHub 仓库
- 服务器可访问 Docker Hub 或镜像源（MySQL/Redis/Kafka/Maven/Python/ES 基础镜像），以及 Maven Central、PyPI 和 IK 插件下载地址；部署本身不依赖 GHCR
- 对外只开放 SSH 和应用访问端口；MySQL/Redis/Kafka/ES 在本 Compose 里只绑定 `127.0.0.1`

```bash
# 以部署用户执行
sudo mkdir -p /opt/stocks-precision
sudo chown "$USER":"$USER" /opt/stocks-precision
git clone https://github.com/zzzyjjj/stocks-precision.git /opt/stocks-precision
cd /opt/stocks-precision
cp .env.example .env
chmod 600 .env
vi .env
```

如果服务器访问 GitHub HTTPS 超时（部分云服务器会如此），不要改仓库内容，给服务器生成一把 SSH key，把它作为**只读 Deploy Key** 加到 GitHub 仓库，然后把 clone/pull 地址改为 `git@github.com:zzzyjjj/stocks-precision.git`：

```bash
ssh-keygen -t ed25519 -N "" -C "stocks-precision-server" -f ~/.ssh/github_stocks_deploy
cat ~/.ssh/github_stocks_deploy.pub
# 把公钥加到 GitHub 仓库 Settings → Deploy keys，勾选 read-only
git clone git@github.com:zzzyjjj/stocks-precision.git /opt/stocks-precision
```

`.env` 至少需要检查：

- `MYSQL_ROOT_PASSWORD`：生产改成强密码
- `BAIDU_TRANSLATE_*`：翻译（可留空；留空时中文标题会缺失并触发质量规则 WARN）
- `NEWS_SOURCE`：来源名，必须与质量规则 `SOURCE_WHITELIST` 匹配；仓库内置 `stocktitan`、`yahoo`
- `NEWS_RSS_URL`：默认 StockTitan；无法访问时可配置多个可访问源，格式为 `SYMBOL|URL;SYMBOL2|URL2`，`SYMBOL` 会作为该源文章的 `stockCode`
- `NEWS_COLLECT_CRON`：采集 cron，默认 `*/59 * * * * ?`
- `LLM_BASE_URL`/`LLM_API_KEY`/`LLM_MODEL`：tagger 打标用；不填会走 `rule-fallback-v1`
- `AGENT_LLM_BASE_URL`/`AGENT_LLM_API_KEY`/`AGENT_LLM_MODEL`：站内问答 Agent 独立使用，默认 DeepSeek；Key 留空时只返回站内检索降级结果，不影响 tagger
- `SITE_AUTH_USERNAME`/`SITE_AUTH_PASSWORD`：全站单账号登录；用户名默认 `admin`，密码**必须**设置为强随机值，否则除健康检查外的页面/API 都无法登录。密码只存服务器 `.env`，登录页为 `/login.html`
- `NEWS_NOTIFY_ENABLED`：公网演示建议先设 `false`，确认钉钉凭据已轮换后再打开
- `NEWS_ADMIN_TOKEN`：生产必须设置，保护 `/api/admin/**`
- `COLLECT_SYNC_GTOKEN`：`/rgbj-server/collect/sync/**` 鉴权；不设置则接口关闭
- `WEB_BIND`：默认 `127.0.0.1`，公网直接访问 IP:6060 才设为 `0.0.0.0`；推荐始终保持回环并用反向代理
- `MAVEN_MIRROR_URL`：可选；在国内服务器构建时设为 `https://maven.aliyun.com/repository/public` 可显著加速 Maven 依赖下载
- `PIP_INDEX_URL`：可选；国内服务器可设为 `https://mirrors.tencentyun.com/pypi/simple`，加速 tagger 镜像的 pip 安装
- 不要提交 `.env`

可直接用 SSH 隧道访问站点，无需暴露 6060：

```bash
ssh -L 6060:127.0.0.1:6060 ubuntu@your-server
# 浏览器打开 http://127.0.0.1:6060/login.html，使用服务器 .env 中的 SITE_AUTH_* 登录
```

或者用 Caddy/Nginx 反向代理 `127.0.0.1:6060`：

```text
stocks.example.com {
    reverse_proxy 127.0.0.1:6060
}
```

### 小服务器资源

`docker-compose.yml` 内置了内存上限，避免挤占同机其它服务：

- MySQL `384m`（InnoDB buffer pool 64M）
- Redis `96m`
- Kafka `640m`（JVM 256–384m）
- Elasticsearch `640m`（JVM 256m，关闭 ML）
- stocks-web `640m`（JVM 320m）
- tagger `192m`

建议至少 4GB 内存；3GB 左右也能跑，但启动后请用 `docker stats --no-stream` 观察和现有服务的总占用。若服务器更小，优先考虑不要把 Kafka/ES 与应用同机部署，或改用外部托管中间件。

## 4. 启用自动部署

1. GitHub 仓库 → Settings → Environments → New environment → 名称 `production`。
2. 在 `production` 环境添加 Secrets：

| Secret | 示例 | 说明 |
|---|---|---|
| `DEPLOY_HOST` | `203.0.113.10` | 服务器 IP/域名 |
| `DEPLOY_USER` | `deploy` | SSH 用户；需在 docker 组 |
| `DEPLOY_PATH` | `/opt/stocks-precision` | 服务器上的仓库路径，必须在 `main` 分支 |
| `DEPLOY_SSH_KEY` | 完整私钥文本 | 专门给 Actions 的无口令部署 key |
| `DEPLOY_PORT` | 可选，默认 22 | SSH 端口 |

3. Settings → Secrets and variables → Actions → Variables，新增：

```text
DEPLOY_ENABLED = true
```

4. 推送一次 `main`。手工 `workflow_dispatch` 不会部署，只有 `push main` 才会。
5. 部署 job 在服务器执行：

```bash
export DOCKER_BUILDKIT=1
git fetch origin main
git checkout main
git pull --ff-only origin main
docker compose build stocks-web
docker compose build news-tagger
docker compose build elasticsearch
docker compose up -d --no-build
docker compose exec -T stocks-web curl -fsS http://localhost:6060/actuator/health
```

三个构建全部成功后才执行 `docker compose up`，任一构建失败都不会替换线上容器。`docker compose ps` 和健康检查结果会体现在 Actions 日志；最多等待 5 分钟，超时 job 失败。

生成部署密钥：

```bash
ssh-keygen -t ed25519 -C "stocks-precision-deploy" -f ~/.ssh/stocks_precision_deploy -N ""
# 公钥放到服务器 ~/.ssh/authorized_keys
# 私钥全文放进 GitHub 的 DEPLOY_SSH_KEY
```

建议给这个 key 加 `from=`/限制命令（如果环境支持），并为 `production` environment 打开 Required reviewers。

## 5. 回滚

- 首选：在 main 上 `git revert` 有问题的提交并推送，让工作流重新构建/部署。
- GHCR 保留旧 `<full sha>` 镜像，可作为额外审计/手动回滚材料；当前自动 CD 使用服务器 Git 源码构建，因此自动回滚以 revert 提交为准。
- 服务器上的 `.env`、数据卷不随代码回滚；MySQL/ES 数据在 `mysql-data` / `es-data` 卷中。

## 6. 安全提示（重要）

- 旧的 Gitee 历史里曾提交过 `stocks-web/src/main/resources/.env`，其中包含 `BAIDU_TRANSLATE_APPID`、`BAIDU_TRANSLATE_SECURITYKEY`、`DINGDING_TOKEN`、`DINGDING_SECRET` 等；另外原 `DingTalkGroupMessageUtil` 源码里还硬编码过钉钉机器人 token/secret。GitHub 仓库使用干净历史、没有推送旧 `master`；**这些旧凭据必须全部轮换**（钉钉机器人建议重建，百度翻译重新生成 securityKey）。
- 仓库里不再保留采集同步接口的默认 `gtoken`；没有配置 `COLLECT_SYNC_GTOKEN` 时该接口默认拒绝请求。`.env` 被 git、Docker 和 Maven 资源排除，jar 里不会带本地凭据。
- 不要在 Actions 日志、issue 或聊天里贴 `.env`；GitHub Actions secret 会自动脱敏，但手工 `echo` 整份环境变量仍然危险。
- 服务器上 MySQL/Redis/Kafka/ES 只绑定 `127.0.0.1`；不要在安全组里放行 3306/6379/9092/9200。应用默认也只绑定 `127.0.0.1`；如需公网直连，必须设置 `NEWS_ADMIN_TOKEN` 并配置防火墙/反向代理。
