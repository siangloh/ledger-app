"""Unit and integration tests for Expense Deducting from Savings (支出动用储蓄)."""
import sqlite3

from services.native_api_service import get_native_overview_summary
from services.savings_service import (
    compute_monthly_summary,
    is_from_savings_tag,
    is_tx_from_savings,
    toggle_from_savings_tag,
)


def test_is_from_savings_tag_variants():
    assert is_from_savings_tag("动用储蓄") is True
    assert is_from_savings_tag("旅游, 动用储蓄") is True
    assert is_from_savings_tag("旅游，动用储蓄") is True
    assert is_from_savings_tag("#动用储蓄") is True
    assert is_from_savings_tag("from_savings") is True
    assert is_from_savings_tag("FROM_SAVINGS") is True
    assert is_from_savings_tag("travel, From_Savings, urgent") is True

    assert is_from_savings_tag("") is False
    assert is_from_savings_tag(None) is False
    assert is_from_savings_tag("外食, 聚餐") is False
    assert is_from_savings_tag("not_from_savings") is False


def test_toggle_from_savings_tag_preserves_other_tags():
    assert toggle_from_savings_tag("", True) == "动用储蓄"
    assert toggle_from_savings_tag("旅游, 聚餐", True) == "旅游, 聚餐, 动用储蓄"
    assert toggle_from_savings_tag("旅游, 动用储蓄, 聚餐", True) == "旅游, 聚餐, 动用储蓄"
    assert toggle_from_savings_tag("旅游, 动用储蓄, 聚餐", False) == "旅游, 聚餐"
    assert toggle_from_savings_tag("travel, FROM_SAVINGS", False) == "travel"
    assert toggle_from_savings_tag("动用储蓄", False) == ""


def test_compute_monthly_summary_deducts_from_savings_without_double_penalty():
    rows = [
        {"type": "income", "amount": 5000.0, "tags": ""},
        {"type": "savings", "amount": 1000.0, "tags": ""},
        {"type": "expense", "amount": 1500.0, "tags": "日常"},
        {"type": "expense", "amount": 300.0, "tags": "旅游, 动用储蓄"},
        {"type": "expense", "amount": 200.0, "tags": "FROM_SAVINGS"},
    ]
    summary = compute_monthly_summary(rows)

    assert summary["income"] == 5000.0
    assert summary["expense"] == 2000.0
    assert summary["regular_expense"] == 1500.0
    assert summary["from_savings_expense"] == 500.0
    assert summary["savings_in"] == 1000.0
    assert summary["savings"] == 500.0
    # net_balance = income - expense - savings = 5000 - 2000 - 500 = 2500
    assert summary["net_balance"] == 2500.0


def test_is_tx_from_savings_only_applies_to_expense():
    assert is_tx_from_savings("expense", "动用储蓄", 0) is True
    assert is_tx_from_savings("expense", "from_savings", 0) is True
    assert is_tx_from_savings("expense", "", 1) is True
    assert is_tx_from_savings("income", "动用储蓄", 1) is False
    assert is_tx_from_savings("savings", "动用储蓄", 1) is False


def test_native_overview_summary_handles_from_savings_tag(flask_app, admin_user_id):
    db = sqlite3.connect(flask_app.DB_PATH)
    db.row_factory = sqlite3.Row
    try:
        db.execute("DELETE FROM transactions WHERE user_id = ? AND date LIKE '2026-08-%'", (admin_user_id,))
        db.execute(
            "INSERT INTO transactions (user_id, date, type, category, amount, note, source, created_at, tags, from_savings) "
            "VALUES (?, '2026-08-01', 'income', '工资', 5000.0, 'Salary', 'manual', '2026-08-01T09:00:00', '', 0)",
            (admin_user_id,),
        )
        db.execute(
            "INSERT INTO transactions (user_id, date, type, category, amount, note, source, created_at, tags, from_savings) "
            "VALUES (?, '2026-08-02', 'savings', '应急金', 1000.0, 'Save', 'manual', '2026-08-02T09:00:00', '', 0)",
            (admin_user_id,),
        )
        db.execute(
            "INSERT INTO transactions (user_id, date, type, category, amount, note, source, created_at, tags, from_savings) "
            "VALUES (?, '2026-08-05', 'expense', '餐饮', 1500.0, 'Food', 'manual', '2026-08-05T09:00:00', '日常', 0)",
            (admin_user_id,),
        )
        # Tagged with 动用储蓄 while from_savings column is 0 (e.g. synced from mobile)
        db.execute(
            "INSERT INTO transactions (user_id, date, type, category, amount, note, source, created_at, tags, from_savings) "
            "VALUES (?, '2026-08-10', 'expense', '旅游', 300.0, 'Trip', 'manual', '2026-08-10T09:00:00', '旅游, 动用储蓄', 0)",
            (admin_user_id,),
        )
        db.commit()

        from core.db import bump_data_version
        bump_data_version("test_savings_deduct", user_id=admin_user_id, db=db)

        res = get_native_overview_summary(
            user_id=admin_user_id,
            period="month",
            selected_month="2026-08",
            db=db,
        )
        assert res["ok"] is True
        assert res["income_amount"] == 5000.0
        assert res["expense_amount"] == 1800.0
        assert res["savings_amount"] == 700.0
        assert res["from_savings_expense"] == 300.0
        assert res["net_balance"] == 2500.0

        trip_tx = next(t for t in res["recent_transactions"] if t["note"] == "Trip")
        assert trip_tx["is_from_savings"] is True
    finally:
        db.execute("DELETE FROM transactions WHERE user_id = ? AND date LIKE '2026-08-%'", (admin_user_id,))
        db.commit()
        db.close()


def test_web_overview_and_records_ui_with_from_savings_tag(flask_app, logged_in_client, admin_user_id):
    db = sqlite3.connect(flask_app.DB_PATH)
    db.row_factory = sqlite3.Row
    try:
        db.execute("DELETE FROM transactions WHERE user_id = ? AND date LIKE '2026-09-%'", (admin_user_id,))
        db.execute(
            "INSERT INTO transactions (user_id, date, type, group_name, category, amount, note, source, created_at, tags, from_savings) "
            "VALUES (?, '2026-09-01', 'income', 'main', '工资', 5000.0, 'Salary', 'manual', '2026-09-01T09:00:00', '', 0)",
            (admin_user_id,),
        )
        db.execute(
            "INSERT INTO transactions (user_id, date, type, category, amount, note, source, created_at, tags, from_savings) "
            "VALUES (?, '2026-09-02', 'savings', '应急金', 1000.0, 'Deposit', 'manual', '2026-09-02T09:00:00', '', 0)",
            (admin_user_id,),
        )
        db.execute(
            "INSERT INTO transactions (user_id, date, type, category, amount, note, source, created_at, tags, from_savings) "
            "VALUES (?, '2026-09-03', 'expense', '餐饮', 1500.0, 'Meals', 'manual', '2026-09-03T09:00:00', '', 0)",
            (admin_user_id,),
        )
        db.commit()

        # Add an expense tagged with 动用储蓄 via Web endpoint
        add_resp = logged_in_client.post(
            "/transactions/add",
            data={
                "type": "expense",
                "date": "2026-09-06",
                "category": "医疗",
                "amount": "300",
                "note": "Clinic",
                "tags": "健康, 动用储蓄",
            },
            headers={"X-Requested-With": "XMLHttpRequest", "Accept": "application/json"},
        )
        assert add_resp.status_code == 200
        add_json = add_resp.get_json()
        assert add_json["ok"] is True
        assert add_json["transaction"]["from_savings"] == 1
        tx_id = add_json["transaction"]["id"]

        # Verify /api/overview aggregation for 2026-09
        ov_resp = logged_in_client.get("/api/overview?range=custom&start=2026-09-01&end=2026-09-30")
        assert ov_resp.status_code == 200
        ov = ov_resp.get_json()
        assert ov["ok"] is True
        assert ov["metrics"]["total_income"] == 5000.0
        assert ov["metrics"]["total_expense"] == 1800.0
        assert ov["metrics"]["total_savings"] == 700.0
        assert ov["metrics"]["net_savings"] == 2500.0
        assert ov["trend"][0]["balance"] == 2500.0

        # Verify /records renders the subtle 动用储蓄 badge pill
        rec_resp = logged_in_client.get("/records?start=2026-09-01&end=2026-09-30")
        assert rec_resp.status_code == 200
        html = rec_resp.get_data(as_text=True)
        assert "from-savings-badge" in html
        assert "动用储蓄" in html

        # Verify /records/<id>/edit pre-checks the 「从储蓄中扣除」 checkbox
        edit_resp = logged_in_client.get(f"/records/{tx_id}/edit")
        assert edit_resp.status_code == 200
        edit_html = edit_resp.get_data(as_text=True)
        assert 'id="fromSavingsCheckbox"' in edit_html
        assert "从储蓄中扣除" in edit_html
    finally:
        db.execute("DELETE FROM transactions WHERE user_id = ? AND date LIKE '2026-09-%'", (admin_user_id,))
        db.commit()
        db.close()
