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
| `deploy` | SSH 到服务器更新代码、重建 Compose、等待健康检查 |

## 2. GitHub Container Registry

推送 main 后会生成：

```text
ghcr.io/zzzyjjj/stocks-precision-web:latest
ghcr.io/zzzyjjj/stocks-precision-web:sha-<commit>
ghcr.io/zzzyjjj/stocks-precision-tagger:latest
ghcr.io/zzzyjjj/stocks-precision-tagger:sha-<commit>
ghcr.io/zzzyjjj/stocks-precision-es:latest
ghcr.io/zzzyjjj/stocks-precision-es:sha-<commit>
```

GHCR 包默认是 **Private**。如果要让别人直接 `docker pull`：

1. 打开 GitHub → 个人主页 → Packages。
2. 进入对应 package → Package settings → Change visibility → Public。
3. 确认不再依赖私有 registry 凭证。

当前 SSH 部署 job 不使用 GHCR 镜像，而是在服务器上 `git pull` 后 `docker compose up -d --build`，所以即使 package 保持私有，部署也可用。

若要在服务器直接使用 GHCR 镜像，可把服务器根目录 `.env` 里的变量设为：

```dotenv
WEB_IMAGE=ghcr.io/zzzyjjj/stocks-precision-web:latest
TAGGER_IMAGE=ghcr.io/zzzyjjj/stocks-precision-tagger:latest
ES_IMAGE=ghcr.io/zzzyjjj/stocks-precision-es:latest
```

然后 `docker compose pull && docker compose up -d --no-build`。私有包需要先在服务器执行 `docker login ghcr.io`。

## 3. 服务器一次性准备

需要：

- Linux 服务器，已安装 Docker Engine 与 Docker Compose v2
- Git
- 一个专用部署用户（不建议 root）
- 对外只有 22（SSH）和反向代理的 80/443；MySQL/Redis/Kafka/ES 已只绑定 `127.0.0.1`

```bash
# 以部署用户执行
sudo mkdir -p /opt/stocks-precision
sudo chown "$USER":"$USER" /opt/stocks-precision
git clone https://github.com/zzzyjjj/stocks-precision.git /opt/stocks-precision
cd /opt/stocks-precision
cp .env.example .env
chmod 600 .env
vi .env
docker compose up -d --build
docker compose ps
```

`.env` 至少需要检查：

- `MYSQL_ROOT_PASSWORD`：生产改成强密码
- `BAIDU_TRANSLATE_*`、`DINGDING_*`：翻译与通知（可留空；留空则自动跳过/降级）
- `LLM_BASE_URL`/`LLM_API_KEY`/`LLM_MODEL`：不填会走 `rule-fallback-v1`
- `NEWS_ADMIN_TOKEN`：生产强烈建议设置
- `COLLECT_SYNC_GTOKEN`：`/rgbj-server/collect/sync/**` 鉴权；不设置则接口关闭
- 不要提交 `.env`

让看板可通过域名访问，推荐用 Caddy/Nginx 反向代理本机 `127.0.0.1:6060`：

```text
stocks.example.com {
    reverse_proxy 127.0.0.1:6060
}
```

或临时用 SSH 隧道：

```bash
ssh -L 6060:127.0.0.1:6060 deploy@your-server
# 浏览器打开 http://127.0.0.1:6060/dashboard.html
```

## 4. 启用自动部署

1. GitHub 仓库 → Settings → Environments → New environment → 名称 `production`。
2. 在 `production` 环境添加 Secrets：

| Secret | 示例 | 说明 |
|---|---|---|
| `DEPLOY_HOST` | `203.0.113.10` | 服务器 IP/域名 |
| `DEPLOY_USER` | `deploy` | SSH 用户 |
| `DEPLOY_PATH` | `/opt/stocks-precision` | 服务器上的仓库路径，必须已经在 `main` 分支 |
| `DEPLOY_SSH_KEY` | 完整私钥文本 | 只授权部署用户的 key，不要带口令 |
| `DEPLOY_PORT` | 可选，默认 22 | SSH 端口 |

3. Settings → Secrets and variables → Actions → Variables，新增：

```text
DEPLOY_ENABLED = true
```

4. 推送一次 `main` 或点 Actions → ci-cd → Run workflow 验证（手工触发不会部署，push 才会）。
5. 部署 job 在服务器执行：

```bash
git fetch origin main
git checkout main
git pull --ff-only origin main
docker compose up -d --build
docker compose exec -T stocks-web curl -fsS http://localhost:6060/actuator/health
```

`docker compose ps` 的健康状态会展示在 Actions 日志；失败时 job 失败。

生成部署密钥：

```bash
ssh-keygen -t ed25519 -C "stocks-precision-deploy" -f ~/.ssh/stocks_deploy -N ""
# 公钥放到服务器 deploy 用户的 ~/.ssh/authorized_keys
# 私钥全文放进 GitHub 的 DEPLOY_SSH_KEY
```

建议给这个 key 加 `from=`/限制命令（如果环境支持），并为 `production` environment 打开 Required reviewers。

## 5. 回滚

- 首选：在 main 上 `git revert` 有问题的提交并推送，让工作流重新构建/部署。
- GHCR 保留旧 `sha-*` 镜像，可作为快速镜像回滚来源。
- 服务器上的 `.env`、数据卷不随代码回滚；MySQL/ES 数据在 `mysql-data` / `es-data` 卷中。

## 6. 安全提示（重要）

- 旧的 Gitee 历史里曾提交过 `stocks-web/src/main/resources/.env`，其中包含 `BAIDU_TRANSLATE_APPID`、`BAIDU_TRANSLATE_SECURITYKEY`、`DINGDING_TOKEN`、`DINGDING_SECRET` 等；另外原 `DingTalkGroupMessageUtil` 源码里还硬编码过钉钉机器人 token/secret。**GitHub 仓库使用干净的单提交 main 历史，没有推送旧 master；这些旧凭据必须全部轮换**（钉钉机器人建议直接重建，百度翻译重新生成 securityKey）。
- 仓库里不再保留采集同步接口的默认 `gtoken`；没有配置 `COLLECT_SYNC_GTOKEN` 时该接口默认拒绝请求。`application.yml` 和 Maven 资源现在都排除了 `.env`，生产依赖环境变量，jar 里不会带本地凭据。
- `.env`、`.env.example` 之外的本地凭据文件、`target/`、`.tools/`、`.venv/`、`.tmp/` 均被 `.gitignore`/`.dockerignore` 排除。
- 不要在 Actions 日志或 issue 里贴 `.env`；GitHub Actions secret 会自动脱敏，但手工 `echo` 整份环境变量仍然危险。
- 服务器上 MySQL/Redis/Kafka/ES 目前只绑定 `127.0.0.1`；不要让 3306/6379/9092/9200 暴露到公网。应用默认也只绑定 `127.0.0.1`，公网访问请走反向代理。
