"""人工标注集上的打标效果评估。

输入 JSONL 每行：
{"id": "...", "title": "...", "titleZh": "...", "stockCode": "...",
 "label": {"sentiment": "POSITIVE", "topics": ["EARNINGS"], "entities": [], "importance": 3},
 "prediction": {...}}   # 可选，--predict 指定时自动生成

用法：
  python ai/eval/evaluate.py --input ai/eval/labeled_sample.example.jsonl --predict fallback
  python ai/eval/evaluate.py --input labels-200.jsonl --predict llm --output eval-report.json

LLM 模式需要 LLM_BASE_URL / LLM_API_KEY / LLM_MODEL，且网络可用；失败会直接报错，避免悄悄评估降级结果。
"""
from __future__ import annotations

import argparse
import json
import math
import sys
from collections import Counter
from pathlib import Path
from typing import Any, Iterable

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tagging"))

from app.tagging import fallback_tag, normalize_tagging_result  # noqa: E402
from app.worker import LlmConfig, call_llm  # noqa: E402


def read_jsonl(path: Path) -> list[dict[str, Any]]:
    records = []
    with path.open("r", encoding="utf-8") as handle:
        for line_number, line in enumerate(handle, 1):
            line = line.strip()
            if not line:
                continue
            try:
                record = json.loads(line)
            except json.JSONDecodeError as exc:
                raise ValueError(f"{path}:{line_number} 不是合法 JSON: {exc}") from exc
            records.append(record)
    return records


def set_prf(tp: int, fp: int, fn: int) -> dict[str, float]:
    precision = tp / (tp + fp) if tp + fp else 0.0
    recall = tp / (tp + fn) if tp + fn else 0.0
    f1 = 2 * precision * recall / (precision + recall) if precision + recall else 0.0
    return {"precision": precision, "recall": recall, "f1": f1}


def macro_f1(y_true: list[str], y_pred: list[str]) -> float:
    labels = sorted(set(y_true) | set(y_pred))
    scores = []
    for label in labels:
        tp = sum(1 for t, p in zip(y_true, y_pred) if t == label and p == label)
        fp = sum(1 for t, p in zip(y_true, y_pred) if t != label and p == label)
        fn = sum(1 for t, p in zip(y_true, y_pred) if t == label and p != label)
        scores.append(set_prf(tp, fp, fn)["f1"])
    return sum(scores) / len(scores) if scores else 0.0


def wilson_interval(successes: int, total: int, z: float = 1.96) -> tuple[float, float]:
    """准确率的 Wilson 95% 置信区间，小样本（例如 200 条）下比直接报一个数诚实。"""
    if total == 0:
        return 0.0, 0.0
    p = successes / total
    denominator = 1 + z * z / total
    center = (p + z * z / (2 * total)) / denominator
    margin = z * math.sqrt(p * (1 - p) / total + z * z / (4 * total * total)) / denominator
    return max(0.0, center - margin), min(1.0, center + margin)


def evaluate(records: list[dict[str, Any]], predict: str) -> dict[str, Any]:
    if not records:
        raise ValueError("标注文件为空")
    y_true_sent, y_pred_sent = [], []
    topic_tp = topic_fp = topic_fn = 0
    topic_exact = 0
    entity_tp = entity_fp = entity_fn = 0
    importance_errors: list[int] = []
    summary_nonempty = 0
    llm_models: Counter[str] = Counter()

    for record in records:
        raw_prediction = record.get("prediction")
        if predict == "fallback":
            prediction = fallback_tag(record)
            prediction_model = "rule-fallback-v1"
        elif predict == "llm":
            config = LlmConfig.from_env()
            if not config.enabled:
                raise ValueError("--predict llm 需要配置 LLM_BASE_URL / LLM_API_KEY / LLM_MODEL")
            prediction, prediction_model = call_llm(record, config)
        else:
            prediction = raw_prediction
            prediction_model = raw_prediction.get("llmModel") if isinstance(raw_prediction, dict) else None
        if not isinstance(prediction, dict):
            raise ValueError(f"记录 {record.get('id')} 缺少 prediction")
        prediction = normalize_tagging_result(prediction)
        prediction_model = prediction_model or "unknown"
        label = record.get("label")
        if not isinstance(label, dict):
            raise ValueError(f"记录 {record.get('id')} 缺少 label")
        label = normalize_tagging_result({**label, "summary": label.get("summary") or "占位"})

        y_true_sent.append(label["sentiment"])
        y_pred_sent.append(prediction["sentiment"])
        true_topics, pred_topics = set(label["topics"]), set(prediction["topics"])
        topic_tp += len(true_topics & pred_topics)
        topic_fp += len(pred_topics - true_topics)
        topic_fn += len(true_topics - pred_topics)
        topic_exact += 1 if true_topics == pred_topics else 0
        true_entities, pred_entities = set(label["entities"]), set(prediction["entities"])
        entity_tp += len(true_entities & pred_entities)
        entity_fp += len(pred_entities - true_entities)
        entity_fn += len(true_entities - pred_entities)
        importance_errors.append(abs(int(label["importance"]) - int(prediction["importance"])))
        if prediction["summary"].strip():
            summary_nonempty += 1
        llm_models[str(prediction_model)] += 1

    total = len(records)
    accuracy = sum(1 for t, p in zip(y_true_sent, y_pred_sent) if t == p) / total
    low, high = wilson_interval(round(accuracy * total), total)
    return {
        "count": total,
        "sentiment": {
            "accuracy": round(accuracy, 4),
            "accuracy_95ci": [round(low, 4), round(high, 4)],
            "macro_f1": round(macro_f1(y_true_sent, y_pred_sent), 4),
        },
        "topics": {
            "micro": {k: round(v, 4) for k, v in set_prf(topic_tp, topic_fp, topic_fn).items()},
            "exact_match": round(topic_exact / total, 4),
        },
        "entities": {
            "micro": {k: round(v, 4) for k, v in set_prf(entity_tp, entity_fp, entity_fn).items()},
        },
        "importance": {
            "mae": round(sum(importance_errors) / total, 4),
        },
        "summary_nonempty": round(summary_nonempty / total, 4),
        "model_versions": dict(llm_models),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", required=True, type=Path)
    parser.add_argument("--predict", choices=["provided", "fallback", "llm"], default="provided")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()

    records = read_jsonl(args.input)
    report = evaluate(records, args.predict)
    text = json.dumps(report, ensure_ascii=False, indent=2)
    print(text)
    if args.output:
        args.output.write_text(text + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
