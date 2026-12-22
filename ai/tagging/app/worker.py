"""news.clean -> LLM 打标 -> news.tagged 的 Python 消费者。

设计要点：
- 只写 Kafka，不直接写 MySQL/ES；Java 侧仍是数据库和检索的唯一写入方。
- LLM 返回先经 JSON Schema 校验，失败重试；最终失败降级为确定性规则并标记模型版本。
- Redis 缓存 LLM 结果（内容指纹 + prompt 版本 + 模型），未配置 Redis 时退化为进程内缓存。
- 手动提交 offset；先 produce 成功再 commit，异常时 seek 回原 offset，保证至少一次。
"""
from __future__ import annotations

import hashlib
import json
import logging
import os
import signal
import time
from dataclasses import dataclass
from typing import Any

import redis
import requests
from confluent_kafka import Consumer, KafkaError, KafkaException, Producer, TopicPartition

from .tagging import (
    PROMPT_VERSION,
    build_messages,
    fallback_tag,
    normalize_tagging_result,
    parse_llm_json,
)

logging.basicConfig(
    level=os.getenv("LOG_LEVEL", "INFO").upper(),
    format="%(asctime)s %(levelname)s %(name)s %(message)s",
)
logger = logging.getLogger("news-tagger")


@dataclass
class LlmConfig:
    endpoint: str
    api_key: str
    model: str
    timeout_seconds: float = 20.0
    max_retries: int = 2
    json_mode: bool = True

    @property
    def enabled(self) -> bool:
        return bool(self.endpoint and self.api_key and self.model)

    @classmethod
    def from_env(cls) -> "LlmConfig":
        base_url = os.getenv("LLM_BASE_URL", "").strip()
        endpoint = base_url.rstrip("/")
        if endpoint and not endpoint.endswith("/chat/completions"):
            endpoint += "/chat/completions"
        return cls(
            endpoint=endpoint,
            api_key=os.getenv("LLM_API_KEY", "").strip(),
            model=os.getenv("LLM_MODEL", "").strip(),
            timeout_seconds=float(os.getenv("LLM_TIMEOUT_SECONDS", "20")),
            max_retries=int(os.getenv("LLM_MAX_RETRIES", "2")),
            json_mode=os.getenv("LLM_JSON_MODE", "true").lower() != "false",
        )


class TagCache:
    """Redis 优先、内存兜底的 LLM 缓存。"""

    def __init__(self, redis_url: str, ttl_seconds: int = 7 * 24 * 3600):
        self.ttl_seconds = ttl_seconds
        self.client: redis.Redis | None = None
        self.memory: dict[str, tuple[float, dict[str, Any]]] = {}
        if redis_url:
            try:
                client = redis.Redis.from_url(
                    redis_url, decode_responses=True, socket_connect_timeout=2, socket_timeout=2
                )
                client.ping()
                self.client = client
                logger.info("Redis 缓存已连接")
            except Exception as exc:  # redis 是旁路，不可用不能阻断打标
                logger.warning("Redis 不可用，使用进程内缓存: %s", exc)

    def key(self, article: dict[str, Any], model: str) -> str:
        raw = "|".join([
            PROMPT_VERSION,
            model,
            str(article.get("contentHash") or ""),
            str(article.get("titleZh") or ""),
            str(article.get("title") or ""),
        ])
        return "news:tagger:" + hashlib.sha256(raw.encode("utf-8")).hexdigest()

    def get(self, key: str) -> dict[str, Any] | None:
        if self.client is not None:
            try:
                value = self.client.get(key)
                if value:
                    return json.loads(value)
            except Exception as exc:
                logger.warning("读取 Redis 缓存失败: %s", exc)
        item = self.memory.get(key)
        if item and item[0] > time.time():
            return item[1]
        if item:
            self.memory.pop(key, None)
        return None

    def set(self, key: str, value: dict[str, Any]) -> None:
        if self.client is not None:
            try:
                self.client.setex(key, self.ttl_seconds, json.dumps(value, ensure_ascii=False))
                return
            except Exception as exc:
                logger.warning("写入 Redis 缓存失败: %s", exc)
        if len(self.memory) > 4096:
            self.memory.clear()
        self.memory[key] = (time.time() + self.ttl_seconds, value)


def call_llm(article: dict[str, Any], config: LlmConfig) -> tuple[dict[str, Any], str]:
    """调用 OpenAI-compatible chat/completions，返回（打标结果, 模型版本）。"""
    payload: dict[str, Any] = {
        "model": config.model,
        "messages": build_messages(article),
        "temperature": 0,
        "max_tokens": 400,
    }
    if config.json_mode:
        payload["response_format"] = {"type": "json_object"}
    headers = {
        "Authorization": f"Bearer {config.api_key}",
        "Content-Type": "application/json",
    }
    last_error: Exception | None = None
    for attempt in range(config.max_retries + 1):
        try:
            response = requests.post(
                config.endpoint, headers=headers, json=payload, timeout=config.timeout_seconds
            )
            response.raise_for_status()
            body = response.json()
            content = body["choices"][0]["message"]["content"]
            result = normalize_tagging_result(parse_llm_json(content))
            return result, config.model
        except Exception as exc:
            last_error = exc
            logger.warning("LLM 打标失败 attempt=%s/%s: %s", attempt + 1, config.max_retries + 1, exc)
            if attempt < config.max_retries:
                time.sleep(min(2 ** attempt, 5))
    raise RuntimeError(f"LLM 打标重试后仍失败: {last_error}") from last_error


class NewsTaggerWorker:
    def __init__(self) -> None:
        self.bootstrap = os.getenv("KAFKA_BOOTSTRAP_SERVERS", "127.0.0.1:9092")
        self.clean_topic = os.getenv("KAFKA_CLEAN_TOPIC", "news.clean")
        self.tagged_topic = os.getenv("KAFKA_TAGGED_TOPIC", "news.tagged")
        self.dlq_topic = os.getenv("KAFKA_DLQ_TOPIC", "news.dlq")
        self.group_id = os.getenv("KAFKA_GROUP", "news-tagger")
        self.llm_config = LlmConfig.from_env()
        self.cache = TagCache(os.getenv("REDIS_URL", "").strip())
        self.running = True

        self.consumer = Consumer({
            "bootstrap.servers": self.bootstrap,
            "group.id": self.group_id,
            "auto.offset.reset": "earliest",
            "enable.auto.commit": False,
            "max.poll.interval.ms": 300_000,
        })
        self.producer = Producer({
            "bootstrap.servers": self.bootstrap,
            "enable.idempotence": True,
            "acks": "all",
            "linger.ms": 5,
            "compression.type": "lz4",
            "client.id": "news-tagger",
        })

    def stop(self, *_args: Any) -> None:
        self.running = False

    def produce(self, topic: str, key: str, payload: dict[str, Any]) -> None:
        errors: list[KafkaError] = []

        def delivery_report(err: KafkaError | None, _msg: Any) -> None:
            if err is not None:
                errors.append(err)

        self.producer.produce(
            topic,
            key=key.encode("utf-8"),
            value=json.dumps(payload, ensure_ascii=False).encode("utf-8"),
            callback=delivery_report,
        )
        remaining = self.producer.flush(10)
        if errors:
            raise KafkaException(errors[0])
        if remaining > 0:
            raise RuntimeError(f"Kafka flush 超时 topic={topic}")

    def tag(self, article: dict[str, Any]) -> tuple[dict[str, Any], bool]:
        """返回（标签, 是否来自 LLM）。LLM 不可用时降级，不阻断主链路。"""
        if self.llm_config.enabled:
            cache_key = self.cache.key(article, self.llm_config.model)
            cached = self.cache.get(cache_key)
            if cached is not None:
                return cached, True
            try:
                result, model = call_llm(article, self.llm_config)
                result = {**result, "llmModel": model}
                self.cache.set(cache_key, result)
                return result, True
            except Exception as exc:
                logger.error("LLM 调用失败，降级为规则打标: %s", exc)
        result = fallback_tag(article)
        return {**result, "llmModel": "rule-fallback-v1"}, False

    def process(self, raw: bytes) -> tuple[dict[str, Any], bool]:
        article = json.loads(raw.decode("utf-8"))
        if not isinstance(article, dict):
            raise ValueError("消息必须是 JSON 对象")
        if not str(article.get("articleId") or "").strip():
            raise ValueError("articleId 不能为空")
        if not str(article.get("title") or "").strip():
            raise ValueError("title 不能为空")
        tags, used_llm = self.tag(article)
        tagged = {
            **article,
            **tags,
            "taggedAtMillis": int(time.time() * 1000),
        }
        self.produce(self.tagged_topic, str(article["articleId"]), tagged)
        return tagged, used_llm

    def dead_letter(self, msg: Any, error: Exception) -> None:
        original: Any
        try:
            original = json.loads(msg.value().decode("utf-8"))
        except Exception:
            original = msg.value().decode("utf-8", errors="replace")
        self.produce(self.dlq_topic, str(msg.key() or ""), {
            "sourceTopic": msg.topic(),
            "error": f"{type(error).__name__}: {error}",
            "failedAtMillis": int(time.time() * 1000),
            "original": original,
        })

    def run(self) -> None:
        signal.signal(signal.SIGINT, self.stop)
        signal.signal(signal.SIGTERM, self.stop)
        self.consumer.subscribe([self.clean_topic])
        logger.info(
            "tagger 启动 bootstrap=%s clean=%s tagged=%s llm=%s model=%s",
            self.bootstrap, self.clean_topic, self.tagged_topic,
            self.llm_config.enabled, self.llm_config.model or "rule-fallback-v1",
        )
        try:
            while self.running:
                msg = self.consumer.poll(1.0)
                if msg is None:
                    continue
                if msg.error():
                    if msg.error().code() == KafkaError._PARTITION_EOF:
                        continue
                    logger.warning("Kafka consumer error: %s", msg.error())
                    continue
                try:
                    _, used_llm = self.process(msg.value())
                    self.consumer.commit(message=msg, asynchronous=False)
                    logger.info(
                        "打标完成 articleId=%s llm=%s offset=%s",
                        msg.key().decode("utf-8", errors="replace") if isinstance(msg.key(), bytes) else msg.key(),
                        used_llm, msg.offset(),
                    )
                except (json.JSONDecodeError, UnicodeDecodeError, ValueError, KeyError) as exc:
                    logger.error("消息无法处理，写入 DLQ: %s", exc)
                    try:
                        self.dead_letter(msg, exc)
                        self.consumer.commit(message=msg, asynchronous=False)
                    except Exception as produce_exc:
                        logger.exception("写 DLQ 失败，回退 offset: %s", produce_exc)
                        self.consumer.seek(TopicPartition(msg.topic(), msg.partition(), msg.offset()))
                        time.sleep(1)
                except Exception as exc:
                    logger.exception("消费异常，回退 offset 重试: %s", exc)
                    self.consumer.seek(TopicPartition(msg.topic(), msg.partition(), msg.offset()))
                    time.sleep(1)
        finally:
            self.consumer.close()
            self.producer.flush(5)


def main() -> None:
    NewsTaggerWorker().run()


if __name__ == "__main__":
    main()
