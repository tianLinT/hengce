#!/usr/bin/env python3
"""Compare a conservative LightGBM regressor with Ridge on identical walk-forward windows."""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import os
import warnings
from datetime import date, datetime
from pathlib import Path
from typing import List, Optional, Sequence, Tuple

import numpy as np

import train_ridge_challenger as ridge

try:
    from lightgbm import LGBMRegressor
except ImportError as exc:
    raise SystemExit(
        "缺少 lightgbm，请先执行：pip install -r tools/quant-ml/requirements.txt"
    ) from exc


SCHEMA_VERSION = "hengce.quant.ml-comparison.v1"


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="衡策量化 Ridge/LightGBM 同口径对照")
    parser.add_argument("--host", default=os.getenv("QUANT_DB_HOST", "127.0.0.1"))
    parser.add_argument("--port", type=int, default=int(os.getenv("QUANT_DB_PORT", "3306")))
    parser.add_argument("--database", default=os.getenv("QUANT_DB_NAME", "smart_admin_v3"))
    parser.add_argument("--user", default=os.getenv("QUANT_DB_USER", "root"))
    parser.add_argument("--password", default=os.getenv("QUANT_DB_PASSWORD"))
    parser.add_argument("--start-date")
    parser.add_argument("--end-date")
    parser.add_argument("--output", default="artifacts/quant-ml")
    parser.add_argument("--alpha", type=float, default=10.0)
    parser.add_argument("--train-days", type=int, default=504)
    parser.add_argument("--embargo-days", type=int, default=20)
    parser.add_argument("--validation-days", type=int, default=63)
    parser.add_argument("--step-days", type=int, default=21)
    parser.add_argument("--min-cross-section", type=int, default=30)
    parser.add_argument("--min-industries", type=int, default=20)
    parser.add_argument("--recent-window-count", type=int, default=3)
    parser.add_argument("--n-estimators", type=int, default=120)
    parser.add_argument("--learning-rate", type=float, default=0.04)
    parser.add_argument("--num-leaves", type=int, default=31)
    parser.add_argument("--min-child-samples", type=int, default=200)
    parser.add_argument("--threads", type=int, default=max(1, min(4, os.cpu_count() or 1)))
    return parser.parse_args()


def new_lightgbm(args: argparse.Namespace) -> LGBMRegressor:
    return LGBMRegressor(
        objective="regression_l2",
        n_estimators=args.n_estimators,
        learning_rate=args.learning_rate,
        num_leaves=args.num_leaves,
        max_depth=-1,
        min_child_samples=args.min_child_samples,
        subsample=0.8,
        subsample_freq=1,
        colsample_bytree=0.9,
        reg_alpha=0.2,
        reg_lambda=1.0,
        random_state=42,
        n_jobs=args.threads,
        deterministic=True,
        force_col_wise=True,
        verbosity=-1,
    )


def industry_preflight(connection) -> Tuple[int, int, int]:
    sql = """
        SELECT COUNT(*) AS total_count,
               SUM(CASE WHEN industry_name IS NOT NULL AND industry_name <> '' THEN 1 ELSE 0 END) AS covered_count,
               COUNT(DISTINCT NULLIF(industry_name, '')) AS industry_count
        FROM t_quant_security
        WHERE security_type = 'STOCK' AND listed_flag = 1 AND deleted_flag = 0
    """
    with connection.cursor() as cursor:
        cursor.execute(sql)
        row = cursor.fetchone()
    return int(row[0] or 0), int(row[1] or 0), int(row[2] or 0)


def window_passed(metrics: dict, validation_days: int) -> bool:
    return (
        metrics["effective_days"] >= max(10, validation_days // 3)
        and metrics["rank_ic"] > 0
        and metrics["top_decile_return"] > 0
    )


def walk_forward_compare(samples: ridge.PackedSamples, args: argparse.Namespace):
    dates = np.unique(samples.trade_dates)
    cursor = args.train_days + args.embargo_days
    expected = max(0, (len(dates) - cursor - args.validation_days) // args.step_days + 1)
    windows = []
    ridge_predictions: List[np.ndarray] = []
    lightgbm_predictions: List[np.ndarray] = []
    oos_labels: List[np.ndarray] = []
    lightgbm_importance = np.zeros(len(ridge.FEATURE_NAMES), dtype=float)
    fitted_windows = 0

    while cursor + args.validation_days <= len(dates):
        train_dates = dates[cursor - args.embargo_days - args.train_days : cursor - args.embargo_days]
        validation_dates = dates[cursor : cursor + args.validation_days]
        train_start = int(np.searchsorted(samples.trade_dates, train_dates[0], side="left"))
        train_end = int(np.searchsorted(samples.trade_dates, train_dates[-1], side="right"))
        valid_start = int(np.searchsorted(samples.trade_dates, validation_dates[0], side="left"))
        valid_end = int(np.searchsorted(samples.trade_dates, validation_dates[-1], side="right"))
        window_number = len(windows) + 1
        boundary = {
            "training_start": ridge.date_text(train_dates[0]),
            "training_end": ridge.date_text(train_dates[-1]),
            "validation_start": ridge.date_text(validation_dates[0]),
            "validation_end": ridge.date_text(validation_dates[-1]),
        }
        if train_end - train_start < 1000 or valid_end - valid_start < 100:
            windows.append({**boundary, "passed": False, "failure_reason": "样本不足"})
            cursor += args.step_days
            continue

        x_train = samples.features[train_start:train_end]
        y_train = samples.labels[train_start:train_end]
        x_valid = samples.features[valid_start:valid_end]
        y_valid = samples.labels[valid_start:valid_end]
        valid_dates = samples.trade_dates[valid_start:valid_end]

        ridge_model = ridge.ridge_fit(x_train, y_train, args.alpha)
        ridge_prediction = ridge.ridge_predict(ridge_model, x_valid)
        lightgbm_model = new_lightgbm(args)
        lightgbm_model.fit(x_train, y_train)
        with warnings.catch_warnings():
            warnings.filterwarnings(
                "ignore",
                message="X does not have valid feature names",
                category=UserWarning,
            )
            lightgbm_prediction = lightgbm_model.predict(x_valid)

        ridge_metrics = ridge.evaluate_predictions(
            valid_dates, ridge_prediction, y_valid, args.min_cross_section
        )
        lightgbm_metrics = ridge.evaluate_predictions(
            valid_dates, lightgbm_prediction, y_valid, args.min_cross_section
        )
        ridge_metrics["passed"] = window_passed(ridge_metrics, args.validation_days)
        lightgbm_metrics["passed"] = window_passed(lightgbm_metrics, args.validation_days)
        windows.append(
            {
                **boundary,
                "passed": lightgbm_metrics["passed"],
                "ridge": ridge_metrics,
                "lightgbm": lightgbm_metrics,
                "delta": {
                    "rank_ic": lightgbm_metrics["rank_ic"] - ridge_metrics["rank_ic"],
                    "top_decile_return": (
                        lightgbm_metrics["top_decile_return"] - ridge_metrics["top_decile_return"]
                    ),
                    "directional_accuracy": (
                        lightgbm_metrics["directional_accuracy"]
                        - ridge_metrics["directional_accuracy"]
                    ),
                },
            }
        )
        ridge_predictions.append(ridge_prediction)
        lightgbm_predictions.append(lightgbm_prediction)
        oos_labels.append(y_valid)
        lightgbm_importance += lightgbm_model.feature_importances_
        fitted_windows += 1
        print(
            f"对照窗口 {window_number}/{expected}："
            f"Ridge IC={ridge_metrics['rank_ic']:.6f}，"
            f"LightGBM IC={lightgbm_metrics['rank_ic']:.6f}，"
            f"差值={lightgbm_metrics['rank_ic'] - ridge_metrics['rank_ic']:.6f}",
            flush=True,
        )
        cursor += args.step_days

    if not windows or not fitted_windows:
        raise SystemExit("有效交易日或样本不足，无法形成对照窗口。")
    return (
        windows,
        np.concatenate(ridge_predictions),
        np.concatenate(lightgbm_predictions),
        np.concatenate(oos_labels),
        lightgbm_importance / fitted_windows,
    )


def aggregate(windows: Sequence[dict], model_name: str, recent_count: int) -> dict:
    complete = [item for item in windows if model_name in item]
    metrics = [item[model_name] for item in complete]
    recent = metrics[-max(1, recent_count) :]
    return {
        "complete_window_count": len(metrics),
        "passed_window_count": sum(1 for item in metrics if item["passed"]),
        "recent_window_count": len(recent),
        "recent_passed_window_count": sum(1 for item in recent if item["passed"]),
        "rank_ic": float(np.mean([item["rank_ic"] for item in metrics])),
        "top_decile_return": float(np.mean([item["top_decile_return"] for item in metrics])),
        "directional_accuracy": float(
            np.mean([item["directional_accuracy"] for item in metrics])
        ),
    }


def build_report(
    samples: ridge.PackedSamples,
    windows: Sequence[dict],
    ridge_predictions: np.ndarray,
    lightgbm_predictions: np.ndarray,
    labels: np.ndarray,
    importance: np.ndarray,
    args: argparse.Namespace,
) -> dict:
    ridge_summary = aggregate(windows, "ridge", args.recent_window_count)
    lightgbm_summary = aggregate(windows, "lightgbm", args.recent_window_count)
    delta_rank_ic = lightgbm_summary["rank_ic"] - ridge_summary["rank_ic"]
    delta_top = lightgbm_summary["top_decile_return"] - ridge_summary["top_decile_return"]
    beats_ridge = (
        delta_rank_ic > 0
        and delta_top > 0
        and lightgbm_summary["passed_window_count"] >= ridge_summary["passed_window_count"]
        and lightgbm_summary["recent_passed_window_count"]
        >= ridge_summary["recent_passed_window_count"]
    )
    historical_rate = samples.historical_industry_sample_count / len(samples.trade_dates)
    payload = {
        "schema_version": SCHEMA_VERSION,
        "report_version": "ridge_lightgbm_" + datetime.now().strftime("%Y%m%d_%H%M%S"),
        "created_at": datetime.now().astimezone().isoformat(timespec="seconds"),
        "comparison_scope": "IDENTICAL_FEATURES_LABELS_AND_WALK_FORWARD_WINDOWS",
        "training": {
            "start_date": str(date.fromordinal(int(samples.trade_dates[0]))),
            "end_date": str(date.fromordinal(int(samples.trade_dates[-1]))),
            "sample_count": len(samples.trade_dates),
            "industry_count": samples.industry_count,
            "industry_membership_scope": "EFFECTIVE_HISTORY_WITH_CURRENT_MASTER_FALLBACK",
            "historical_industry_coverage_rate": historical_rate,
            "industry_classifications": samples.industry_classifications,
        },
        "parameters": {
            "ridge": {"alpha": args.alpha},
            "lightgbm": {
                "objective": "regression_l2",
                "n_estimators": args.n_estimators,
                "learning_rate": args.learning_rate,
                "num_leaves": args.num_leaves,
                "min_child_samples": args.min_child_samples,
                "subsample": 0.8,
                "colsample_bytree": 0.9,
                "reg_alpha": 0.2,
                "reg_lambda": 1.0,
                "random_state": 42,
            },
            "protocol": (
                f"{args.train_days}d_train_{args.embargo_days}d_embargo_"
                f"{args.validation_days}d_oos_{args.step_days}d_step"
            ),
        },
        "ridge": ridge_summary,
        "lightgbm": lightgbm_summary,
        "delta": {
            "rank_ic": delta_rank_ic,
            "top_decile_return": delta_top,
            "directional_accuracy": (
                lightgbm_summary["directional_accuracy"]
                - ridge_summary["directional_accuracy"]
            ),
        },
        "oos_prediction_correlation": float(
            np.corrcoef(ridge_predictions, lightgbm_predictions)[0, 1]
        ),
        "oos_label_count": len(labels),
        "lightgbm_feature_importance": [
            {"feature": feature, "split_importance": float(value)}
            for feature, value in zip(ridge.FEATURE_NAMES, importance)
        ],
        "windows": windows,
        "decision": {
            "beats_ridge_on_required_metrics": beats_ridge,
            "status": "CONTINUE_FORWARD_OBSERVATION" if beats_ridge else "KEEP_RIDGE_BASELINE",
            "note": "该报告只用于离线对照，不是可导入线上推理的模型制品。",
        },
    }
    canonical = json.dumps(payload, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    payload["report_sha256"] = hashlib.sha256(canonical.encode("utf-8")).hexdigest()
    return payload


def main() -> None:
    args = parse_args()
    start: Optional[date] = date.fromisoformat(args.start_date) if args.start_date else None
    end: Optional[date] = date.fromisoformat(args.end_date) if args.end_date else None
    print("开始构建 Ridge/LightGBM 共用的只读训练样本...", flush=True)
    with ridge.db_connection(args) as connection:
        total, covered, current_industries = industry_preflight(connection)
        coverage = covered / total if total else 0.0
        if coverage < 0.90 or current_industries < args.min_industries:
            raise SystemExit(
                f"行业预检未通过：当前覆盖{covered}/{total}（{coverage:.2%}），"
                f"行业{current_industries}类；至少需要90%覆盖和{args.min_industries}类，"
                "拒绝读取全量日K和运行LightGBM对照。"
            )
        samples = ridge.build_samples(connection, start, end)
    if samples.industry_count < args.min_industries:
        raise SystemExit(
            f"行业仅{samples.industry_count}类，低于最低{args.min_industries}类；"
            "当前标签不具备有效行业中性口径，拒绝运行LightGBM对照。"
        )
    result = walk_forward_compare(samples, args)
    report = build_report(samples, *result, args)
    output_dir = Path(args.output)
    output_dir.mkdir(parents=True, exist_ok=True)
    output_file = output_dir / f"{report['report_version']}.json"
    output_file.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"对照报告：{output_file.resolve()}")
    print(
        f"结论：{report['decision']['status']}；"
        f"RankIC差={report['delta']['rank_ic']:.6f}，"
        f"Top10%行业超额差={report['delta']['top_decile_return']:.6f}",
        flush=True,
    )


if __name__ == "__main__":
    main()
