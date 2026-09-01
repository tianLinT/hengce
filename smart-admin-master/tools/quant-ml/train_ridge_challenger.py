#!/usr/bin/env python3
"""Train an explainable Ridge challenger model from the local quant database."""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import os
from collections import defaultdict
from dataclasses import dataclass
from datetime import date, datetime, timedelta
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Tuple

import numpy as np
import pymysql
from pymysql.cursors import SSCursor


SCHEMA_VERSION = "hengce.quant.ml-artifact.v1"
FEATURE_NAMES = [
    "close_ma20_gap",
    "close_ma60_gap",
    "ma20_ma60_gap",
    "return_20d",
    "rsi_14",
    "volume_ratio_5_20",
    "atr_14_pct",
    "drawdown_20d",
    "up_day_ratio_20",
    "volatility_20d",
    "log_amount_20d",
]


@dataclass
class Sample:
    trade_date: date
    industry: str
    features: np.ndarray
    future_return: float
    label: float = 0.0


@dataclass
class PackedSamples:
    trade_dates: np.ndarray
    features: np.ndarray
    labels: np.ndarray
    industry_count: int
    historical_industry_sample_count: int
    current_industry_fallback_sample_count: int
    industry_classifications: List[str]

    def sorted_by_date(self) -> "PackedSamples":
        order = np.argsort(self.trade_dates, kind="stable")
        return PackedSamples(
            self.trade_dates[order],
            self.features[order],
            self.labels[order],
            self.industry_count,
            self.historical_industry_sample_count,
            self.current_industry_fallback_sample_count,
            self.industry_classifications,
        )


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="衡策量化 Ridge 挑战者模型离线训练")
    parser.add_argument("--host", default=os.getenv("QUANT_DB_HOST", "127.0.0.1"))
    parser.add_argument("--port", type=int, default=int(os.getenv("QUANT_DB_PORT", "3306")))
    parser.add_argument("--database", default=os.getenv("QUANT_DB_NAME", "smart_admin_v3"))
    parser.add_argument("--user", default=os.getenv("QUANT_DB_USER", "root"))
    parser.add_argument("--password", default=os.getenv("QUANT_DB_PASSWORD"))
    parser.add_argument("--start-date", help="评分日起始日期 YYYY-MM-DD")
    parser.add_argument("--end-date", help="评分日截止日期 YYYY-MM-DD")
    parser.add_argument("--output", default="artifacts/quant-ml")
    parser.add_argument("--alpha", type=float, default=10.0)
    parser.add_argument("--train-days", type=int, default=504)
    parser.add_argument("--embargo-days", type=int, default=20)
    parser.add_argument("--validation-days", type=int, default=63)
    parser.add_argument("--step-days", type=int, default=21)
    parser.add_argument("--min-cross-section", type=int, default=30)
    parser.add_argument("--min-industries", type=int, default=20)
    parser.add_argument("--recent-window-count", type=int, default=3)
    return parser.parse_args()


def db_connection(args: argparse.Namespace):
    if not args.password:
        raise SystemExit("缺少数据库密码，请设置 QUANT_DB_PASSWORD，不要把密码写进脚本。")
    return pymysql.connect(
        host=args.host,
        port=args.port,
        user=args.user,
        password=args.password,
        database=args.database,
        charset="utf8mb4",
        cursorclass=SSCursor,
        read_timeout=300,
    )


def query_bounds(args: argparse.Namespace) -> Tuple[Optional[date], Optional[date]]:
    start = date.fromisoformat(args.start_date) if args.start_date else None
    end = date.fromisoformat(args.end_date) if args.end_date else None
    return start, end


def stream_security_quotes(connection, start: Optional[date], end: Optional[date]):
    warmup = start - timedelta(days=120) if start else None
    clauses = [
        "s.security_type = 'STOCK'",
        "q.adjust_type = 'forward'",
        "q.close_price IS NOT NULL",
        "q.high_price IS NOT NULL",
        "q.low_price IS NOT NULL",
        "(s.listing_date IS NULL OR q.trade_date >= s.listing_date)",
        """NOT EXISTS (
            SELECT 1 FROM t_quant_security_status_history h
            WHERE h.security_id = q.security_id
              AND q.trade_date >= h.effective_start_date
              AND (h.effective_end_date IS NULL OR q.trade_date <= h.effective_end_date)
              AND (h.listed_flag = 0 OR h.st_flag = 1)
        )""",
    ]
    params: List[object] = []
    if warmup:
        clauses.append("q.trade_date >= %s")
        params.append(warmup)
    if end:
        clauses.append("q.trade_date <= %s")
        params.append(end + timedelta(days=60))
    sql = f"""
        SELECT q.security_id,
               COALESCE(NULLIF(h.industry_name, ''), NULLIF(s.industry_name, ''), '行业待补充') AS industry_name,
               COALESCE(NULLIF(h.classification, ''), 'CURRENT_MASTER') AS industry_classification,
               CASE WHEN h.industry_history_id IS NULL THEN 0 ELSE 1 END AS historical_industry_flag,
               q.trade_date, q.high_price, q.low_price, q.close_price,
               q.volume, q.amount
        FROM t_quant_daily_quote q
        INNER JOIN t_quant_security s ON s.security_id = q.security_id
        LEFT JOIN t_quant_security_industry_history h
          ON h.security_id = q.security_id
         AND h.reliable_flag = 1
         AND q.trade_date >= h.effective_start_date
         AND (h.effective_end_date IS NULL OR q.trade_date <= h.effective_end_date)
        WHERE {' AND '.join(clauses)}
        ORDER BY q.security_id, q.trade_date
    """
    with connection.cursor() as cursor:
        cursor.execute(sql, params)
        current_id = None
        rows = []
        for row in cursor:
            security_id = int(row[0])
            if current_id is not None and security_id != current_id:
                yield current_id, rows
                rows = []
            current_id = security_id
            rows.append(
                (
                    row[4],
                    float(row[5]),
                    float(row[6] or 0),
                    float(row[7] or 0),
                    float(row[8] or 0),
                    float(row[9] or 0),
                    str(row[1]),
                    str(row[2]),
                    bool(row[3]),
                )
            )
        if current_id is not None:
            yield current_id, rows


def feature_vector(rows: Sequence[Tuple], index: int) -> Optional[np.ndarray]:
    if index < 60:
        return None
    closes = np.asarray([item[3] for item in rows[index - 60 : index + 1]], dtype=float)
    volumes = np.asarray([item[4] for item in rows[index - 20 : index + 1]], dtype=float)
    amounts = np.asarray([item[5] for item in rows[index - 19 : index + 1]], dtype=float)
    if (
        not np.all(np.isfinite(closes))
        or np.any(closes <= 0)
        or np.mean(volumes[-20:]) <= 0
        or np.mean(amounts) <= 0
    ):
        return None
    close = closes[-1]
    ma20 = float(np.mean(closes[-20:]))
    ma60 = float(np.mean(closes[-60:]))
    daily_returns = closes[-20:] / closes[-21:-1] - 1.0
    changes = closes[-14:] - closes[-15:-1]
    gains = float(np.mean(np.maximum(changes, 0.0)))
    losses = float(np.mean(np.maximum(-changes, 0.0)))
    rsi = 1.0 if losses <= 1.0e-12 else 0.0 if gains <= 1.0e-12 else 1.0 - 1.0 / (1.0 + gains / losses)
    true_ranges = []
    for offset in range(index - 13, index + 1):
        previous = rows[offset - 1][3]
        high, low = rows[offset][1], rows[offset][2]
        true_ranges.append(max(high - low, abs(high - previous), abs(low - previous)))
    vector = np.asarray(
        [
            close / ma20 - 1.0,
            close / ma60 - 1.0,
            ma20 / ma60 - 1.0,
            close / closes[-21] - 1.0,
            rsi,
            float(np.mean(volumes[-5:]) / np.mean(volumes[-20:])),
            float(np.mean(true_ranges) / close),
            close / float(np.max(closes[-20:])) - 1.0,
            float(np.mean(daily_returns > 0.0)),
            float(np.std(daily_returns)),
            math.log1p(max(0.0, float(np.mean(amounts)))),
        ],
        dtype=float,
    )
    return vector if np.all(np.isfinite(vector)) else None


def rolling_sum_ending(values: np.ndarray, window: int) -> np.ndarray:
    result = np.full(len(values), np.nan, dtype=float)
    cumulative = np.concatenate(([0.0], np.cumsum(values, dtype=float)))
    result[window - 1 :] = cumulative[window:] - cumulative[:-window]
    return result


def rolling_max_ending(values: np.ndarray, window: int) -> np.ndarray:
    result = np.full(len(values), np.nan, dtype=float)
    windows = np.lib.stride_tricks.sliding_window_view(values, window)
    result[window - 1 :] = np.max(windows, axis=1)
    return result


def feature_block(rows: Sequence[Tuple], start: Optional[date], end: Optional[date]):
    row_count = len(rows)
    if row_count < 81:
        return (
            np.empty(0, dtype=np.int32),
            np.empty((0, len(FEATURE_NAMES))),
            np.empty(0),
            np.empty(0, dtype=object),
            np.empty(0, dtype=object),
            np.empty(0, dtype=bool),
        )

    trade_dates = np.fromiter((item[0].toordinal() for item in rows), dtype=np.int32, count=row_count)
    highs = np.fromiter((item[1] for item in rows), dtype=float, count=row_count)
    lows = np.fromiter((item[2] for item in rows), dtype=float, count=row_count)
    closes = np.fromiter((item[3] for item in rows), dtype=float, count=row_count)
    volumes = np.fromiter((item[4] for item in rows), dtype=float, count=row_count)
    amounts = np.fromiter((item[5] for item in rows), dtype=float, count=row_count)

    close_invalid = ~np.isfinite(closes) | (closes <= 0)
    volume_invalid = ~np.isfinite(volumes)
    amount_invalid = ~np.isfinite(amounts)
    high_low_invalid = ~np.isfinite(highs) | ~np.isfinite(lows)
    clean_close = np.where(close_invalid, 0.0, closes)
    clean_volume = np.where(volume_invalid, 0.0, volumes)
    clean_amount = np.where(amount_invalid, 0.0, amounts)

    close_sum_20 = rolling_sum_ending(clean_close, 20)
    close_sum_60 = rolling_sum_ending(clean_close, 60)
    volume_sum_5 = rolling_sum_ending(clean_volume, 5)
    volume_sum_20 = rolling_sum_ending(clean_volume, 20)
    amount_sum_20 = rolling_sum_ending(clean_amount, 20)

    changes = np.zeros(row_count, dtype=float)
    changes[1:] = clean_close[1:] - clean_close[:-1]
    gains_14 = rolling_sum_ending(np.maximum(changes, 0.0), 14) / 14.0
    losses_14 = rolling_sum_ending(np.maximum(-changes, 0.0), 14) / 14.0
    rsi = np.ones(row_count, dtype=float)
    loss_mask = losses_14 > 1.0e-12
    gain_mask = gains_14 > 1.0e-12
    rsi[loss_mask & ~gain_mask] = 0.0
    both_mask = loss_mask & gain_mask
    rsi[both_mask] = 1.0 - 1.0 / (1.0 + gains_14[both_mask] / losses_14[both_mask])

    one_day_returns = np.zeros(row_count, dtype=float)
    one_day_returns[1:] = clean_close[1:] / np.maximum(clean_close[:-1], 1.0e-300) - 1.0
    return_sum_20 = rolling_sum_ending(one_day_returns, 20)
    return_square_sum_20 = rolling_sum_ending(one_day_returns * one_day_returns, 20)
    up_day_sum_20 = rolling_sum_ending((one_day_returns > 0.0).astype(float), 20)
    return_mean_20 = return_sum_20 / 20.0
    return_variance_20 = np.maximum(0.0, return_square_sum_20 / 20.0 - return_mean_20**2)

    true_ranges = np.zeros(row_count, dtype=float)
    true_ranges[1:] = np.maximum.reduce(
        (
            highs[1:] - lows[1:],
            np.abs(highs[1:] - clean_close[:-1]),
            np.abs(lows[1:] - clean_close[:-1]),
        )
    )
    true_range_invalid = high_low_invalid.copy()
    true_range_invalid[1:] |= close_invalid[:-1]
    clean_true_ranges = np.where(true_range_invalid, 0.0, true_ranges)
    atr_14 = rolling_sum_ending(clean_true_ranges, 14) / 14.0

    eligible = np.arange(60, row_count - 20, dtype=int)
    ma20 = close_sum_20[eligible] / 20.0
    ma60 = close_sum_60[eligible] / 60.0
    current_close = clean_close[eligible]
    matrix = np.column_stack(
        (
            current_close / ma20 - 1.0,
            current_close / ma60 - 1.0,
            ma20 / ma60 - 1.0,
            current_close / clean_close[eligible - 20] - 1.0,
            rsi[eligible],
            (volume_sum_5[eligible] / 5.0) / (volume_sum_20[eligible] / 20.0),
            atr_14[eligible] / current_close,
            current_close / rolling_max_ending(clean_close, 20)[eligible] - 1.0,
            up_day_sum_20[eligible] / 20.0,
            np.sqrt(return_variance_20[eligible]),
            np.log1p(np.maximum(0.0, amount_sum_20[eligible] / 20.0)),
        )
    )

    valid = rolling_sum_ending(close_invalid.astype(float), 61)[eligible] == 0
    valid &= rolling_sum_ending(volume_invalid.astype(float), 20)[eligible] == 0
    valid &= rolling_sum_ending(amount_invalid.astype(float), 20)[eligible] == 0
    valid &= rolling_sum_ending(true_range_invalid.astype(float), 14)[eligible] == 0
    valid &= volume_sum_20[eligible] / 20.0 > 0
    valid &= amount_sum_20[eligible] / 20.0 > 0
    valid &= np.isfinite(closes[eligible + 20]) & (closes[eligible + 20] > 0)
    valid &= np.all(np.isfinite(matrix), axis=1)
    if start:
        valid &= trade_dates[eligible] >= start.toordinal()
    if end:
        valid &= trade_dates[eligible] <= end.toordinal()

    selected = eligible[valid]
    future_returns = closes[selected + 20] / closes[selected] - 1.0
    industries = np.asarray([rows[index][6] for index in selected], dtype=object)
    classifications = np.asarray([rows[index][7] for index in selected], dtype=object)
    historical_flags = np.asarray([rows[index][8] for index in selected], dtype=bool)
    return trade_dates[selected], matrix[valid], future_returns, industries, classifications, historical_flags


def build_samples(connection, start: Optional[date], end: Optional[date]) -> PackedSamples:
    date_blocks: List[np.ndarray] = []
    industry_blocks: List[np.ndarray] = []
    feature_blocks: List[np.ndarray] = []
    future_return_blocks: List[np.ndarray] = []
    historical_industry_blocks: List[np.ndarray] = []
    classifications = set()
    industry_ids: Dict[str, int] = {}
    security_count = 0
    for _, rows in stream_security_quotes(connection, start, end):
        security_count += 1
        dates, features, future_returns, names, standards, historical_flags = feature_block(rows, start, end)
        if len(dates):
            industry_numbers = np.asarray(
                [industry_ids.setdefault(str(name), len(industry_ids)) for name in names],
                dtype=np.int32,
            )
            date_blocks.append(dates)
            industry_blocks.append(industry_numbers)
            feature_blocks.append(features)
            future_return_blocks.append(future_returns)
            historical_industry_blocks.append(historical_flags)
            classifications.update(str(item) for item in standards)
        if security_count % 250 == 0:
            sample_count = sum(len(block) for block in date_blocks)
            print(f"已读取 {security_count} 只股票，形成 {sample_count} 条候选样本", flush=True)
    if not date_blocks:
        raise SystemExit("没有形成有效训练样本，请检查日K、日期和数据库连接。")

    print("正在合并样本并计算逐日行业相对收益标签...", flush=True)
    trade_dates = np.concatenate(date_blocks)
    industries = np.concatenate(industry_blocks)
    features = np.vstack(feature_blocks)
    future_returns = np.concatenate(future_return_blocks)
    historical_industry_flags = np.concatenate(historical_industry_blocks)

    industry_date_key = (trade_dates.astype(np.int64) << 32) | industries.astype(np.int64)
    _, industry_inverse = np.unique(industry_date_key, return_inverse=True)
    industry_count = np.bincount(industry_inverse)
    industry_mean = np.bincount(industry_inverse, weights=future_returns) / industry_count
    _, date_inverse = np.unique(trade_dates, return_inverse=True)
    date_count = np.bincount(date_inverse)
    date_mean = np.bincount(date_inverse, weights=future_returns) / date_count
    benchmark = np.where(
        industry_count[industry_inverse] >= 3,
        industry_mean[industry_inverse],
        date_mean[date_inverse],
    )
    samples = PackedSamples(
        trade_dates,
        features,
        future_returns - benchmark,
        len(industry_ids),
        int(np.sum(historical_industry_flags)),
        int(len(historical_industry_flags) - np.sum(historical_industry_flags)),
        sorted(classifications),
    ).sorted_by_date()
    historical_rate = samples.historical_industry_sample_count / len(samples.trade_dates)
    print(
        f"样本构建完成：股票 {security_count} 只，行业 {len(industry_ids)} 个，"
        f"有效样本 {len(samples.trade_dates)} 条，时点行业覆盖 {historical_rate:.2%}",
        flush=True,
    )
    return samples


def ridge_fit(x: np.ndarray, y: np.ndarray, alpha: float):
    mean = np.mean(x, axis=0)
    scale = np.std(x, axis=0)
    scale[scale < 1.0e-12] = 1.0
    standardized = (x - mean) / scale
    intercept = float(np.mean(y))
    centered = y - intercept
    identity = np.eye(standardized.shape[1])
    coefficients = np.linalg.solve(standardized.T @ standardized + alpha * identity, standardized.T @ centered)
    return mean, scale, coefficients, intercept


def ridge_predict(model, x: np.ndarray) -> np.ndarray:
    mean, scale, coefficients, intercept = model
    return ((x - mean) / scale) @ coefficients + intercept


def average_ranks(values: np.ndarray) -> np.ndarray:
    order = np.argsort(values, kind="mergesort")
    ranks = np.empty(len(values), dtype=float)
    i = 0
    while i < len(order):
        j = i + 1
        while j < len(order) and values[order[j]] == values[order[i]]:
            j += 1
        rank = (i + j - 1) / 2.0 + 1.0
        ranks[order[i:j]] = rank
        i = j
    return ranks


def spearman(left: np.ndarray, right: np.ndarray) -> float:
    if len(left) < 3:
        return float("nan")
    a, b = average_ranks(left), average_ranks(right)
    if np.std(a) < 1.0e-12 or np.std(b) < 1.0e-12:
        return float("nan")
    return float(np.corrcoef(a, b)[0, 1])


def evaluate_predictions(dates: np.ndarray, predictions: np.ndarray, labels: np.ndarray, min_cs: int):
    _, starts = np.unique(dates, return_index=True)
    ends = np.concatenate((starts[1:], [len(dates)]))
    daily_ic = []
    daily_top = []
    for start, end in zip(starts, ends):
        if end - start < min_cs:
            continue
        day_prediction = predictions[start:end]
        day_labels = labels[start:end]
        ic = spearman(day_prediction, day_labels)
        if math.isfinite(ic):
            daily_ic.append(ic)
        top_count = max(1, int(math.ceil((end - start) * 0.10)))
        top_idx = np.argpartition(day_prediction, -top_count)[-top_count:]
        daily_top.append(float(np.mean(day_labels[top_idx])))
    directional_accuracy = float(np.mean(np.sign(predictions) == np.sign(labels)))
    return {
        "rank_ic": float(np.mean(daily_ic)) if daily_ic else 0.0,
        "top_decile_return": float(np.mean(daily_top)) if daily_top else 0.0,
        "directional_accuracy": directional_accuracy,
        "effective_days": len(daily_ic),
        "sample_count": len(labels),
    }


def date_text(ordinal: int) -> str:
    return str(date.fromordinal(int(ordinal)))


def walk_forward(samples: PackedSamples, args: argparse.Namespace):
    dates = np.unique(samples.trade_dates)
    windows = []
    oos_predictions: List[np.ndarray] = []
    oos_labels: List[np.ndarray] = []
    cursor = args.train_days + args.embargo_days
    window_number = 0
    expected_windows = max(0, (len(dates) - cursor - args.validation_days) // args.step_days + 1)
    while cursor + args.validation_days <= len(dates):
        train_dates = dates[cursor - args.embargo_days - args.train_days : cursor - args.embargo_days]
        validation_dates = dates[cursor : cursor + args.validation_days]
        train_start = int(np.searchsorted(samples.trade_dates, train_dates[0], side="left"))
        train_end = int(np.searchsorted(samples.trade_dates, train_dates[-1], side="right"))
        validation_start = int(np.searchsorted(samples.trade_dates, validation_dates[0], side="left"))
        validation_end = int(np.searchsorted(samples.trade_dates, validation_dates[-1], side="right"))
        window_number += 1
        if train_end - train_start < 1000 or validation_end - validation_start < 100:
            windows.append(
                {
                    "training_start": date_text(train_dates[0]),
                    "training_end": date_text(train_dates[-1]),
                    "validation_start": date_text(validation_dates[0]),
                    "validation_end": date_text(validation_dates[-1]),
                    "passed": False,
                    "failure_reason": "样本不足",
                }
            )
            print(f"滚动窗口 {window_number}/{expected_windows}：样本不足", flush=True)
            cursor += args.step_days
            continue
        x_train = samples.features[train_start:train_end]
        y_train = samples.labels[train_start:train_end]
        x_valid = samples.features[validation_start:validation_end]
        y_valid = samples.labels[validation_start:validation_end]
        model = ridge_fit(x_train, y_train, args.alpha)
        prediction = ridge_predict(model, x_valid)
        metrics = evaluate_predictions(
            samples.trade_dates[validation_start:validation_end], prediction, y_valid, args.min_cross_section
        )
        passed = (
            metrics["effective_days"] >= max(10, args.validation_days // 3)
            and metrics["rank_ic"] > 0
            and metrics["top_decile_return"] > 0
        )
        windows.append(
            {
                "training_start": date_text(train_dates[0]),
                "training_end": date_text(train_dates[-1]),
                "validation_start": date_text(validation_dates[0]),
                "validation_end": date_text(validation_dates[-1]),
                "passed": passed,
                **metrics,
            }
        )
        oos_predictions.append(prediction)
        oos_labels.append(y_valid)
        print(
            f"滚动窗口 {window_number}/{expected_windows}：passed={passed}，"
            f"RankIC={metrics['rank_ic']:.6f}，Top10%行业超额={metrics['top_decile_return']:.6f}，"
            f"方向准确率={metrics['directional_accuracy']:.4f}",
            flush=True,
        )
        cursor += args.step_days
    if not windows:
        raise SystemExit("有效交易日不足，无法形成504日训练 + 20日隔离 + 63日样本外窗口。")
    prediction_result = np.concatenate(oos_predictions) if oos_predictions else np.empty(0)
    label_result = np.concatenate(oos_labels) if oos_labels else np.empty(0)
    return windows, prediction_result, label_result


def confidence_bins(predictions: np.ndarray, labels: np.ndarray, residual_std: float):
    edges = [0.0, 0.5, 1.0, 2.0, 1.0e12]
    global_accuracy = float(np.mean(np.sign(predictions) == np.sign(labels))) if len(labels) else 0.5
    strength = np.abs(predictions) / max(residual_std, 1.0e-8)
    result = []
    for lower, upper in zip(edges[:-1], edges[1:]):
        mask = (strength >= lower) & (strength < upper)
        count = int(np.sum(mask))
        accuracy = (
            float(np.mean(np.sign(predictions[mask]) == np.sign(labels[mask])))
            if count >= 1000 else global_accuracy
        )
        result.append(
            {
                "lower": number_text(lower),
                "upper": number_text(upper),
                "confidence": number_text(min(0.95, max(0.05, accuracy))),
                "sample_count": str(count),
            }
        )
    return result


def number_text(value: float) -> str:
    return format(float(value), ".12g")


def build_artifact(samples: PackedSamples, windows: Sequence[dict], oos_predictions: np.ndarray,
                   oos_labels: np.ndarray, args: argparse.Namespace) -> dict:
    x = samples.features
    y = samples.labels
    model = ridge_fit(x, y, args.alpha)
    mean, scale, coefficients, intercept = model
    residual_std = float(np.std(oos_labels - oos_predictions)) if len(oos_labels) else float(np.std(y))
    complete = [item for item in windows if "rank_ic" in item]
    passed_count = sum(1 for item in complete if item["passed"])
    average_rank_ic = float(np.mean([item["rank_ic"] for item in complete])) if complete else 0.0
    average_top = float(np.mean([item["top_decile_return"] for item in complete])) if complete else 0.0
    directional_accuracy = (
        float(np.mean(np.sign(oos_predictions) == np.sign(oos_labels))) if len(oos_labels) else 0.0
    )
    recent_windows = complete[-max(1, args.recent_window_count) :]
    recent_passed_count = sum(1 for item in recent_windows if item["passed"])
    minimum_recent_passed = int(math.ceil(len(recent_windows) * 2.0 / 3.0))
    failure_reasons = []
    if len(complete) < 3:
        failure_reasons.append("完整样本外窗口少于3个")
    if complete and passed_count / len(complete) < 2.0 / 3.0:
        failure_reasons.append("样本外通过窗口不足三分之二")
    if average_rank_ic <= 0:
        failure_reasons.append("样本外平均RankIC不为正")
    if average_top <= 0:
        failure_reasons.append("样本外Top10%行业超额不为正")
    if directional_accuracy <= 0.5:
        failure_reasons.append("样本外方向准确率不高于50%")
    if recent_passed_count < minimum_recent_passed:
        failure_reasons.append(
            f"最近{len(recent_windows)}个样本外窗口仅{recent_passed_count}个通过"
        )
    if samples.industry_count < args.min_industries:
        failure_reasons.append(
            f"行业快照仅{samples.industry_count}类，低于最低{args.min_industries}类"
        )
    validation_passed = (
        len(complete) >= 3
        and passed_count / len(complete) >= 2.0 / 3.0
        and average_rank_ic > 0
        and average_top > 0
        and directional_accuracy > 0.5
        and recent_passed_count >= minimum_recent_passed
        and samples.industry_count >= args.min_industries
    )
    importance = np.abs(coefficients)
    importance = importance / max(float(np.sum(importance)), 1.0e-12)
    first_window = complete[0] if complete else windows[0]
    last_window = complete[-1] if complete else windows[-1]
    model_version = "ridge20_" + datetime.now().strftime("%Y%m%d_%H%M%S")
    historical_industry_rate = samples.historical_industry_sample_count / len(samples.trade_dates)
    fallback_industry_rate = samples.current_industry_fallback_sample_count / len(samples.trade_dates)
    payload = {
        "algorithm": "RIDGE_REGRESSION",
        "model_version": model_version,
        "prediction_horizon_days": 20,
        "feature_names": FEATURE_NAMES,
        "feature_means": [number_text(value) for value in mean],
        "feature_scales": [number_text(value) for value in scale],
        "coefficients": [number_text(value) for value in coefficients],
        "intercept": number_text(intercept),
        "training": {
            "start_date": date_text(int(samples.trade_dates[0])),
            "end_date": date_text(int(samples.trade_dates[-1])),
            "sample_count": int(len(samples.trade_dates)),
            "alpha": number_text(args.alpha),
            "protocol": "504d_train_20d_embargo_63d_oos_21d_step",
            "historical_universe_scope": "LISTING_DATE_AND_STATUS_HISTORY_WHEN_AVAILABLE",
            "industry_membership_scope": "EFFECTIVE_HISTORY_WITH_CURRENT_MASTER_FALLBACK",
            "industry_snapshot_count": samples.industry_count,
            "minimum_industry_count": args.min_industries,
            "historical_industry_sample_count": samples.historical_industry_sample_count,
            "historical_industry_coverage_rate": number_text(historical_industry_rate),
            "current_master_fallback_sample_count": samples.current_industry_fallback_sample_count,
            "current_master_fallback_rate": number_text(fallback_industry_rate),
            "industry_classifications": samples.industry_classifications,
        },
        "validation": {
            "start_date": first_window["validation_start"],
            "end_date": last_window["validation_end"],
            "sample_count": int(sum(item.get("sample_count", 0) for item in complete)),
            "window_count": len(windows),
            "complete_window_count": len(complete),
            "passed_window_count": passed_count,
            "recent_window_count": len(recent_windows),
            "recent_passed_window_count": recent_passed_count,
            "rank_ic": number_text(average_rank_ic),
            "top_decile_return": number_text(average_top),
            "directional_accuracy": number_text(directional_accuracy),
            "passed": validation_passed,
            "failure_reasons": failure_reasons,
            "windows": windows,
            "summary": "按交易日Walk-forward；标签为未来20日行业相对收益；未随机切分",
        },
        "calibration": {
            "method": "oos_directional_accuracy_bins",
            "residual_std": number_text(max(residual_std, 1.0e-8)),
            "bins": confidence_bins(oos_predictions, oos_labels, residual_std),
        },
        "feature_importance": [
            {"feature": name, "importance": number_text(value)}
            for name, value in zip(FEATURE_NAMES, importance)
        ],
        "created_at": datetime.now().astimezone().isoformat(timespec="seconds"),
    }
    payload_text = json.dumps(payload, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    return {
        "schema_version": SCHEMA_VERSION,
        "payload_sha256": hashlib.sha256(payload_text.encode("utf-8")).hexdigest(),
        "payload": payload_text,
    }


def main() -> None:
    args = parse_args()
    start, end = query_bounds(args)
    print("开始只读提取本地数据库日K并构建连续特征...", flush=True)
    with db_connection(args) as connection:
        samples = build_samples(connection, start, end)
    print(
        f"有效样本 {len(samples.trade_dates)} 条，交易日 {len(np.unique(samples.trade_dates))} 个，"
        "开始 Walk-forward 样本外验证...",
        flush=True,
    )
    windows, oos_predictions, oos_labels = walk_forward(samples, args)
    artifact = build_artifact(samples, windows, oos_predictions, oos_labels, args)
    output_dir = Path(args.output)
    output_dir.mkdir(parents=True, exist_ok=True)
    payload = json.loads(artifact["payload"])
    output_file = output_dir / f"{payload['model_version']}.json"
    output_file.write_text(json.dumps(artifact, ensure_ascii=False, indent=2), encoding="utf-8")
    validation = payload["validation"]
    print(f"模型制品：{output_file.resolve()}")
    print(
        "样本外结论："
        f"passed={validation['passed']}，窗口={validation['passed_window_count']}/"
        f"{validation['complete_window_count']}，RankIC={validation['rank_ic']}，"
        f"Top10%行业超额={validation['top_decile_return']}，方向准确率={validation['directional_accuracy']}"
    )
    if not validation["passed"]:
        for reason in validation.get("failure_reasons", []):
            print(f"未通过原因：{reason}", flush=True)
        print("当前制品不会被后端导入；请检查数据覆盖和失败窗口，禁止为了通过而反复过拟合参数。")


if __name__ == "__main__":
    main()
