"""Offline source binding review. Local archives and declarations never authenticate a source."""

import json
import re
from datetime import datetime, time, timezone

from register_research_protocol import canonical, checksum, day, require, unique_object
from research_comparison import ARMS


COMPONENTS = ("market", "corporate_actions", "industry_benchmark") + tuple("arms." + arm for arm in ARMS)
MAX_DOCUMENT_BYTES = 2 * 1024 * 1024
MAX_TOTAL_BYTES = 8 * 1024 * 1024
ENTRY_KEYS = {"provider_id", "dataset_id", "adapter_sha256", "normalized_document_json", "normalized_document_sha256",
              "declared_published_at", "declared_received_at", "period_start", "period_end"}
ACTIONS = {
    "SOURCE_MISSING": "补充对应窗口的原始输入来源；不以空列表或其他窗口替代。",
    "POLICY_NOT_REGISTERED": "仅在未查看的新留出协议中预先冻结来源政策；不修改旧协议或清空尝试。",
    "MANIFEST_MISSING": "保留现有输入，补充来源清单并使用合法剩余尝试；不能覆盖原运行记录。",
    "MANIFEST_BINDING_INVALID": "核对清单版本、协议及完整来源集合hash，禁止跨协议/跨窗复用清单。",
    "ENTRY_MISSING": "补充该项来源声明与规范化文档归档，不删除其他已失败项目。",
    "ENTRY_FIELDS_INVALID": "按固定契约提供完整来源字段；额外信任/认证声明不被接受。",
    "ORIGIN_NOT_REGISTERED": "核对预注册provider_id、dataset_id和适配器hash，不能看过结果后换来源。",
    "ARCHIVE_SIZE_UNSUPPORTED": "当前仅支持每项2MiB、合计8MiB的归档；保留来源，不截断或抽赢家绕过。",
    "ARCHIVE_HASH_MISMATCH": "核对规范化归档原始UTF-8字节的SHA-256，不覆盖既有封存。",
    "ARCHIVE_JSON_INVALID": "提供无重复键、无非有限数字的完整JSON对象。",
    "ARCHIVE_SOURCE_MISMATCH": "归档须与本次实际参与核算的完整来源一致，包括元数据和数值类型。",
    "PERIOD_MISMATCH": "来源声明须精确覆盖本窗口起止，不能沿用旧窗口或缩短检查范围。",
    "DECLARED_TIME_INVALID": "使用YYYY-MM-DDTHH:MM:SSZ；文档发布不早于声明截止日收盘及所含成交/到账/税款可见时刻，接收不早于发布。",
    "ORIGINAL_CAPTURE_NOT_REVIEWED": "另行核验供应商响应/模拟器原始运行证据及规范化过程；当前仅比对规范化副本。",
    "SOURCE_AND_CLOCK_NOT_AUTHENTICATED": "接入独立可信来源和接收时钟证据；本机hash与填写声明不能认证。",
    "E0_VISIBILITY_NOT_AUDITED_HERE": "另行核验E0点时可见性、模型/训练来源和留出未使用证据。",
}


def digest(value):
    return checksum(canonical(value).encode("utf-8"))


def sources(payload):
    arms = payload.get("arms", {})
    return {name: arms.get(name[5:]) if name.startswith("arms.") else payload.get(name) for name in COMPONENTS}


def validate_policy(policy):
    require(isinstance(policy, dict) and set(policy) == {"schema_version", "binding_policy", "components"}
            and policy["schema_version"] == "hengce.quant.portfolio-source-audit-policy.v1"
            and policy["binding_policy"] == "NORMALIZED_JSON_CONTENT_AND_DECLARED_ORIGIN", "来源审查政策格式/版本不支持")
    components = policy["components"]
    require(isinstance(components, dict) and set(components) == set(COMPONENTS), "须预注册全部七类来源，不能只审查有利组")
    for entry in components.values():
        require(isinstance(entry, dict) and set(entry) == {"provider_id", "dataset_id", "adapter_sha256"}, "来源政策字段不完整")
        require(all(isinstance(entry[key], str) and entry[key].strip() == entry[key] and 0 < len(entry[key]) <= 160
                    for key in ("provider_id", "dataset_id")), "来源政策标识无效")
        require(isinstance(entry["adapter_sha256"], str) and re.fullmatch(r"[0-9a-f]{64}", entry["adapter_sha256"]), "适配器hash无效")
    return policy


def issue(code):
    return {"code": code, "action": ACTIONS[code]}


def timestamp(value):
    require(isinstance(value, str) and re.fullmatch(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z", value), "UTC时间格式错误")
    return datetime.strptime(value, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc)


def inspect_entry(entry, origin, source, sessions):
    if not isinstance(entry, dict) or set(entry) != ENTRY_KEYS:
        return ["ENTRY_FIELDS_INVALID"]
    problems = []
    if any(entry[key] != origin[key] for key in origin):
        problems.append("ORIGIN_NOT_REGISTERED")
    raw = entry["normalized_document_json"]
    if not isinstance(raw, str) or len(raw) > MAX_DOCUMENT_BYTES:
        problems.append("ARCHIVE_SIZE_UNSUPPORTED")
    else:
        try:
            encoded = raw.encode("utf-8")
            require(len(encoded) <= MAX_DOCUMENT_BYTES, "归档超过字节范围")
        except (UnicodeError, ValueError):
            problems.append("ARCHIVE_SIZE_UNSUPPORTED")
        else:
            if checksum(encoded) != entry["normalized_document_sha256"]:
                problems.append("ARCHIVE_HASH_MISMATCH")
            try:
                archived = json.loads(raw, object_pairs_hook=unique_object,
                                      parse_constant=lambda value: (_ for _ in ()).throw(ValueError("非有限数字")))
                require(isinstance(archived, dict), "归档必须为对象")
                same = canonical(archived) == canonical(source)
            except (ValueError, TypeError, RecursionError, OverflowError):
                problems.append("ARCHIVE_JSON_INVALID")
            else:
                if not same:
                    problems.append("ARCHIVE_SOURCE_MISMATCH")
    if entry["period_start"] != sessions[0] or entry["period_end"] != sessions[-1]:
        problems.append("PERIOD_MISMATCH")
    try:
        published, received = timestamp(entry["declared_published_at"]), timestamp(entry["declared_received_at"])
        cutoff = max(day(sessions[-1]), day(source.get("data_cutoff", sessions[-1])))
        # 15:00 Shanghai = 07:00 UTC. This checks internal declarations, not a trusted timestamp.
        require(datetime.combine(cutoff, time(7), timezone.utc) <= published <= received, "声明发布时间/接收时间顺序错误")
        for field, clock in (("orders", "executed_at_utc"), ("cash_flows", "posted_at_utc"),
                             ("dividend_receipts", "posted_at_utc"), ("dividend_tax_assessments", "known_at_utc"),
                             ("dividend_tax_debits", "posted_at_utc"),
                             ("share_conversion_receipts", "credited_at_utc"), ("share_conversion_receipts", "tax_known_at_utc"),
                             ("share_conversion_receipts", "receipt_known_at_utc"),
                             ("bonus_share_receipts", "credited_at_utc"), ("bonus_share_receipts", "receipt_known_at_utc"),
                             ("bonus_tax_assessments", "known_at_utc"),
                             ("bonus_entitlement_marks", "observed_at_utc"), ("bonus_entitlement_marks", "known_at_utc"),
                             ("bonus_tax_debits", "posted_at_utc"), ("bonus_tax_debits", "known_at_utc"),
                             ("bonus_tax_revisions", "known_at_utc"), ("bonus_tax_refunds", "posted_at_utc"),
                             ("bonus_tax_refunds", "known_at_utc"),
                             ("corporate_action_groups", "known_at_utc"), ("corporate_action_entitlements", "known_at_utc"),
                             ("corporate_action_receipt_visibility", "known_at_utc"),
                             ("industry_classifications", "known_at_utc"),
                             ("events", "terms_known_at_utc")):
            for row in source.get(field, []):
                if isinstance(row, dict) and clock in row:
                    require(timestamp(row[clock]) <= published, "来源文档声明发布早于其包含的成交/到账")
    except (ValueError, TypeError):
        problems.append("DECLARED_TIME_INVALID")
    return problems


def audit(spec, evidence, payload, sessions):
    policy = evidence["execution"].get("portfolio_source_audit")
    if policy is not None:
        validate_policy(policy)
    documents = sources(payload)
    identities = {name: digest(value) if value is not None else None for name, value in documents.items()}
    result = {"schema_version": "hengce.quant.portfolio-source-review.v1", "status": "NOT_CONFIGURED",
              "source_set_sha256": digest(identities), "policy_sha256": digest(policy) if policy is not None else None,
              "components": {}, "checked_normalized_bindings": 0, "expected_components": len(COMPONENTS),
              "issues": [issue(code) for code in ("ORIGINAL_CAPTURE_NOT_REVIEWED", "SOURCE_AND_CLOCK_NOT_AUTHENTICATED", "E0_VISIBILITY_NOT_AUDITED_HERE")],
              "source_authenticity": "NOT_AUTHENTICATED", "trusted_timestamp": False, "adapter_execution_verified": False,
              "research_only": True, "formal_allowed": False, "buy_allowed": False, "eligible_for_adoption": False}
    manifest = payload.get("source_provenance")
    manifest_problem = None
    if policy is None:
        manifest_problem = "POLICY_NOT_REGISTERED"
    elif manifest is None:
        manifest_problem = "MANIFEST_MISSING"
    else:
        valid = (isinstance(manifest, dict) and set(manifest) == {"schema_version", "protocol_sha256", "source_set_sha256", "components"}
                 and manifest["schema_version"] == "hengce.quant.portfolio-source-manifest.v1"
                 and manifest["protocol_sha256"] == digest(spec) and manifest["source_set_sha256"] == result["source_set_sha256"]
                 and isinstance(manifest["components"], dict) and set(manifest["components"]) <= set(COMPONENTS))
        if not valid:
            manifest_problem = "MANIFEST_BINDING_INVALID"
        else:
            total = 0
            for entry in manifest["components"].values():
                raw = entry.get("normalized_document_json") if isinstance(entry, dict) else None
                if isinstance(raw, str):
                    if len(raw) > MAX_DOCUMENT_BYTES:
                        manifest_problem = "ARCHIVE_SIZE_UNSUPPORTED"
                        break
                    total += len(raw.encode("utf-8", errors="replace"))
                if total > MAX_TOTAL_BYTES:
                    manifest_problem = "ARCHIVE_SIZE_UNSUPPORTED"
                    break
    for name, source in documents.items():
        problems = ["SOURCE_MISSING"] if source is None else []
        if manifest_problem:
            problems.append(manifest_problem)
        elif name not in manifest["components"]:
            problems.append("ENTRY_MISSING")
        elif source is not None:
            problems.extend(inspect_entry(manifest["components"][name], policy["components"][name], source, sessions))
        checked = not problems
        result["checked_normalized_bindings"] += int(checked)
        result["components"][name] = {"status": "NORMALIZED_BINDING_CHECKED_ONLY" if checked else "REVIEW_GAP",
                                       "source_document_sha256": identities[name], "issues": [issue(code) for code in problems]}
    if policy is not None:
        result["status"] = "NORMALIZED_BINDINGS_CHECKED_ONLY" if result["checked_normalized_bindings"] == len(COMPONENTS) else "PROVENANCE_GAPS"
    return result
