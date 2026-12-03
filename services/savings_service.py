"""
Savings deduction helpers and monthly summary aggregation.

Shared across Web blueprints and Native API services so that expenses tagged
with '动用储蓄' (or 'from_savings', case-insensitive) are counted in expense,
subtracted from savings, and never double-penalized in net_balance.
"""
import re
from typing import Any, Dict, Iterable, Optional

FROM_SAVINGS_TAG = "动用储蓄"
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


def toggle_from_savings_tag(tags: Optional[str], enabled: bool) -> str:
    """Add or remove '动用储蓄' in a comma-separated tags string without clobbering other tags."""
    raw = str(tags or "").strip()
    existing = []
    if raw:
        for part in re.split(r"[,，]+", raw):
            cleaned = part.strip()
            if not cleaned:
                continue
            if cleaned.lstrip("#").lower() in _FROM_SAVINGS_ALIASES:
                continue
            existing.append(cleaned)
    if enabled:
        existing.append(FROM_SAVINGS_TAG)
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
