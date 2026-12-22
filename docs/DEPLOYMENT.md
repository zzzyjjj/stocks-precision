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
| `deploy` | SSH 到服务器更新代码、登录 GHCR、拉取镜像、Compose 启动、等待健康检查 |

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

GHCR 包默认是 **Private**，但部署不需要你手工维护 registry token：

- `deploy` job 有 `packages: read` 权限，使用本次 Actions 的短期 `GITHUB_TOKEN`。
- 在服务器上执行 `docker login ghcr.io -u <actor> --password-stdin`，拉取与本次 `GITHUB_SHA` 精确对应的 `sha-*` 镜像。
- 部署命令使用 `docker compose pull` + `docker compose up -d --no-build`，不在服务器上做 Maven/pip 构建。
- job 结束前 `docker logout ghcr.io`，凭据不会持久化在服务器。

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
- 服务器可访问 `ghcr.io:443`（拉取应用镜像）和 Docker Hub 或镜像源（MySQL/Redis/Kafka 基础镜像）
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
- `LLM_BASE_URL`/`LLM_API_KEY`/`LLM_MODEL`：不填会走 `rule-fallback-v1`
- `NEWS_NOTIFY_ENABLED`：公网演示建议先设 `false`，确认钉钉凭据已轮换后再打开
- `NEWS_ADMIN_TOKEN`：生产必须设置，保护 `/api/admin/**`
- `COLLECT_SYNC_GTOKEN`：`/rgbj-server/collect/sync/**` 鉴权；不设置则接口关闭
- `WEB_BIND`：默认 `127.0.0.1`，公网直接访问 IP:6060 才设为 `0.0.0.0`；推荐始终保持回环并用反向代理
- 不要提交 `.env`

可直接用 SSH 隧道访问看板，无需暴露 6060：

```bash
ssh -L 6060:127.0.0.1:6060 ubuntu@your-server
# 浏览器打开 http://127.0.0.1:6060/dashboard.html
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
git fetch origin main
git checkout main
git pull --ff-only origin main
export WEB_IMAGE="ghcr.io/<owner>/stocks-precision-web:sha-<commit>"
export TAGGER_IMAGE="ghcr.io/<owner>/stocks-precision-tagger:sha-<commit>"
export ES_IMAGE="ghcr.io/<owner>/stocks-precision-es:sha-<commit>"
printenv GHCR_TOKEN | docker login ghcr.io -u <actor> --password-stdin
docker compose pull
docker compose up -d --no-build
docker compose exec -T stocks-web curl -fsS http://localhost:6060/actuator/health
```

`docker compose ps` 和健康检查结果会体现在 Actions 日志；失败时 job 失败，不会用半成品替换线上服务。部署成功后会 `docker logout`。

生成部署密钥：

```bash
ssh-keygen -t ed25519 -C "stocks-precision-deploy" -f ~/.ssh/stocks_precision_deploy -N ""
# 公钥放到服务器 ~/.ssh/authorized_keys
# 私钥全文放进 GitHub 的 DEPLOY_SSH_KEY
```

建议给这个 key 加 `from=`/限制命令（如果环境支持），并为 `production` environment 打开 Required reviewers。

## 5. 回滚

- 首选：在 main 上 `git revert` 有问题的提交并推送，让工作流重新构建/部署。
- GHCR 保留旧 `<full sha>` 镜像；需要快速镜像回滚时，把服务器临时环境变量里的三个镜像 tag 指向旧 SHA，再执行 `docker compose pull && docker compose up -d --no-build`。
- 服务器上的 `.env`、数据卷不随代码回滚；MySQL/ES 数据在 `mysql-data` / `es-data` 卷中。

## 6. 安全提示（重要）

- 旧的 Gitee 历史里曾提交过 `stocks-web/src/main/resources/.env`，其中包含 `BAIDU_TRANSLATE_APPID`、`BAIDU_TRANSLATE_SECURITYKEY`、`DINGDING_TOKEN`、`DINGDING_SECRET` 等；另外原 `DingTalkGroupMessageUtil` 源码里还硬编码过钉钉机器人 token/secret。GitHub 仓库使用干净历史、没有推送旧 `master`；**这些旧凭据必须全部轮换**（钉钉机器人建议重建，百度翻译重新生成 securityKey）。
- 仓库里不再保留采集同步接口的默认 `gtoken`；没有配置 `COLLECT_SYNC_GTOKEN` 时该接口默认拒绝请求。`.env` 被 git、Docker 和 Maven 资源排除，jar 里不会带本地凭据。
- 不要在 Actions 日志、issue 或聊天里贴 `.env`；GitHub Actions secret 会自动脱敏，但手工 `echo` 整份环境变量仍然危险。
- 服务器上 MySQL/Redis/Kafka/ES 只绑定 `127.0.0.1`；不要在安全组里放行 3306/6379/9092/9200。应用默认也只绑定 `127.0.0.1`；如需公网直连，必须设置 `NEWS_ADMIN_TOKEN` 并配置防火墙/反向代理。
