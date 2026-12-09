"""
Savings deduction helpers and monthly summary aggregation.

Shared across Web blueprints and Native API services so that expenses tagged
with '动用储蓄' (or 'from_savings', case-insensitive) are counted in expense,
subtracted from savings, and never double-penalized in net_balance.
"""
import logging
import math
import re
from datetime import date, datetime
from typing import Any, Dict, Iterable, List, Optional, Tuple

logger = logging.getLogger(__name__)

FROM_SAVINGS_TAG = "动用储蓄"
SAVINGS_GOAL_TAG_PREFIX = "储蓄目标:"
_SAVINGS_GOAL_TAG_PREFIXES = ("储蓄目标:", "储蓄目标：")
FIXED_SAVINGS_TAG_PREFIX = "固定储蓄:"
_FIXED_SAVINGS_TAG_PREFIXES = ("固定储蓄:", "固定储蓄：")
_GENERIC_SAVINGS_NAMES = frozenset({"储蓄", "savings", "simpanan"})
_FROM_SAVINGS_ALIASES = frozenset({"动用储蓄", "from_savings"})
_TRANSFER_CATEGORIES = frozenset({"内部划转", "转账/充值", "自转", "互转"})
_TAG_SPLIT_RE = re.compile(r"[,，;\s]+")


def _row_get(row: Any, key: str, default: Any = None) -> Any:
    """Safely read a key from either a dict or a sqlite3.Row-like mapping."""
    if isinstance(row, dict):
        return row.get(key, default)
    try:
        return row[key]
    except (KeyError, IndexError, TypeError):
        return default


def is_from_savings_tag(tags: Optional[str]) -> bool:
    """Return True if tags contains '动用储蓄' or 'from_savings' (case-insensitive)."""
    if not tags:
        return False
    normalized = str(tags).strip()
    if not normalized:
        return False
    for raw_token in _TAG_SPLIT_RE.split(normalized):
        token = raw_token.strip().lstrip("#").lower()
        if token in _FROM_SAVINGS_ALIASES:
            return True
    return False


def is_tx_from_savings(
    tx_type: Optional[str],
    tags: Optional[str] = None,
    from_savings: Any = 0,
) -> bool:
    """Return True iff the transaction is an expense deducted from savings."""
    if (tx_type or "").strip().lower() != "expense":
        return False
    return bool(from_savings) or is_from_savings_tag(tags)


def _strip_goal_tag_prefix(token: str) -> Optional[str]:
    """If token starts with '储蓄目标:' (or full-width '储蓄目标：'), return the goal name."""
    cleaned = token.strip().lstrip("#").strip()
    for prefix in _SAVINGS_GOAL_TAG_PREFIXES:
        if cleaned.startswith(prefix):
            return cleaned[len(prefix):].strip()
    return None


def extract_savings_goal_name(tags: Optional[str]) -> Optional[str]:
    """Extract the linked savings goal name from a comma-separated tags string, or None."""
    if not tags:
        return None
    raw = str(tags).strip()
    if not raw:
        return None
    for part in re.split(r"[,，]+", raw):
        name = _strip_goal_tag_prefix(part)
        if name:
            return name
    return None


def _strip_fixed_savings_tag_prefix(token: str) -> Optional[str]:
    """If token starts with '固定储蓄:' (or full-width '固定储蓄：'), return the fixed savings name."""
    cleaned = token.strip().lstrip("#").strip()
    for prefix in _FIXED_SAVINGS_TAG_PREFIXES:
        if cleaned.startswith(prefix):
            return cleaned[len(prefix):].strip()
    return None


def extract_fixed_savings_name_from_tags(tags: Optional[str]) -> Optional[str]:
    """Extract the linked fixed savings name from a comma-separated tags string, or None."""
    if not tags:
        return None
    raw = str(tags).strip()
    if not raw:
        return None
    for part in re.split(r"[,，]+", raw):
        name = _strip_fixed_savings_tag_prefix(part)
        if name:
            return name
    return None


def toggle_from_savings_tag(
    tags: Optional[str],
    enabled: bool,
    goal_name: Optional[str] = None,
    fixed_savings_name: Optional[str] = None,
) -> str:
    """Add or remove '动用储蓄' (and optional '储蓄目标:<goal_name>' or '固定储蓄:<fixed_savings_name>') in a comma-separated tags string."""
    raw = str(tags or "").strip()
    existing = []
    if raw:
        for part in re.split(r"[,，]+", raw):
            cleaned = part.strip()
            if not cleaned:
                continue
            if cleaned.lstrip("#").lower() in _FROM_SAVINGS_ALIASES:
                continue
            if _strip_goal_tag_prefix(cleaned) is not None:
                continue
            if _strip_fixed_savings_tag_prefix(cleaned) is not None:
                continue
            existing.append(cleaned)
    if enabled:
        existing.append(FROM_SAVINGS_TAG)
        clean_fixed = str(fixed_savings_name or "").strip()
        clean_goal = str(goal_name or "").strip()
        if clean_fixed:
            existing.append(f"{FIXED_SAVINGS_TAG_PREFIX}{clean_fixed}")
        elif clean_goal:
            existing.append(f"{SAVINGS_GOAL_TAG_PREFIX}{clean_goal}")
    return ", ".join(existing)


def compute_monthly_summary(
    rows: Iterable[Any],
    exclude_transfer_categories: bool = False,
) -> Dict[str, float]:
    """
    Aggregate income, expense, savings, and net_balance for a set of transactions.

    When a transaction has type == 'expense' and is_from_savings_tag(tags) (or
    from_savings is truthy):
      - It stays in `expense`.
      - Its amount is subtracted from `savings`.
      - `net_balance = income - expense - savings` is therefore not double-penalized.
    """
    income = 0.0
    expense = 0.0
    regular_expense = 0.0
    from_savings_expense = 0.0
    savings_in = 0.0

    for row in rows:
        amt = float(_row_get(row, "amount", 0.0) or 0.0)
        tx_type = str(_row_get(row, "type", "") or "").strip().lower()
        category = str(_row_get(row, "category", "") or "").strip()

        if tx_type == "income":
            if exclude_transfer_categories and category in _TRANSFER_CATEGORIES:
                continue
            income += amt
        elif tx_type == "expense":
            if exclude_transfer_categories and category in _TRANSFER_CATEGORIES:
                continue
            expense += amt
            if is_tx_from_savings(
                tx_type,
                _row_get(row, "tags"),
                _row_get(row, "from_savings", 0),
            ):
                from_savings_expense += amt
            else:
                regular_expense += amt
        elif tx_type == "savings":
            savings_in += amt

    savings = savings_in - from_savings_expense
    net_balance = income - expense - savings

    return {
        "income": round(income, 2),
        "expense": round(expense, 2),
        "regular_expense": round(regular_expense, 2),
        "from_savings_expense": round(from_savings_expense, 2),
        "savings_in": round(savings_in, 2),
        "savings": round(savings, 2),
        "net_balance": round(net_balance, 2),
    }


# ---------------------------------------------------------------------------
# Savings Goals (储蓄目标罐 / 专项储蓄)
# ---------------------------------------------------------------------------

_ENSURED_SAVINGS_GOALS_TARGETS: set = set()


def mark_savings_goals_table_ready(target_key: Any) -> None:
    """Record that savings_goals DDL has already been initialized for target_key."""
    if target_key is not None:
        _ENSURED_SAVINGS_GOALS_TARGETS.add(target_key)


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
        logger.debug("Could not resolve savings_goals DB target key: %s", exc)
    return None


def _parse_finite_float(value: Any, error_msg: str) -> float:
    """Parse value as a finite float; reject NaN, +Infinity, -Infinity, and non-numbers."""
    try:
        num = float(value)
    except (TypeError, ValueError) as exc:
        raise ValueError(error_msg) from exc
    if not math.isfinite(num):
        raise ValueError(error_msg)
    return num


def ensure_savings_goals_table(db: Any) -> None:
    """Create the savings_goals table and user index if not already initialized for this DB."""
    if db is None:
        raise ValueError("Database connection is required")
    target_key = _get_db_target_key(db)
    if target_key is not None and target_key in _ENSURED_SAVINGS_GOALS_TARGETS:
        return
    db.execute(
        """
        CREATE TABLE IF NOT EXISTS savings_goals (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            user_id TEXT NOT NULL,
            name TEXT NOT NULL,
            target_amount REAL NOT NULL,
            current_amount REAL NOT NULL DEFAULT 0,
            emoji TEXT DEFAULT '🎯',
            deadline TEXT DEFAULT '',
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        )
        """
    )
    try:
        db.execute(
            "CREATE INDEX IF NOT EXISTS idx_savings_goals_user_id ON savings_goals(user_id)"
        )
    except Exception as exc:
        logger.debug("Could not create idx_savings_goals_user_id: %s", exc)
    if target_key is not None:
        _ENSURED_SAVINGS_GOALS_TARGETS.add(target_key)


def _serialize_savings_goal(row: Any) -> Dict[str, Any]:
    target = round(float(_row_get(row, "target_amount", 0.0) or 0.0), 2)
    current = round(max(0.0, float(_row_get(row, "current_amount", 0.0) or 0.0)), 2)
    progress_pct = round(min(100.0, (current / target) * 100.0), 1) if target > 0 else 0.0
    remaining = round(max(0.0, target - current), 2)
    return {
        "id": _row_get(row, "id"),
        "user_id": _row_get(row, "user_id"),
        "name": _row_get(row, "name", ""),
        "target_amount": target,
        "current_amount": current,
        "emoji": (_row_get(row, "emoji") or "🎯"),
        "deadline": (_row_get(row, "deadline") or ""),
        "progress_pct": progress_pct,
        "remaining_amount": remaining,
        "is_completed": bool(target > 0 and current >= target),
        "created_at": _row_get(row, "created_at", ""),
        "updated_at": _row_get(row, "updated_at", ""),
    }


def _bump_savings_goal_version(event_type: str, user_id: Any, goal_id: Optional[int], db: Any) -> None:
    try:
        from core.db import bump_data_version
        bump_data_version(
            event_type,
            {"user_id": user_id, "goal_id": goal_id},
            user_id=user_id,
            db=db,
        )
    except Exception as exc:
        logger.warning("Failed to bump data version for %s (goal %s): %s", event_type, goal_id, exc)


def list_savings_goals(user_id: int, db: Any) -> List[Dict[str, Any]]:
    """Return all savings goals belonging to user_id."""
    if db is None or not user_id:
        return []
    ensure_savings_goals_table(db)
    rows = db.execute(
        """
        SELECT id, user_id, name, target_amount, current_amount, emoji, deadline, created_at, updated_at
        FROM savings_goals
        WHERE user_id = ?
        ORDER BY id DESC
        """,
        (user_id,),
    ).fetchall()
    return [_serialize_savings_goal(r) for r in rows]


def create_savings_goal(
    user_id: int,
    name: str,
    target_amount: float,
    current_amount: float = 0.0,
    emoji: str = "🎯",
    deadline: str = "",
    db: Any = None,
) -> Dict[str, Any]:
    """Create a new savings goal and return the serialized goal dict."""
    if db is None or not user_id:
        raise ValueError("缺少数据库连接或用户信息")
    clean_name = str(name or "").strip()
    if not clean_name:
        raise ValueError("目标名称不能为空")
    target_val = round(_parse_finite_float(target_amount, "目标金额格式无效"), 2)
    if target_val <= 0:
        raise ValueError("目标金额必须大于 0")
    raw_current = 0.0 if current_amount in (None, "") else current_amount
    current_val = round(max(0.0, _parse_finite_float(raw_current, "当前已存金额格式无效")), 2)

    clean_emoji = (str(emoji or "🎯").strip() or "🎯")[:8]
    clean_deadline = str(deadline or "").strip()[:20]
    now_iso = datetime.now().isoformat()

    ensure_savings_goals_table(db)
    cur = db.execute(
        """
        INSERT INTO savings_goals (user_id, name, target_amount, current_amount, emoji, deadline, created_at, updated_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """,
        (user_id, clean_name, target_val, current_val, clean_emoji, clean_deadline, now_iso, now_iso),
    )
    goal_id = cur.lastrowid
    db.commit()
    _bump_savings_goal_version("savings_goal_created", user_id, goal_id, db)

    row = db.execute(
        """
        SELECT id, user_id, name, target_amount, current_amount, emoji, deadline, created_at, updated_at
        FROM savings_goals
        WHERE id = ? AND user_id = ?
        """,
        (goal_id, user_id),
    ).fetchone()
    return _serialize_savings_goal(row)


def update_savings_goal(
    user_id: int,
    goal_id: int,
    name: Optional[str] = None,
    target_amount: Optional[float] = None,
    current_amount: Optional[float] = None,
    emoji: Optional[str] = None,
    deadline: Optional[str] = None,
    db: Any = None,
) -> Optional[Dict[str, Any]]:
    """Update an existing savings goal. Returns None if not found."""
    if db is None or not user_id:
        raise ValueError("缺少数据库连接或用户信息")
    ensure_savings_goals_table(db)
    existing = db.execute(
        """
        SELECT id, user_id, name, target_amount, current_amount, emoji, deadline, created_at, updated_at
        FROM savings_goals
        WHERE id = ? AND user_id = ?
        """,
        (goal_id, user_id),
    ).fetchone()
    if not existing:
        return None

    new_name = existing["name"] if name is None else str(name).strip()
    if not new_name:
        raise ValueError("目标名称不能为空")

    if target_amount is None:
        new_target = float(existing["target_amount"])
    else:
        new_target = round(_parse_finite_float(target_amount, "目标金额格式无效"), 2)
        if new_target <= 0:
            raise ValueError("目标金额必须大于 0")

    if current_amount is None:
        new_current = float(existing["current_amount"])
    else:
        new_current = round(max(0.0, _parse_finite_float(current_amount, "当前已存金额格式无效")), 2)

    new_emoji = existing["emoji"] if emoji is None else ((str(emoji).strip() or "🎯")[:8])
    new_deadline = existing["deadline"] if deadline is None else str(deadline).strip()[:20]
    now_iso = datetime.now().isoformat()

    db.execute(
        """
        UPDATE savings_goals
        SET name = ?, target_amount = ?, current_amount = ?, emoji = ?, deadline = ?, updated_at = ?
        WHERE id = ? AND user_id = ?
        """,
        (new_name, new_target, new_current, new_emoji, new_deadline, now_iso, goal_id, user_id),
    )
    db.commit()
    _bump_savings_goal_version("savings_goal_updated", user_id, goal_id, db)

    row = db.execute(
        """
        SELECT id, user_id, name, target_amount, current_amount, emoji, deadline, created_at, updated_at
        FROM savings_goals
        WHERE id = ? AND user_id = ?
        """,
        (goal_id, user_id),
    ).fetchone()
    return _serialize_savings_goal(row)


def delete_savings_goal(user_id: int, goal_id: int, db: Any) -> bool:
    """Delete a savings goal belonging to user_id. Returns True if deleted."""
    if db is None or not user_id:
        return False
    ensure_savings_goals_table(db)
    cur = db.execute(
        "DELETE FROM savings_goals WHERE id = ? AND user_id = ?",
        (goal_id, user_id),
    )
    db.commit()
    deleted = cur.rowcount > 0
    if deleted:
        _bump_savings_goal_version("savings_goal_deleted", user_id, goal_id, db)
    return deleted


def adjust_savings_goal(user_id: int, goal_id: int, delta: float, db: Any) -> Optional[Dict[str, Any]]:
    """Deposit (delta > 0) or withdraw (delta < 0) from a savings goal, clamped >= 0."""
    if db is None or not user_id:
        raise ValueError("缺少数据库连接或用户信息")
    delta_val = _parse_finite_float(delta, "调整金额格式无效")

    ensure_savings_goals_table(db)
    existing = db.execute(
        """
        SELECT id, user_id, name, target_amount, current_amount, emoji, deadline, created_at, updated_at
        FROM savings_goals
        WHERE id = ? AND user_id = ?
        """,
        (goal_id, user_id),
    ).fetchone()
    if not existing:
        return None

    old_amount = float(existing["current_amount"] or 0.0)
    new_amount = round(max(0.0, old_amount + delta_val), 2)
    now_iso = datetime.now().isoformat()

    db.execute(
        "UPDATE savings_goals SET current_amount = ?, updated_at = ? WHERE id = ? AND user_id = ?",
        (new_amount, now_iso, goal_id, user_id),
    )
    db.commit()
    _bump_savings_goal_version("savings_goal_adjusted", user_id, goal_id, db)

    row = db.execute(
        """
        SELECT id, user_id, name, target_amount, current_amount, emoji, deadline, created_at, updated_at
        FROM savings_goals
        WHERE id = ? AND user_id = ?
        """,
        (goal_id, user_id),
    ).fetchone()
    result = _serialize_savings_goal(row)
    result["applied_delta"] = round(new_amount - old_amount, 2)
    return result


def adjust_savings_goal_with_transaction(
    user_id: int,
    goal_id: int,
    delta: float,
    record_tx: bool = False,
    tx_date: Optional[str] = None,
    note: Optional[str] = None,
    account_id: Optional[int] = None,
    db: Any = None,
) -> Optional[Dict[str, Any]]:
    """
    Atomically adjust a savings goal balance and optionally record a linked ledger transaction:
      - Deposit (delta > 0): creates a `savings` transaction.
      - Withdrawal (delta < 0): creates an `expense` transaction tagged with `动用储蓄` (from_savings=1).
    """
    if db is None or not user_id:
        raise ValueError("缺少数据库连接或用户信息")
    delta_val = _parse_finite_float(delta, "调整金额格式无效")

    if account_id is not None:
        acc_row = db.execute(
            "SELECT id FROM accounts WHERE id = ? AND user_id = ? AND is_active = 1",
            (account_id, user_id),
        ).fetchone()
        if not acc_row:
            raise ValueError("所选账户不存在或无权访问")

    ensure_savings_goals_table(db)
    existing = db.execute(
        """
        SELECT id, user_id, name, target_amount, current_amount, emoji, deadline, created_at, updated_at
        FROM savings_goals
        WHERE id = ? AND user_id = ?
        """,
        (goal_id, user_id),
    ).fetchone()
    if not existing:
        return None

    old_amount = float(existing["current_amount"] or 0.0)
    new_amount = round(max(0.0, old_amount + delta_val), 2)
    applied_delta = round(new_amount - old_amount, 2)
    now_iso = datetime.now().isoformat()
    tx_id = None

    try:
        db.execute(
            "UPDATE savings_goals SET current_amount = ?, updated_at = ? WHERE id = ? AND user_id = ?",
            (new_amount, now_iso, goal_id, user_id),
        )

        if record_tx and applied_delta != 0.0:
            eff_date = (str(tx_date).strip() if tx_date else "") or date.today().isoformat()
            tx_amount = round(abs(applied_delta), 2)
            goal_tag = f"savings_goal:{goal_id}"
            goal_name = existing["name"]

            if applied_delta > 0:
                tx_type = "savings"
                tx_category = "心愿基金"
                tx_note = (str(note).strip() if note else "") or f"存入储蓄目标：{goal_name}"
                tx_tags = goal_tag
                from_savings = 0
                from_savings_category = None
            else:
                tx_type = "expense"
                tx_category = "其他"
                tx_note = (str(note).strip() if note else "") or f"支取储蓄目标：{goal_name}"
                tx_tags = toggle_from_savings_tag(goal_tag, True)
                from_savings = 1
                from_savings_category = goal_name

            cur = db.execute(
                """
                INSERT INTO transactions (
                    user_id, date, type, group_name, category, amount, note,
                    source, created_at, tags, account_id, from_savings, from_savings_category
                )
                VALUES (?, ?, ?, NULL, ?, ?, ?, 'manual', ?, ?, ?, ?, ?)
                """,
                (
                    user_id,
                    eff_date,
                    tx_type,
                    tx_category,
                    tx_amount,
                    tx_note,
                    now_iso,
                    tx_tags,
                    account_id,
                    from_savings,
                    from_savings_category,
                ),
            )
            tx_id = cur.lastrowid

        db.commit()
    except Exception:
        try:
            db.rollback()
        except Exception as rb_exc:
            logger.debug("Rollback failed during adjust_savings_goal_with_transaction: %s", rb_exc)
        raise

    event_type = "savings_goal_tx_recorded" if tx_id is not None else "savings_goal_adjusted"
    _bump_savings_goal_version(event_type, user_id, goal_id, db)

    row = db.execute(
        """
        SELECT id, user_id, name, target_amount, current_amount, emoji, deadline, created_at, updated_at
        FROM savings_goals
        WHERE id = ? AND user_id = ?
        """,
        (goal_id, user_id),
    ).fetchone()
    goal = _serialize_savings_goal(row)
    goal["applied_delta"] = applied_delta
    return {"goal": goal, "transaction_id": tx_id}


def _parse_optional_goal_id(raw_id: Any) -> Optional[int]:
    if raw_id is None or raw_id == "" or isinstance(raw_id, bool):
        return None
    try:
        parsed = int(raw_id)
        return parsed if parsed > 0 else None
    except (TypeError, ValueError):
        return None


def set_savings_goal_tag(tags: Optional[str], goal_name: Optional[str]) -> str:
    """Replace any existing '储蓄目标:*' tag with '储蓄目标:<goal_name>' (or strip it if empty)."""
    raw = str(tags or "").strip()
    existing = []
    if raw:
        for part in re.split(r"[,，]+", raw):
            cleaned = part.strip()
            if not cleaned:
                continue
            if _strip_goal_tag_prefix(cleaned) is not None:
                continue
            existing.append(cleaned)
    clean_goal = str(goal_name or "").strip()
    if clean_goal:
        existing.append(f"{SAVINGS_GOAL_TAG_PREFIX}{clean_goal}")
    return ", ".join(existing)


def get_savings_goal_name_by_id(user_id: Any, goal_id: Any, db: Any) -> Optional[str]:
    """Return the savings goal's name if goal_id belongs to user_id, else None."""
    if db is None or not user_id:
        return None
    parsed_id = _parse_optional_goal_id(goal_id)
    if parsed_id is None:
        return None
    ensure_savings_goals_table(db)
    row = db.execute(
        "SELECT name FROM savings_goals WHERE id = ? AND user_id = ?",
        (parsed_id, user_id),
    ).fetchone()
    if not row:
        return None
    name = str(_row_get(row, "name", "") or "").strip()
    return name or None


def apply_savings_goal_link_for_transaction(
    user_id: Any,
    tx_type: str,
    amount: float,
    goal_id: Any,
    db: Any,
) -> Optional[str]:
    """
    Validate goal_id ownership and finite amount, then adjust the linked savings goal
    balance within the caller's active DB transaction (does NOT call db.commit()):
      - tx_type == 'expense': deducts amount, clamped >= 0.0
      - tx_type == 'savings': adds amount
    Returns the goal's name so the caller can embed '储蓄目标:<name>' in tags, or None
    if goal_id is empty, invalid, not owned by user_id, or tx_type is unsupported.
    """
    if db is None or not user_id:
        return None
    parsed_id = _parse_optional_goal_id(goal_id)
    if parsed_id is None:
        return None

    clean_type = str(tx_type or "").strip().lower()
    if clean_type not in ("expense", "savings"):
        return None

    try:
        amt_val = float(amount)
    except (TypeError, ValueError):
        return None
    if not math.isfinite(amt_val) or amt_val <= 0:
        return None

    ensure_savings_goals_table(db)
    row = db.execute(
        "SELECT id, name, current_amount FROM savings_goals WHERE id = ? AND user_id = ?",
        (parsed_id, user_id),
    ).fetchone()
    if not row:
        return None

    old_amount = float(_row_get(row, "current_amount", 0.0) or 0.0)
    if clean_type == "expense":
        new_amount = round(max(0.0, old_amount - amt_val), 2)
    else:
        new_amount = round(max(0.0, old_amount + amt_val), 2)

    now_iso = datetime.now().isoformat()
    db.execute(
        "UPDATE savings_goals SET current_amount = ?, updated_at = ? WHERE id = ? AND user_id = ?",
        (new_amount, now_iso, parsed_id, user_id),
    )
    goal_name = str(_row_get(row, "name", "") or "").strip()
    return goal_name or None


def _tx_savings_goal_delta(
    tx_type: Any,
    amount: Any,
    from_savings: Any,
    tags: Any,
) -> Tuple[Optional[str], float]:
    """
    Return (goal_name, signed_delta) representing a transaction's effect on
    its linked savings goal's `current_amount`:
      - expense with from_savings + 储蓄目标:<name> (and no 固定储蓄:*): (name, -amount)
      - savings with 储蓄目标:<name>: (name, +amount)
      - otherwise: (None, 0.0)
    """
    clean_type = str(tx_type or "").strip().lower()
    if clean_type not in ("expense", "savings"):
        return None, 0.0

    try:
        amt_val = float(amount or 0.0)
    except (TypeError, ValueError):
        return None, 0.0
    if not math.isfinite(amt_val) or amt_val <= 0:
        return None, 0.0

    if clean_type == "expense":
        if not is_tx_from_savings(clean_type, tags, from_savings):
            return None, 0.0
        if extract_fixed_savings_name_from_tags(tags):
            return None, 0.0
        goal_name = extract_savings_goal_name(tags)
        if not goal_name:
            return None, 0.0
        return goal_name, -amt_val

    goal_name = extract_savings_goal_name(tags)
    if not goal_name:
        return None, 0.0
    return goal_name, amt_val


def adjust_savings_goal_balance_by_name(
    user_id: Any,
    goal_name: Optional[str],
    delta: float,
    db: Any,
) -> bool:
    """
    Adjust a savings goal's `current_amount` by `delta` (clamped >= 0.0) within
    the caller's active DB transaction (does NOT call db.commit()).
    """
    if db is None or not user_id or not goal_name:
        return False
    if not math.isfinite(delta) or abs(delta) < 1e-9:
        return False
    clean_name = str(goal_name).strip()
    if not clean_name:
        return False

    ensure_savings_goals_table(db)
    rows = db.execute(
        "SELECT id, name, current_amount FROM savings_goals WHERE user_id = ?",
        (user_id,),
    ).fetchall()
    norm = clean_name.casefold()
    target_row = None
    for row in rows:
        if str(_row_get(row, "name", "") or "").strip().casefold() == norm:
            target_row = row
            break
    if target_row is None:
        return False

    old_val = float(_row_get(target_row, "current_amount", 0.0) or 0.0)
    new_val = round(max(0.0, old_val + delta), 2)
    now_iso = datetime.now().isoformat()
    db.execute(
        "UPDATE savings_goals SET current_amount = ?, updated_at = ? WHERE id = ? AND user_id = ?",
        (new_val, now_iso, int(target_row["id"]), user_id),
    )
    return True


def reconcile_savings_goal_for_transaction_edit(
    user_id: Any,
    old_tx: Any,
    new_tx: Dict[str, Any],
    db: Any,
) -> None:
    """
    Refund/deduct `savings_goals.current_amount` when editing a transaction's
    type, amount, from_savings flag, or linked savings target (within caller's
    active DB transaction).
    """
    if db is None or not user_id or old_tx is None:
        return

    old_goal, old_effect = _tx_savings_goal_delta(
        _row_get(old_tx, "type"),
        _row_get(old_tx, "amount"),
        _row_get(old_tx, "from_savings", 0),
        _row_get(old_tx, "tags"),
    )
    new_goal, new_effect = _tx_savings_goal_delta(
        new_tx.get("type"),
        new_tx.get("amount"),
        new_tx.get("from_savings", 0),
        new_tx.get("tags"),
    )

    if old_goal and new_goal and old_goal.casefold() == new_goal.casefold():
        net_delta = new_effect - old_effect
        if abs(net_delta) >= 1e-9:
            adjust_savings_goal_balance_by_name(user_id, new_goal, net_delta, db)
        return

    if old_goal and abs(old_effect) >= 1e-9:
        adjust_savings_goal_balance_by_name(user_id, old_goal, -old_effect, db)
    if new_goal and abs(new_effect) >= 1e-9:
        adjust_savings_goal_balance_by_name(user_id, new_goal, new_effect, db)


def reverse_savings_goal_for_transaction_delete(
    user_id: Any,
    tx: Any,
    db: Any,
) -> None:
    """
    Reverse a transaction's `savings_goals.current_amount` effect when the
    transaction is soft-deleted (within caller's active DB transaction).
    """
    if db is None or not user_id or tx is None:
        return

    old_goal, old_effect = _tx_savings_goal_delta(
        _row_get(tx, "type"),
        _row_get(tx, "amount"),
        _row_get(tx, "from_savings", 0),
        _row_get(tx, "tags"),
    )
    if old_goal and abs(old_effect) >= 1e-9:
        adjust_savings_goal_balance_by_name(user_id, old_goal, -old_effect, db)


def sync_savings_goals(
    user_id: int,
    incoming_goals: Any,
    db: Any,
) -> List[Dict[str, Any]]:
    """
    Idempotently merge incoming savings goals for user_id by `id` or normalized `name`.

    - Validates all finite amounts via `_parse_finite_float` before mutating the DB.
    - Strictly scoped to `user_id` (foreign IDs are ignored and never mutated).
    - Commits atomically, bumps `data_version`, and returns the authoritative list.
    """
    if db is None or not user_id:
        raise ValueError("缺少数据库连接或用户信息")
    if incoming_goals is None:
        raw_items: List[Any] = []
    elif isinstance(incoming_goals, (list, tuple)):
        raw_items = list(incoming_goals)
    else:
        raise ValueError("储蓄目标列表格式无效")

    validated_items: List[Dict[str, Any]] = []
    for item in raw_items:
        if not isinstance(item, dict):
            raise ValueError("储蓄目标条目格式无效")

        clean_name = str(item.get("name") or "").strip()
        if not clean_name:
            raise ValueError("目标名称不能为空")

        target_val = round(_parse_finite_float(item.get("target_amount"), "目标金额格式无效"), 2)
        if target_val <= 0:
            raise ValueError("目标金额必须大于 0")

        raw_current = item.get("current_amount", 0.0)
        if raw_current in (None, ""):
            raw_current = 0.0
        current_val = round(max(0.0, _parse_finite_float(raw_current, "当前已存金额格式无效")), 2)

        clean_emoji = (str(item.get("emoji") or "🎯").strip() or "🎯")[:8]
        clean_deadline = str(item.get("deadline") or "").strip()[:20]
        incoming_id = _parse_optional_goal_id(item.get("id"))

        validated_items.append({
            "id": incoming_id,
            "name": clean_name,
            "norm_name": clean_name.casefold(),
            "target_amount": target_val,
            "current_amount": current_val,
            "emoji": clean_emoji,
            "deadline": clean_deadline,
        })

    ensure_savings_goals_table(db)
    existing_rows = db.execute(
        """
        SELECT id, user_id, name, target_amount, current_amount, emoji, deadline, created_at, updated_at
        FROM savings_goals
        WHERE user_id = ?
        """,
        (user_id,),
    ).fetchall()

    existing_by_id: Dict[int, Dict[str, Any]] = {}
    existing_by_norm_name: Dict[str, Dict[str, Any]] = {}
    for row in existing_rows:
        entry = {
            "id": int(row["id"]),
            "norm_name": str(row["name"] or "").strip().casefold(),
        }
        existing_by_id[entry["id"]] = entry
        if entry["norm_name"] and entry["norm_name"] not in existing_by_norm_name:
            existing_by_norm_name[entry["norm_name"]] = entry

    now_iso = datetime.now().isoformat()
    mutated = False

    try:
        for item in validated_items:
            matched = None
            if item["id"] is not None and item["id"] in existing_by_id:
                matched = existing_by_id[item["id"]]
            elif item["norm_name"] in existing_by_norm_name:
                matched = existing_by_norm_name[item["norm_name"]]

            if matched is not None:
                goal_id = matched["id"]
                old_norm_name = matched["norm_name"]
                db.execute(
                    """
                    UPDATE savings_goals
                    SET name = ?, target_amount = ?, current_amount = ?, emoji = ?, deadline = ?, updated_at = ?
                    WHERE id = ? AND user_id = ?
                    """,
                    (
                        item["name"],
                        item["target_amount"],
                        item["current_amount"],
                        item["emoji"],
                        item["deadline"],
                        now_iso,
                        goal_id,
                        user_id,
                    ),
                )
                if old_norm_name != item["norm_name"]:
                    if existing_by_norm_name.get(old_norm_name) is matched:
                        existing_by_norm_name.pop(old_norm_name, None)
                    matched["norm_name"] = item["norm_name"]
                    existing_by_norm_name[item["norm_name"]] = matched
                mutated = True
            else:
                cur = db.execute(
                    """
                    INSERT INTO savings_goals (user_id, name, target_amount, current_amount, emoji, deadline, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        user_id,
                        item["name"],
                        item["target_amount"],
                        item["current_amount"],
                        item["emoji"],
                        item["deadline"],
                        now_iso,
                        now_iso,
                    ),
                )
                new_id = int(cur.lastrowid)
                new_entry = {"id": new_id, "norm_name": item["norm_name"]}
                existing_by_id[new_id] = new_entry
                existing_by_norm_name[item["norm_name"]] = new_entry
                mutated = True

        db.commit()
    except Exception:
        try:
            db.rollback()
        except Exception as rb_exc:
            logger.debug("Rollback failed during sync_savings_goals: %s", rb_exc)
        raise

    if mutated:
        _bump_savings_goal_version("savings_goals_synced", user_id, None, db)

    return list_savings_goals(user_id=user_id, db=db)


# ---------------------------------------------------------------------------
# Fixed Savings Balances (固定储蓄可用余额)
# ---------------------------------------------------------------------------

def get_fixed_savings_balances(user_id: int, db: Any = None) -> List[Dict[str, Any]]:
    """
    Compute cumulative deposited, deducted, and available_balance for each active
    fixed savings recurring rule belonging to user_id.
    """
    if db is None or not user_id:
        return []

    try:
        rule_rows = db.execute(
            """
            SELECT id, category, amount, day_of_month, note, account_id
            FROM recurring_rules
            WHERE user_id = ? AND type = 'savings' AND is_active = 1
            ORDER BY day_of_month ASC, id ASC
            """,
            (str(user_id),),
        ).fetchall()
    except Exception as exc:
        logger.warning("Failed to query recurring_rules for fixed savings balances: %s", exc)
        return []

    if not rule_rows:
        return []

    items: List[Dict[str, Any]] = []
    for r in rule_rows:
        raw_cat = str(_row_get(r, "category", "") or "").strip()
        note_part = str(_row_get(r, "note", "") or "").strip()
        category = raw_cat or "储蓄"
        name = category if not note_part else f"{category} - {note_part}"
        items.append({
            "id": _row_get(r, "id"),
            "name": name,
            "name_lower": name.lower(),
            "note_lower": note_part.lower(),
            "category": category,
            "category_lower": category.lower(),
            "monthly_amount": round(float(_row_get(r, "amount", 0.0) or 0.0), 2),
            "deposited": 0.0,
            "deducted": 0.0,
            "day_of_month": _row_get(r, "day_of_month") or 1,
            "account_id": _row_get(r, "account_id"),
        })

    items_by_len = sorted(items, key=lambda x: len(x["name"]), reverse=True)

    try:
        tx_rows = db.execute(
            """
            SELECT type, category, amount, note, tags, source, COALESCE(from_savings, 0) AS from_savings
            FROM transactions
            WHERE user_id = ? AND deleted_at IS NULL AND type IN ('savings', 'expense')
            """,
            (str(user_id),),
        ).fetchall()
    except Exception as exc:
        logger.warning("Failed to query transactions for fixed savings balances: %s", exc)
        tx_rows = []

    for tx in tx_rows:
        tx_type = str(_row_get(tx, "type", "") or "").strip().lower()
        amt = float(_row_get(tx, "amount", 0.0) or 0.0)
        if not math.isfinite(amt) or amt <= 0:
            continue
        tx_tags = str(_row_get(tx, "tags", "") or "")
        tx_tags_lower = tx_tags.lower()
        tx_note_lower = str(_row_get(tx, "note", "") or "").strip().lower()
        tx_cat_lower = (str(_row_get(tx, "category", "") or "").strip() or "储蓄").lower()
        tx_source_lower = str(_row_get(tx, "source", "") or "").strip().lower()
        tagged_fixed_name = extract_fixed_savings_name_from_tags(tx_tags)
        tagged_fixed_lower = tagged_fixed_name.lower() if tagged_fixed_name else ""

        if tx_type == "savings":
            matched_item = None
            # 1) Explicit 固定储蓄:<name> tag
            if tagged_fixed_lower:
                for item in items_by_len:
                    if item["name_lower"] == tagged_fixed_lower:
                        matched_item = item
                        break
            # 2) #fixed_savings tag + note or category match
            if matched_item is None and "#fixed_savings" in tx_tags_lower:
                for item in items_by_len:
                    if (
                        (item["name_lower"] and item["name_lower"] in tx_note_lower)
                        or (item["note_lower"] and item["note_lower"] in tx_note_lower)
                    ):
                        matched_item = item
                        break
                if matched_item is None:
                    for item in items_by_len:
                        if item["category_lower"] == tx_cat_lower and (
                            (item["note_lower"] and item["note_lower"] in tx_note_lower)
                            or (not item["note_lower"] and not tx_note_lower)
                        ):
                            matched_item = item
                            break
            # 3) tx.category == rule.category + matching note (including empty note when source='recurring')
            if matched_item is None:
                for item in items_by_len:
                    if item["category_lower"] != tx_cat_lower:
                        continue
                    if item["note_lower"]:
                        if tx_note_lower == item["note_lower"]:
                            matched_item = item
                            break
                    elif tx_source_lower == "recurring" and not tx_note_lower:
                        matched_item = item
                        break
            # 4) Fallback: non-generic fixed savings name in note
            if matched_item is None:
                for item in items_by_len:
                    if (
                        item["name_lower"]
                        and item["name_lower"] not in _GENERIC_SAVINGS_NAMES
                        and item["name_lower"] in tx_note_lower
                    ):
                        matched_item = item
                        break
            if matched_item is not None:
                matched_item["deposited"] += amt
        elif tx_type == "expense":
            if is_tx_from_savings(tx_type, tx_tags, _row_get(tx, "from_savings", 0)) and tagged_fixed_lower:
                for item in items_by_len:
                    if item["name_lower"] == tagged_fixed_lower:
                        item["deducted"] += amt
                        break

    return [
        {
            "id": item["id"],
            "name": item["name"],
            "category": item["category"],
            "monthly_amount": item["monthly_amount"],
            "deposited": round(item["deposited"], 2),
            "deducted": round(item["deducted"], 2),
            "available_balance": round(item["deposited"] - item["deducted"], 2),
            "day_of_month": item["day_of_month"],
            "account_id": item["account_id"],
        }
        for item in items
    ]
