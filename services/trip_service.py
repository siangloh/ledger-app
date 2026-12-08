"""
Trip Mode (旅行账本 / Travel Pocket + Optional Foreign Currency Conversion) service.

Provides pure tag/currency helpers and explicit-parameter CRUD & summary helpers
following AGENTS.md Rules #5, #7, and #8.
"""
import logging
import math
import re
from datetime import datetime
from typing import Any, Dict, List, Optional

logger = logging.getLogger(__name__)

TRIP_TAG_PREFIX = "行程:"
_TRIP_TAG_PREFIXES = ("行程:", "行程：")


def _row_get(row: Any, key: str, default: Any = None) -> Any:
    """Safely read a key from either a dict or a sqlite3.Row-like mapping."""
    if isinstance(row, dict):
        return row.get(key, default)
    try:
        return row[key]
    except (KeyError, IndexError, TypeError):
        return default


def _parse_finite_float(value: Any, error_msg: str) -> float:
    """Parse value as a finite float; reject NaN, +/-Infinity, and non-numbers."""
    if isinstance(value, bool):
        raise ValueError(error_msg)
    try:
        num = float(value)
    except (TypeError, ValueError) as exc:
        raise ValueError(error_msg) from exc
    if not math.isfinite(num):
        raise ValueError(error_msg)
    return num


def _strip_trip_tag_prefix(token: str) -> Optional[str]:
    """If token starts with '行程:' (or full-width '行程：'), return the trip name."""
    cleaned = token.strip().lstrip("#").strip()
    for prefix in _TRIP_TAG_PREFIXES:
        if cleaned.startswith(prefix):
            return cleaned[len(prefix):].strip()
    return None


def extract_trip_name(tags: Optional[str]) -> Optional[str]:
    """Extract the linked trip name from a comma-separated tags string, or None."""
    if not tags:
        return None
    raw = str(tags).strip()
    if not raw:
        return None
    for part in re.split(r"[,，]+", raw):
        name = _strip_trip_tag_prefix(part)
        if name:
            return name
    return None


def set_trip_tag(tags: Optional[str], trip_name: Optional[str]) -> str:
    """Set or remove '行程:<trip_name>' in a comma-separated tags string while preserving other tags."""
    raw = str(tags or "").strip()
    existing: List[str] = []
    if raw:
        for part in re.split(r"[,，]+", raw):
            cleaned = part.strip()
            if not cleaned:
                continue
            if _strip_trip_tag_prefix(cleaned) is not None:
                continue
            existing.append(cleaned)
    clean_trip = re.sub(r"\s+", " ", re.sub(r"[,，]+", " ", str(trip_name or ""))).strip()
    if clean_trip:
        existing.append(f"{TRIP_TAG_PREFIX}{clean_trip}")
    return ", ".join(existing)


def convert_foreign_to_myr(amount: Any, rate: Any) -> float:
    """Convert a foreign currency amount to MYR using exchange rate, validating finiteness."""
    amt = _parse_finite_float(amount, "外币金额必须是有效的数字")
    fx = _parse_finite_float(rate, "汇率必须是大于 0 的有效数字")
    if amt < 0:
        raise ValueError("外币金额不能为负数")
    if fx <= 0:
        raise ValueError("汇率必须大于 0")
    result = amt * fx
    if not math.isfinite(result):
        raise ValueError("换算金额超出有效范围")
    return round(result, 2)


_ENSURED_TRIPS_TARGETS: set = set()


def mark_trips_table_ready(target_key: Any) -> None:
    """Record that trips DDL has already been initialized for target_key."""
    if target_key is not None:
        _ENSURED_TRIPS_TARGETS.add(target_key)


def _get_db_target_key(db: Any) -> Optional[Any]:
    """Return a cache key for known persistent DB targets, or None for ad-hoc connections."""
    db_url = getattr(db, "url", None)
    if db_url:
        return ("turso", db_url)
    try:
        from flask import g, has_request_context
        if has_request_context() and getattr(g, "db", None) is db:
            from core import config as _cfg
            if _cfg.TURSO_URL and _cfg.TURSO_AUTH_TOKEN:
                return ("turso", _cfg.TURSO_URL)
            return ("file", _cfg.DB_PATH)
    except Exception as exc:
        logger.debug("Could not resolve trips DB target key: %s", exc)
    return None


def ensure_trips_table(db: Any) -> None:
    """Ensure the trips table and user_id index exist on the given DB connection."""
    if db is None:
        raise ValueError("缺少数据库连接")
    target_key = _get_db_target_key(db)
    if target_key is not None and target_key in _ENSURED_TRIPS_TARGETS:
        return
    db.execute(
        """
        CREATE TABLE IF NOT EXISTS trips (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            user_id TEXT NOT NULL,
            name TEXT NOT NULL,
            emoji TEXT DEFAULT '✈️',
            budget REAL NOT NULL DEFAULT 0,
            start_date TEXT DEFAULT '',
            end_date TEXT DEFAULT '',
            currency TEXT NOT NULL DEFAULT 'MYR',
            exchange_rate REAL NOT NULL DEFAULT 1.0,
            is_active INTEGER NOT NULL DEFAULT 0,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        )
        """
    )
    try:
        db.execute("CREATE INDEX IF NOT EXISTS idx_trips_user_id ON trips(user_id)")
    except Exception as exc:
        logger.debug("Could not create idx_trips_user_id: %s", exc)
    if target_key is not None:
        _ENSURED_TRIPS_TARGETS.add(target_key)


def _bump_trip_version(event_type: str, user_id: Any, trip_id: Optional[int], db: Any) -> None:
    try:
        from core.db import bump_data_version
        bump_data_version(
            event_type,
            {"user_id": user_id, "trip_id": trip_id},
            user_id=user_id,
            db=db,
        )
    except Exception as exc:
        logger.warning("Failed to bump data version for %s (trip %s): %s", event_type, trip_id, exc)


def _validate_trip_fields(
    name: str,
    emoji: Optional[str],
    budget: Any,
    start_date: Optional[str],
    end_date: Optional[str],
    currency: Optional[str],
    exchange_rate: Any,
) -> Dict[str, Any]:
    clean_name = re.sub(r"\s+", " ", re.sub(r"[,，]+", " ", str(name or ""))).strip()
    if not clean_name:
        raise ValueError("行程名称不能为空")
    if len(clean_name) > 80:
        raise ValueError("行程名称不能超过 80 个字符")

    clean_emoji = str(emoji or "✈️").strip() or "✈️"
    if len(clean_emoji) > 12:
        clean_emoji = clean_emoji[:12]

    budget_val = _parse_finite_float(0.0 if budget in (None, "") else budget, "行程预算必须是大于等于 0 的有效数字")
    if budget_val < 0:
        raise ValueError("行程预算不能为负数")
    budget_val = round(budget_val, 2)

    clean_currency = (str(currency or "MYR").strip().upper() or "MYR")[:10]

    if clean_currency == "MYR":
        rate_val = 1.0
    else:
        if exchange_rate in (None, ""):
            raise ValueError("外币行程必须填写大于 0 的有效汇率")
        rate_val = _parse_finite_float(
            exchange_rate,
            "汇率必须是大于 0 的有效数字",
        )
        if rate_val <= 0:
            raise ValueError("汇率必须大于 0")
        rate_val = round(rate_val, 6)

    clean_start = str(start_date or "").strip()[:20]
    clean_end = str(end_date or "").strip()[:20]

    return {
        "name": clean_name,
        "emoji": clean_emoji,
        "budget": budget_val,
        "start_date": clean_start,
        "end_date": clean_end,
        "currency": clean_currency,
        "exchange_rate": rate_val,
    }


def _fetch_trip_expense_stats(user_id: Any, db: Any) -> Dict[str, Dict[str, Any]]:
    """Aggregate total_spent and tx_count per trip name for a user's non-deleted expenses."""
    stats: Dict[str, Dict[str, Any]] = {}
    try:
        rows = db.execute(
            """
            SELECT amount, tags
            FROM transactions
            WHERE user_id = ? AND type = 'expense' AND deleted_at IS NULL
              AND tags IS NOT NULL AND tags != ''
            """,
            (user_id,),
        ).fetchall()
    except Exception as exc:
        logger.debug("Trip expense stats query skipped: %s", exc)
        return stats

    for row in rows:
        tname = extract_trip_name(_row_get(row, "tags"))
        if not tname:
            continue
        amt = float(_row_get(row, "amount", 0.0) or 0.0)
        entry = stats.setdefault(tname, {"total_spent": 0.0, "tx_count": 0})
        entry["total_spent"] += amt
        entry["tx_count"] += 1

    for entry in stats.values():
        entry["total_spent"] = round(entry["total_spent"], 2)
    return stats


def _serialize_trip(row: Any, stats: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
    budget = round(float(_row_get(row, "budget", 0.0) or 0.0), 2)
    total_spent = round(float((stats or {}).get("total_spent", 0.0) or 0.0), 2)
    tx_count = int((stats or {}).get("tx_count", 0) or 0)
    remaining_budget = round(budget - total_spent, 2) if budget > 0 else 0.0
    budget_ratio = round(total_spent / budget, 4) if budget > 0 else 0.0
    budget_pct = round((total_spent / budget) * 100.0, 1) if budget > 0 else 0.0
    return {
        "id": _row_get(row, "id"),
        "user_id": _row_get(row, "user_id"),
        "name": _row_get(row, "name", ""),
        "emoji": _row_get(row, "emoji") or "✈️",
        "budget": budget,
        "start_date": _row_get(row, "start_date") or "",
        "end_date": _row_get(row, "end_date") or "",
        "currency": (_row_get(row, "currency") or "MYR").upper(),
        "exchange_rate": float(_row_get(row, "exchange_rate", 1.0) or 1.0),
        "is_active": bool(_row_get(row, "is_active", 0)),
        "total_spent": total_spent,
        "tx_count": tx_count,
        "remaining_budget": remaining_budget,
        "budget_ratio": budget_ratio,
        "budget_pct": budget_pct,
        "is_over_budget": bool(budget > 0 and total_spent > budget),
        "created_at": _row_get(row, "created_at") or "",
        "updated_at": _row_get(row, "updated_at") or "",
    }


def list_trips(user_id: Any, db: Any) -> List[Dict[str, Any]]:
    """Return all trips for user_id with computed total_spent and tx_count."""
    if db is None or not user_id:
        return []
    ensure_trips_table(db)
    rows = db.execute(
        """
        SELECT id, user_id, name, emoji, budget, start_date, end_date,
               currency, exchange_rate, is_active, created_at, updated_at
        FROM trips
        WHERE user_id = ?
        ORDER BY is_active DESC, id DESC
        """,
        (user_id,),
    ).fetchall()
    stats_map = _fetch_trip_expense_stats(user_id, db)
    return [_serialize_trip(r, stats_map.get(_row_get(r, "name", ""))) for r in rows]


def get_active_trip(user_id: Any, db: Any) -> Optional[Dict[str, Any]]:
    """Return the currently active trip for user_id, or None."""
    if db is None or not user_id:
        return None
    ensure_trips_table(db)
    row = db.execute(
        """
        SELECT id, user_id, name, emoji, budget, start_date, end_date,
               currency, exchange_rate, is_active, created_at, updated_at
        FROM trips
        WHERE user_id = ? AND is_active = 1
        ORDER BY id DESC
        LIMIT 1
        """,
        (user_id,),
    ).fetchone()
    if not row:
        return None
    stats_map = _fetch_trip_expense_stats(user_id, db)
    return _serialize_trip(row, stats_map.get(_row_get(row, "name", "")))


def create_trip(
    user_id: Any,
    name: str,
    emoji: str = "✈️",
    budget: float = 0.0,
    start_date: str = "",
    end_date: str = "",
    currency: str = "MYR",
    exchange_rate: Any = None,
    is_active: bool = False,
    db: Any = None,
) -> Dict[str, Any]:
    """Create a new trip and return the serialized trip dict."""
    if db is None or not user_id:
        raise ValueError("缺少数据库连接或用户信息")
    ensure_trips_table(db)
    fields = _validate_trip_fields(name, emoji, budget, start_date, end_date, currency, exchange_rate)
    active_int = 1 if is_active else 0
    now_str = datetime.now().strftime("%Y-%m-%d %H:%M:%S")

    if active_int:
        db.execute(
            "UPDATE trips SET is_active = 0, updated_at = ? WHERE user_id = ? AND is_active = 1",
            (now_str, user_id),
        )

    cur = db.execute(
        """
        INSERT INTO trips (
            user_id, name, emoji, budget, start_date, end_date,
            currency, exchange_rate, is_active, created_at, updated_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        (
            user_id,
            fields["name"],
            fields["emoji"],
            fields["budget"],
            fields["start_date"],
            fields["end_date"],
            fields["currency"],
            fields["exchange_rate"],
            active_int,
            now_str,
            now_str,
        ),
    )
    trip_id = cur.lastrowid
    db.commit()
    _bump_trip_version("trip_create", user_id, trip_id, db)

    row = db.execute("SELECT * FROM trips WHERE id = ? AND user_id = ?", (trip_id, user_id)).fetchone()
    stats_map = _fetch_trip_expense_stats(user_id, db)
    return _serialize_trip(row, stats_map.get(fields["name"]))


def update_trip(
    user_id: Any,
    trip_id: int,
    name: Optional[str] = None,
    emoji: Optional[str] = None,
    budget: Any = None,
    start_date: Optional[str] = None,
    end_date: Optional[str] = None,
    currency: Optional[str] = None,
    exchange_rate: Any = None,
    is_active: Optional[bool] = None,
    db: Any = None,
) -> Optional[Dict[str, Any]]:
    """Update an existing trip owned by user_id, returning the updated dict or None."""
    if db is None or not user_id:
        raise ValueError("缺少数据库连接或用户信息")
    ensure_trips_table(db)
    existing = db.execute(
        "SELECT * FROM trips WHERE id = ? AND user_id = ?",
        (trip_id, user_id),
    ).fetchone()
    if not existing:
        return None

    old_name = str(_row_get(existing, "name") or "").strip()
    existing_currency = (str(_row_get(existing, "currency") or "MYR").strip().upper() or "MYR")[:10]
    target_currency = existing_currency if currency is None else (str(currency or "MYR").strip().upper() or "MYR")[:10]
    if exchange_rate is None:
        if target_currency != existing_currency and target_currency != "MYR":
            effective_rate = None
        else:
            effective_rate = _row_get(existing, "exchange_rate")
    else:
        effective_rate = exchange_rate

    fields = _validate_trip_fields(
        name=old_name if name is None else name,
        emoji=_row_get(existing, "emoji") if emoji is None else emoji,
        budget=_row_get(existing, "budget") if budget is None else budget,
        start_date=_row_get(existing, "start_date") if start_date is None else start_date,
        end_date=_row_get(existing, "end_date") if end_date is None else end_date,
        currency=target_currency,
        exchange_rate=effective_rate,
    )
    active_int = int(_row_get(existing, "is_active", 0)) if is_active is None else (1 if is_active else 0)
    now_str = datetime.now().strftime("%Y-%m-%d %H:%M:%S")

    if active_int:
        db.execute(
            "UPDATE trips SET is_active = 0, updated_at = ? WHERE user_id = ? AND id != ? AND is_active = 1",
            (now_str, user_id, trip_id),
        )

    db.execute(
        """
        UPDATE trips
        SET name = ?, emoji = ?, budget = ?, start_date = ?, end_date = ?,
            currency = ?, exchange_rate = ?, is_active = ?, updated_at = ?
        WHERE id = ? AND user_id = ?
        """,
        (
            fields["name"],
            fields["emoji"],
            fields["budget"],
            fields["start_date"],
            fields["end_date"],
            fields["currency"],
            fields["exchange_rate"],
            active_int,
            now_str,
            trip_id,
            user_id,
        ),
    )

    new_name = fields["name"]
    if old_name and new_name != old_name:
        old_lower = old_name.lower()
        tx_rows = db.execute(
            """
            SELECT id, tags
            FROM transactions
            WHERE user_id = ? AND tags IS NOT NULL AND tags != ''
            """,
            (user_id,),
        ).fetchall()
        for tx in tx_rows:
            tx_tags = _row_get(tx, "tags")
            extracted = extract_trip_name(tx_tags)
            if extracted and extracted.lower() == old_lower:
                updated_tags = set_trip_tag(tx_tags, new_name)
                if updated_tags != tx_tags:
                    db.execute(
                        "UPDATE transactions SET tags = ? WHERE id = ? AND user_id = ?",
                        (updated_tags, _row_get(tx, "id"), user_id),
                    )

    db.commit()
    _bump_trip_version("trip_update", user_id, trip_id, db)

    row = db.execute("SELECT * FROM trips WHERE id = ? AND user_id = ?", (trip_id, user_id)).fetchone()
    stats_map = _fetch_trip_expense_stats(user_id, db)
    return _serialize_trip(row, stats_map.get(fields["name"]))


def delete_trip(user_id: Any, trip_id: int, db: Any) -> bool:
    """Delete a trip owned by user_id. Returns True if a row was deleted."""
    if db is None or not user_id:
        raise ValueError("缺少数据库连接或用户信息")
    ensure_trips_table(db)
    cur = db.execute("DELETE FROM trips WHERE id = ? AND user_id = ?", (trip_id, user_id))
    deleted = (cur.rowcount or 0) > 0
    if deleted:
        db.commit()
        _bump_trip_version("trip_delete", user_id, trip_id, db)
    return deleted


def set_active_trip(user_id: Any, trip_id: Optional[int], db: Any) -> Optional[Dict[str, Any]]:
    """
    Atomically set the user's active trip (or deactivate all trips if trip_id is None).
    Returns the activated trip dict, or None when deactivated / trip not found.
    """
    if db is None or not user_id:
        raise ValueError("缺少数据库连接或用户信息")
    ensure_trips_table(db)
    now_str = datetime.now().strftime("%Y-%m-%d %H:%M:%S")

    if trip_id is None:
        db.execute(
            "UPDATE trips SET is_active = 0, updated_at = ? WHERE user_id = ? AND is_active = 1",
            (now_str, user_id),
        )
        db.commit()
        _bump_trip_version("trip_deactivate", user_id, None, db)
        return None

    target = db.execute(
        "SELECT * FROM trips WHERE id = ? AND user_id = ?",
        (trip_id, user_id),
    ).fetchone()
    if not target:
        return None

    db.execute(
        "UPDATE trips SET is_active = 0, updated_at = ? WHERE user_id = ? AND id != ? AND is_active = 1",
        (now_str, user_id, trip_id),
    )
    db.execute(
        "UPDATE trips SET is_active = 1, updated_at = ? WHERE id = ? AND user_id = ?",
        (now_str, trip_id, user_id),
    )
    db.commit()
    _bump_trip_version("trip_activate", user_id, trip_id, db)

    row = db.execute("SELECT * FROM trips WHERE id = ? AND user_id = ?", (trip_id, user_id)).fetchone()
    stats_map = _fetch_trip_expense_stats(user_id, db)
    return _serialize_trip(row, stats_map.get(_row_get(row, "name", "")))


def get_trip_summary(user_id: Any, trip_id: int, db: Any) -> Optional[Dict[str, Any]]:
    """
    Return full Trip Pocket summary:
    trip metadata, total_spent, remaining_budget, budget_ratio, category_breakdown (sorted desc with ratio),
    and matching trip transactions.
    """
    if db is None or not user_id:
        raise ValueError("缺少数据库连接或用户信息")
    ensure_trips_table(db)
    trip_row = db.execute(
        "SELECT * FROM trips WHERE id = ? AND user_id = ?",
        (trip_id, user_id),
    ).fetchone()
    if not trip_row:
        return None

    trip_name = _row_get(trip_row, "name", "")
    tx_rows = db.execute(
        """
        SELECT id, date, type, category, amount, note, tags, source, channel
        FROM transactions
        WHERE user_id = ? AND type = 'expense' AND deleted_at IS NULL
          AND tags IS NOT NULL AND tags != ''
        ORDER BY date DESC, id DESC
        """,
        (user_id,),
    ).fetchall()

    matched_txs: List[Dict[str, Any]] = []
    cat_totals: Dict[str, Dict[str, Any]] = {}
    total_spent = 0.0

    for row in tx_rows:
        if extract_trip_name(_row_get(row, "tags")) != trip_name:
            continue
        amt = round(float(_row_get(row, "amount", 0.0) or 0.0), 2)
        cat = _row_get(row, "category") or "其他"
        total_spent += amt
        entry = cat_totals.setdefault(cat, {"amount": 0.0, "count": 0})
        entry["amount"] += amt
        entry["count"] += 1
        matched_txs.append({
            "id": _row_get(row, "id"),
            "date": _row_get(row, "date") or "",
            "type": _row_get(row, "type") or "expense",
            "category": cat,
            "amount": amt,
            "note": _row_get(row, "note") or "",
            "tags": _row_get(row, "tags") or "",
            "source": _row_get(row, "source") or "manual",
            "channel": _row_get(row, "channel") or "",
        })

    total_spent = round(total_spent, 2)
    tx_count = len(matched_txs)
    trip_dict = _serialize_trip(trip_row, {"total_spent": total_spent, "tx_count": tx_count})
    budget = trip_dict["budget"]
    remaining_budget = round(budget - total_spent, 2) if budget > 0 else 0.0
    budget_ratio = round(total_spent / budget, 4) if budget > 0 else 0.0
    budget_pct = round((total_spent / budget) * 100.0, 1) if budget > 0 else 0.0

    category_breakdown = []
    for cat, info in sorted(cat_totals.items(), key=lambda kv: kv[1]["amount"], reverse=True):
        cat_amt = round(info["amount"], 2)
        ratio = round(cat_amt / total_spent, 4) if total_spent > 0 else 0.0
        category_breakdown.append({
            "category": cat,
            "amount": cat_amt,
            "count": info["count"],
            "ratio": ratio,
            "pct": round(ratio * 100.0, 1),
        })

    return {
        "trip": trip_dict,
        "total_spent": total_spent,
        "tx_count": tx_count,
        "remaining_budget": remaining_budget,
        "budget_ratio": budget_ratio,
        "budget_pct": budget_pct,
        "is_over_budget": bool(budget > 0 and total_spent > budget),
        "category_breakdown": category_breakdown,
        "transactions": matched_txs,
    }
