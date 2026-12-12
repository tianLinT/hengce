"""E3 offline contract only. No model download, PyTorch import, HTTP, or inference execution."""

import re

from register_research_protocol import canonical, checksum, day, number, require
from research_calibration import quantile


def bar(row, expected_date=None):
    require(isinstance(row, dict), "日K格式错误")
    day(row.get("date"))
    if expected_date is not None:
        require(row["date"] == expected_date, "预测日期未对应冻结交易日历")
    for key in ("open", "high", "low", "close"):
        number(row.get(key), key, strictly_positive=True)
    for key in ("volume", "amount"):
        number(row.get(key), key)
    require(row["low"] <= min(row["open"], row["close"])
            and row["high"] >= max(row["open"], row["close"]), "OHLC价格结构无效")


def validate_request(request):
    require(isinstance(request, dict) and request.get("schema_version") == "hengce.quant.kronos-request.v1", "请求版本无效")
    require(request.get("research_only") is True, "Kronos仅作研究")
    require(type(request.get("security_id")) is int and request["security_id"] > 0, "标的ID无效")
    require(request.get("model_name") == "NeoQuasar/Kronos-small", "首阶段仅允许冻结Small方案")
    for key, length in (("revision", 40), ("weights_sha256", 64), ("tokenizer_sha256", 64)):
        require(isinstance(request.get(key), str) and re.fullmatch("[a-f0-9]{" + str(length) + "}", request[key]), "模型身份缺失：" + key)
    require(request.get("volume_unit") == "SHARES" and request.get("amount_unit") == "CNY", "量额单位未统一")
    require(request.get("adjust_type") == "forward" and request.get("point_in_time_input_audited") is True, "前复权观察日输入尚未审核")
    require(request.get("pretraining_overlap_status") == "AUDITED_NO_OVERLAP", "预训练重叠未排除；不能作为独立评价请求")
    require(type(request.get("sample_count")) is int and 1 <= request["sample_count"] <= 64, "采样数量须为1～64")
    require(type(request.get("seed")) is int, "采样随机种子缺失")
    for key in ("temperature", "top_p"):
        number(request.get(key), key, strictly_positive=True)
    require(request["top_p"] <= 1, "top_p超出范围")
    cutoff = day(request.get("data_cutoff"))
    rows = request.get("bars")
    require(isinstance(rows, list) and 60 <= len(rows) <= 512, "首阶段输入须为60～512根完整实际日K")
    for row in rows:
        bar(row)
    dates = [row["date"] for row in rows]
    require(dates == sorted(set(dates)) and day(dates[-1]) == cutoff, "输入日期重复、倒序或落后于请求截止")
    sessions = request.get("calendar_sessions")
    require(isinstance(sessions, list) and sessions == sorted(set(sessions)) and bool(sessions), "交易日历无效")
    for value in sessions:
        day(value)
    require(set(dates) <= set(sessions), "输入日K不在交易日历")
    future = [value for value in sessions if day(value) > cutoff][:20]
    require(len(future) == 20 and request.get("prediction_dates") == future, "必须预测后续20个真实交易日，不能按自然日补齐")
    digest = checksum(canonical(request).encode("utf-8"))
    return {"request_sha256": digest, "research_only": True, "formal_allowed": False,
            "execution_ready": False, "status": "CONTRACT_ONLY_MODEL_NOT_EXECUTED"}


def validate_response(request, response):
    identity = validate_request(request)
    require(response.get("request_sha256") == identity["request_sha256"], "响应未绑定同一输入/模型/参数请求")
    require(response.get("research_only") is True, "预测必须标记研究数据")
    paths = response.get("paths")
    require(isinstance(paths, list) and len(paths) == request["sample_count"], "必须保留全部原始采样路径，不能只交平均曲线")
    for path in paths:
        require(isinstance(path, list) and len(path) == 20, "采样路径长度不一致")
        for row, expected in zip(path, request["prediction_dates"]):
            bar(row, expected)
    anchor = request["bars"][-1]["close"]
    summaries = {}
    for horizon in (5, 10, 20):
        returns = [(path[horizon - 1]["close"] / anchor - 1) * 100 for path in paths]
        summaries[str(horizon)] = {"sample_up_fraction": sum(value > 0 for value in returns) / len(returns),
                                   "model_return_p05_pct": quantile(returns, 0.05),
                                   "model_return_p50_pct": quantile(returns, 0.5),
                                   "model_return_p95_pct": quantile(returns, 0.95)}
    return {"request_sha256": identity["request_sha256"], "response_sha256": checksum(canonical(response).encode("utf-8")),
            "research_only": True, "formal_allowed": False, "buy_allowed": False, "summaries": summaries,
            "note": "模型采样分布及相对最后收盘的变化；非真实胜率、非可执行收益，区间未经真实覆盖率校准。"}
