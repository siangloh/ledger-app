"""Unit and integration tests for Fixed Savings balance calculation and tag helpers."""
import sqlite3

from core.utils import generate_due_recurring
from services.native_api_service import (
    add_native_transaction,
    delete_native_transaction,
    get_native_overview_summary,
    get_native_tools_summary,
    get_native_transactions_list,
    update_native_transaction_full,
)
from services.savings_service import (
    FIXED_SAVINGS_TAG_PREFIX,
    create_savings_goal,
    extract_fixed_savings_name_from_tags,
    get_fixed_savings_balances,
    toggle_from_savings_tag,
)


def _create_in_memory_db() -> sqlite3.Connection:
    db = sqlite3.connect(":memory:")
    db.row_factory = sqlite3.Row
    db.execute(
        """
        CREATE TABLE recurring_rules (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            user_id TEXT,
            type TEXT NOT NULL,
            group_name TEXT,
            category TEXT,
            amount REAL NOT NULL,
            note TEXT,
            day_of_month INTEGER NOT NULL,
            is_active INTEGER DEFAULT 1,
            account_id INTEGER,
            last_generated_month TEXT,
            created_at TEXT NOT NULL
        )
        """
    )
    db.execute(
        """
        CREATE TABLE transactions (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            user_id TEXT,
            date TEXT NOT NULL,
            type TEXT NOT NULL,
            group_name TEXT,
            category TEXT,
            amount REAL NOT NULL,
            note TEXT,
            source TEXT DEFAULT 'manual',
            created_at TEXT NOT NULL,
            from_savings INTEGER DEFAULT 0,
            from_savings_category TEXT,
            tags TEXT,
            account_id INTEGER,
            deleted_at TEXT
        )
        """
    )
    db.commit()
    return db


def test_extract_fixed_savings_name_from_tags_variants():
    assert FIXED_SAVINGS_TAG_PREFIX == "固定储蓄:"
    assert extract_fixed_savings_name_from_tags("动用储蓄, 固定储蓄:应急金") == "应急金"
    assert extract_fixed_savings_name_from_tags("动用储蓄，固定储蓄：汽车基金 - 保险") == "汽车基金 - 保险"
    assert extract_fixed_savings_name_from_tags("#固定储蓄:教育金, 日常") == "教育金"
    assert extract_fixed_savings_name_from_tags("动用储蓄, 储蓄目标:日本旅行") is None
    assert extract_fixed_savings_name_from_tags("固定储蓄:") is None
    assert extract_fixed_savings_name_from_tags("") is None
    assert extract_fixed_savings_name_from_tags(None) is None


def test_toggle_from_savings_tag_mutual_exclusion_and_strip():
    # Enabling with fixed_savings_name strips any previous 储蓄目标:* and 固定储蓄:*
    res = toggle_from_savings_tag(
        "日常, 动用储蓄, 储蓄目标:日本旅行",
        True,
        fixed_savings_name="应急金",
    )
    assert res == "日常, 动用储蓄, 固定储蓄:应急金"

    # Switching from 固定储蓄:* to goal_name strips 固定储蓄:*
    res2 = toggle_from_savings_tag(
        "日常, 动用储蓄, 固定储蓄:应急金",
        True,
        goal_name="日本旅行",
    )
    assert res2 == "日常, 动用储蓄, 储蓄目标:日本旅行"

    # When both fixed_savings_name and goal_name are given, fixed_savings_name wins (mutually exclusive)
    res3 = toggle_from_savings_tag(
        "医疗",
        True,
        goal_name="日本旅行",
        fixed_savings_name="应急金 - 医疗",
    )
    assert res3 == "医疗, 动用储蓄, 固定储蓄:应急金 - 医疗"

    # Disabling strips 动用储蓄, from_savings, 储蓄目标:*, AND 固定储蓄:*
    res4 = toggle_from_savings_tag(
        "旅游, from_savings, 动用储蓄, 储蓄目标:日本旅行, 固定储蓄:应急金",
        False,
    )
    assert res4 == "旅游"


def test_get_fixed_savings_balances_deposit_deduction_and_deletion_refund():
    db = _create_in_memory_db()
    try:
        # Active rules: overlapping names ("应急金" and "应急金 - 医疗") + generic "储蓄"
        db.execute(
            "INSERT INTO recurring_rules (user_id, type, category, amount, note, day_of_month, is_active, account_id, created_at) "
            "VALUES ('1', 'savings', '应急金', 500.0, '', 5, 1, 10, '2026-01-01')"
        )
        db.execute(
            "INSERT INTO recurring_rules (user_id, type, category, amount, note, day_of_month, is_active, account_id, created_at) "
            "VALUES ('1', 'savings', '应急金', 300.0, '医疗', 10, 1, 10, '2026-01-01')"
        )
        db.execute(
            "INSERT INTO recurring_rules (user_id, type, category, amount, note, day_of_month, is_active, account_id, created_at) "
            "VALUES ('1', 'savings', '储蓄', 200.0, '', 15, 1, NULL, '2026-01-01')"
        )
        # Inactive rule should be excluded
        db.execute(
            "INSERT INTO recurring_rules (user_id, type, category, amount, note, day_of_month, is_active, account_id, created_at) "
            "VALUES ('1', 'savings', '停用储蓄', 100.0, '', 20, 0, NULL, '2026-01-01')"
        )

        # Deposits:
        # 1) Explicit tag match -> 应急金
        db.execute(
            "INSERT INTO transactions (user_id, date, type, category, amount, note, created_at, tags) "
            "VALUES ('1', '2026-01-05', 'savings', '应急金', 500.0, '自动存入', '2026-01-05', '固定储蓄:应急金')"
        )
        # 2) #fixed_savings + note_part ('医疗') -> longest match '应急金 - 医疗'
        db.execute(
            "INSERT INTO transactions (user_id, date, type, category, amount, note, created_at, tags) "
            "VALUES ('1', '2026-01-10', 'savings', '应急金', 300.0, '每月医疗定存', '2026-01-10', '#fixed_savings')"
        )
        # 3) Non-generic name in note -> longest match '应急金 - 医疗' (not '应急金')
        db.execute(
            "INSERT INTO transactions (user_id, date, type, category, amount, note, created_at, tags) "
            "VALUES ('1', '2026-02-10', 'savings', '应急金', 300.0, '手动补存 应急金 - 医疗', '2026-02-10', '')"
        )
        # 4) Generic name '储蓄' in note WITHOUT #fixed_savings or 固定储蓄: should NOT match
        db.execute(
            "INSERT INTO transactions (user_id, date, type, category, amount, note, created_at, tags) "
            "VALUES ('1', '2026-02-15', 'savings', '储蓄', 200.0, '随手储蓄', '2026-02-15', '')"
        )
        # 5) Generic name '储蓄' WITH #fixed_savings + note -> matches '储蓄'
        db.execute(
            "INSERT INTO transactions (user_id, date, type, category, amount, note, created_at, tags) "
            "VALUES ('1', '2026-03-15', 'savings', '储蓄', 200.0, '固定储蓄自动入账', '2026-03-15', '#fixed_savings')"
        )

        # Deductions:
        # Active deduction from '应急金 - 医疗' (120.50)
        cur_deduct = db.execute(
            "INSERT INTO transactions (user_id, date, type, category, amount, note, created_at, tags, from_savings) "
            "VALUES ('1', '2026-03-01', 'expense', '医疗', 120.50, '看诊', '2026-03-01', '动用储蓄, 固定储蓄:应急金 - 医疗', 1)"
        )
        deduct_tx_id = cur_deduct.lastrowid

        # Expense WITHOUT from_savings flag/tag should NOT deduct
        db.execute(
            "INSERT INTO transactions (user_id, date, type, category, amount, note, created_at, tags, from_savings) "
            "VALUES ('1', '2026-03-02', 'expense', '医疗', 50.0, '普通支出', '2026-03-02', '固定储蓄:应急金 - 医疗', 0)"
        )
        db.commit()

        balances = get_fixed_savings_balances(user_id=1, db=db)
        assert len(balances) == 3
        by_name = {b["name"]: b for b in balances}

        assert by_name["应急金"]["deposited"] == 500.0
        assert by_name["应急金"]["deducted"] == 0.0
        assert by_name["应急金"]["available_balance"] == 500.0
        assert by_name["应急金"]["monthly_amount"] == 500.0
        assert by_name["应急金"]["day_of_month"] == 5
        assert by_name["应急金"]["account_id"] == 10

        assert by_name["应急金 - 医疗"]["deposited"] == 600.0
        assert by_name["应急金 - 医疗"]["deducted"] == 120.5
        assert by_name["应急金 - 医疗"]["available_balance"] == 479.5

        assert by_name["储蓄"]["deposited"] == 200.0
        assert by_name["储蓄"]["deducted"] == 0.0
        assert by_name["储蓄"]["available_balance"] == 200.0

        # Soft-delete the deduction transaction -> balance is refunded
        db.execute(
            "UPDATE transactions SET deleted_at = '2026-03-05T10:00:00' WHERE id = ?",
            (deduct_tx_id,),
        )
        db.commit()

        balances_after_delete = get_fixed_savings_balances(user_id=1, db=db)
        by_name_after = {b["name"]: b for b in balances_after_delete}
        assert by_name_after["应急金 - 医疗"]["deducted"] == 0.0
        assert by_name_after["应急金 - 医疗"]["available_balance"] == 600.0
    finally:
        db.close()


def test_web_and_native_fixed_savings_picker_and_overview(flask_app, logged_in_client, admin_user_id):
    db = sqlite3.connect(flask_app.DB_PATH)
    db.row_factory = sqlite3.Row
    rule_id = None
    goal_id = None
    tx_id = None
    sav_tx_id = None
    try:
        # Create a savings goal to verify it is NOT deducted when fixed savings is selected
        goal = create_savings_goal(
            user_id=admin_user_id,
            name="测试目标罐",
            target_amount=1000.0,
            current_amount=400.0,
            db=db,
        )
        goal_id = goal["id"]

        # Create a fixed savings recurring rule + deposit
        cur_rule = db.execute(
            "INSERT INTO recurring_rules (user_id, type, category, amount, note, day_of_month, is_active, created_at) "
            "VALUES (?, 'savings', '备用金', 500.0, '专项', 8, 1, '2026-01-01T00:00:00')",
            (str(admin_user_id),),
        )
        rule_id = cur_rule.lastrowid
        cur_sav = db.execute(
            "INSERT INTO transactions (user_id, date, type, category, amount, note, source, created_at, tags, from_savings) "
            "VALUES (?, '2026-08-08', 'savings', '备用金', 500.0, '定存 备用金 - 专项', 'manual', '2026-08-08T08:00:00', '#fixed_savings', 0)",
            (str(admin_user_id),),
        )
        sav_tx_id = cur_sav.lastrowid
        db.commit()

        # 1) Web POST /transactions/add with savings_goal_id="fixed:备用金 - 专项"
        add_resp = logged_in_client.post(
            "/transactions/add",
            data={
                "type": "expense",
                "date": "2026-08-12",
                "category": "医疗",
                "amount": "150",
                "note": "买药",
                "from_savings": "1",
                "savings_goal_id": "fixed:备用金 - 专项",
                "tags": "健康",
            },
            headers={"X-Requested-With": "XMLHttpRequest", "Accept": "application/json"},
        )
        assert add_resp.status_code == 200
        add_json = add_resp.get_json()
        assert add_json["ok"] is True
        tx_id = add_json["transaction"]["id"]
        assert "动用储蓄" in add_json["transaction"]["tags"]
        assert "固定储蓄:备用金 - 专项" in add_json["transaction"]["tags"]
        assert "储蓄目标:" not in add_json["transaction"]["tags"]

        # Verify Savings Goal row was NOT deducted
        goal_row = db.execute("SELECT current_amount FROM savings_goals WHERE id = ?", (goal_id,)).fetchone()
        assert float(goal_row["current_amount"]) == 400.0

        # 2) GET /api/savings-goals exposes fixed_savings with updated balance (500 - 150 = 350)
        sg_resp = logged_in_client.get("/api/savings-goals")
        assert sg_resp.status_code == 200
        sg_json = sg_resp.get_json()
        assert sg_json["ok"] is True
        fs_match = next(x for x in sg_json["fixed_savings"] if x["id"] == rule_id)
        assert fs_match["name"] == "备用金 - 专项"
        assert fs_match["deposited"] == 500.0
        assert fs_match["deducted"] == 150.0
        assert fs_match["available_balance"] == 350.0

        # 3) Native tools summary enriches fixed_savings with deposited/deducted/available_balance
        tools_res = get_native_tools_summary(user_id=admin_user_id, db=db)
        assert tools_res["ok"] is True
        native_fs = next(x for x in tools_res["fixed_savings"] if x["id"] == rule_id)
        assert native_fs["deposited"] == 500.0
        assert native_fs["deducted"] == 150.0
        assert native_fs["available_balance"] == 350.0

        # 4) Web POST /records/<tx_id>/edit switching to general savings clears 固定储蓄:*
        edit_resp = logged_in_client.post(
            f"/records/{tx_id}/edit",
            data={
                "type": "expense",
                "date": "2026-08-12",
                "category": "医疗",
                "amount": "150",
                "note": "买药",
                "from_savings": "1",
                "savings_goal_id": "",
                "tags": add_json["transaction"]["tags"],
            },
            headers={"X-Requested-With": "XMLHttpRequest", "Accept": "application/json"},
        )
        assert edit_resp.status_code == 200
        edit_json = edit_resp.get_json()
        assert edit_json["ok"] is True
        assert "动用储蓄" in edit_json["tags"]
        assert "固定储蓄:" not in edit_json["tags"]
    finally:
        if tx_id:
            db.execute("DELETE FROM transactions WHERE id = ?", (tx_id,))
        if sav_tx_id:
            db.execute("DELETE FROM transactions WHERE id = ?", (sav_tx_id,))
        if rule_id:
            db.execute("DELETE FROM recurring_rules WHERE id = ?", (rule_id,))
        if goal_id:
            db.execute("DELETE FROM savings_goals WHERE id = ?", (goal_id,))
        db.commit()
        db.close()


def test_high1_goal_fixed_savings_edit_refund_deduct_and_delete(flask_app, logged_in_client, admin_user_id):
    """HIGH-1 & MEDIUM-2/3: Editing between Goal <-> Fixed Savings <-> General <-> OFF and soft-deleting reconciles savings_goals.current_amount."""
    db = sqlite3.connect(flask_app.DB_PATH)
    db.row_factory = sqlite3.Row
    goal_id = None
    web_tx_id = None
    native_tx_id = None
    try:
        goal = create_savings_goal(
            user_id=admin_user_id,
            name="回归测试目标",
            target_amount=2000.0,
            current_amount=500.0,
            db=db,
        )
        goal_id = goal["id"]

        # --- Web Flow ---
        # 1) Create expense linked to Savings Goal (500 - 100 = 400)
        add_resp = logged_in_client.post(
            "/transactions/add",
            data={
                "type": "expense",
                "date": "2026-08-15",
                "category": "医疗",
                "amount": "100",
                "note": "测试目标扣款",
                "from_savings": "1",
                "savings_goal_id": str(goal_id),
                "tags": "",
            },
            headers={"X-Requested-With": "XMLHttpRequest", "Accept": "application/json"},
        )
        assert add_resp.status_code == 200
        add_json = add_resp.get_json()
        assert add_json["ok"] is True
        web_tx_id = add_json["transaction"]["id"]

        g_amt = float(db.execute("SELECT current_amount FROM savings_goals WHERE id = ?", (goal_id,)).fetchone()["current_amount"])
        assert g_amt == 400.0

        # 2) Edit: Goal -> Fixed Savings refunds Goal (+100 -> 500) & updates from_savings_category
        edit1 = logged_in_client.post(
            f"/records/{web_tx_id}/edit",
            data={
                "type": "expense",
                "date": "2026-08-15",
                "category": "医疗",
                "amount": "100",
                "note": "切到固定储蓄",
                "from_savings": "1",
                "savings_goal_id": "fixed:应急金",
                "tags": add_json["transaction"]["tags"],
            },
            headers={"X-Requested-With": "XMLHttpRequest", "Accept": "application/json"},
        )
        assert edit1.status_code == 200
        assert edit1.get_json()["ok"] is True
        g_amt = float(db.execute("SELECT current_amount FROM savings_goals WHERE id = ?", (goal_id,)).fetchone()["current_amount"])
        assert g_amt == 500.0
        tx_row = db.execute("SELECT from_savings_category, tags FROM transactions WHERE id = ?", (web_tx_id,)).fetchone()
        assert tx_row["from_savings_category"] == "应急金"
        assert "固定储蓄:应急金" in tx_row["tags"]

        # 3) Edit: Fixed Savings -> Goal with new amount 120 deducts Goal (500 - 120 = 380)
        edit2 = logged_in_client.post(
            f"/records/{web_tx_id}/edit",
            data={
                "type": "expense",
                "date": "2026-08-15",
                "category": "医疗",
                "amount": "120",
                "note": "切回储蓄目标",
                "from_savings": "1",
                "savings_goal_id": str(goal_id),
                "tags": tx_row["tags"],
            },
            headers={"X-Requested-With": "XMLHttpRequest", "Accept": "application/json"},
        )
        assert edit2.status_code == 200
        assert edit2.get_json()["ok"] is True
        g_amt = float(db.execute("SELECT current_amount FROM savings_goals WHERE id = ?", (goal_id,)).fetchone()["current_amount"])
        assert g_amt == 380.0
        tx_row2 = db.execute("SELECT from_savings_category, tags FROM transactions WHERE id = ?", (web_tx_id,)).fetchone()
        assert tx_row2["from_savings_category"] == "回归测试目标"

        # 4) Edit: Change amount 120 -> 150 on same Goal (380 - 30 = 350)
        edit3 = logged_in_client.post(
            f"/records/{web_tx_id}/edit",
            data={
                "type": "expense",
                "date": "2026-08-15",
                "category": "医疗",
                "amount": "150",
                "note": "修改金额",
                "from_savings": "1",
                "savings_goal_id": str(goal_id),
                "tags": tx_row2["tags"],
            },
            headers={"X-Requested-With": "XMLHttpRequest", "Accept": "application/json"},
        )
        assert edit3.status_code == 200
        g_amt = float(db.execute("SELECT current_amount FROM savings_goals WHERE id = ?", (goal_id,)).fetchone()["current_amount"])
        assert g_amt == 350.0

        # 5) Soft-delete via Web refunds Goal (350 + 150 = 500)
        del_resp = logged_in_client.post(
            f"/records/{web_tx_id}/delete",
            headers={"X-Requested-With": "XMLHttpRequest", "Accept": "application/json"},
        )
        assert del_resp.status_code == 200
        assert del_resp.get_json()["ok"] is True
        g_amt = float(db.execute("SELECT current_amount FROM savings_goals WHERE id = ?", (goal_id,)).fetchone()["current_amount"])
        assert g_amt == 500.0

        # --- Native API Flow ---
        # 6) Add native expense linked to Goal (500 - 80 = 420)
        n_add = add_native_transaction(
            user_id=admin_user_id,
            data={
                "type": "expense",
                "date": "2026-08-16",
                "category": "餐饮",
                "amount": 80.0,
                "note": "原生目标扣款",
                "from_savings": True,
                "savings_goal_id": str(goal_id),
            },
            db=db,
        )
        assert n_add["ok"] is True
        native_tx_id = n_add["id"]
        g_amt = float(db.execute("SELECT current_amount FROM savings_goals WHERE id = ?", (goal_id,)).fetchone()["current_amount"])
        assert g_amt == 420.0

        # 7) Native edit: Goal -> Fixed Savings refunds Goal (420 + 80 = 500) & exposes fixed_savings_name in list/overview
        n_edit1 = update_native_transaction_full(
            user_id=admin_user_id,
            tx_id=native_tx_id,
            data={
                "type": "expense",
                "date": "2026-08-16",
                "category": "餐饮",
                "amount": 80.0,
                "note": "原生切固定储蓄",
                "from_savings": True,
                "savings_goal_id": "fixed:应急金",
            },
            db=db,
        )
        assert n_edit1["ok"] is True
        g_amt = float(db.execute("SELECT current_amount FROM savings_goals WHERE id = ?", (goal_id,)).fetchone()["current_amount"])
        assert g_amt == 500.0
        n_row = db.execute("SELECT from_savings_category, tags FROM transactions WHERE id = ?", (native_tx_id,)).fetchone()
        assert n_row["from_savings_category"] == "应急金"

        overview = get_native_overview_summary(user_id=admin_user_id, selected_month="2026-08", db=db)
        recent_match = next(x for x in overview["recent_transactions"] if x["id"] == native_tx_id)
        assert recent_match["fixed_savings_name"] == "应急金"

        tx_list = get_native_transactions_list(user_id=admin_user_id, month="2026-08", db=db)
        list_match = next(x for x in tx_list["items"] if x["id"] == native_tx_id)
        assert list_match["fixed_savings_name"] == "应急金"

        # 8) Native edit: Fixed Savings -> Goal deducts Goal (500 - 60 = 440), then delete refunds Goal (440 + 60 = 500)
        n_edit2 = update_native_transaction_full(
            user_id=admin_user_id,
            tx_id=native_tx_id,
            data={
                "type": "expense",
                "date": "2026-08-16",
                "category": "餐饮",
                "amount": 60.0,
                "note": "原生切回目标",
                "from_savings": True,
                "savings_goal_id": str(goal_id),
            },
            db=db,
        )
        assert n_edit2["ok"] is True
        g_amt = float(db.execute("SELECT current_amount FROM savings_goals WHERE id = ?", (goal_id,)).fetchone()["current_amount"])
        assert g_amt == 440.0

        n_del = delete_native_transaction(user_id=admin_user_id, tx_id=native_tx_id, db=db)
        assert n_del["ok"] is True
        g_amt = float(db.execute("SELECT current_amount FROM savings_goals WHERE id = ?", (goal_id,)).fetchone()["current_amount"])
        assert g_amt == 500.0
    finally:
        for tid in (web_tx_id, native_tx_id):
            if tid:
                db.execute("DELETE FROM transactions WHERE id = ?", (tid,))
        if goal_id:
            db.execute("DELETE FROM savings_goals WHERE id = ?", (goal_id,))
        db.commit()
        db.close()


def test_high2_generate_due_recurring_and_legacy_deposit_matching(flask_app, admin_user_id):
    """HIGH-2 & Low-1: generate_due_recurring tags savings rules and get_fixed_savings_balances matches both new & legacy recurring deposits."""
    db = sqlite3.connect(flask_app.DB_PATH)
    db.row_factory = sqlite3.Row
    rule_ids = []
    tx_ids = []
    try:
        # Rule 1: empty note -> name '定存测试A'
        c1 = db.execute(
            "INSERT INTO recurring_rules (user_id, type, category, amount, note, day_of_month, is_active, created_at) "
            "VALUES (?, 'savings', '定存测试A', 500.0, '', 5, 1, '2026-01-01T00:00:00')",
            (str(admin_user_id),),
        )
        rule_ids.append(c1.lastrowid)
        # Rule 2: non-empty note -> name '定存测试A - 医疗'
        c2 = db.execute(
            "INSERT INTO recurring_rules (user_id, type, category, amount, note, day_of_month, is_active, created_at) "
            "VALUES (?, 'savings', '定存测试A', 300.0, '医疗', 6, 1, '2026-01-01T00:00:00')",
            (str(admin_user_id),),
        )
        rule_ids.append(c2.lastrowid)
        # Rule 3: empty category guard -> fallback '储蓄 - 兜底'
        c3 = db.execute(
            "INSERT INTO recurring_rules (user_id, type, category, amount, note, day_of_month, is_active, created_at) "
            "VALUES (?, 'savings', '', 200.0, '兜底', 7, 1, '2026-01-01T00:00:00')",
            (str(admin_user_id),),
        )
        rule_ids.append(c3.lastrowid)
        db.commit()

        # Run generate_due_recurring within Flask app context
        with flask_app.app.app_context():
            generated = generate_due_recurring(user_id=admin_user_id)
        assert generated >= 3

        gen_rows = db.execute(
            "SELECT id, category, note, tags, source FROM transactions WHERE user_id = ? AND source = 'recurring' AND category IN ('定存测试A', '')",
            (str(admin_user_id),),
        ).fetchall()
        tx_ids.extend([r["id"] for r in gen_rows])
        tags_by_key = {(r["category"], r["note"]): r["tags"] for r in gen_rows}
        assert "#fixed_savings" in (tags_by_key[("定存测试A", "")] or "")
        assert "固定储蓄:定存测试A" in (tags_by_key[("定存测试A", "")] or "")
        assert "固定储蓄:定存测试A - 医疗" in (tags_by_key[("定存测试A", "医疗")] or "")
        assert "固定储蓄:储蓄 - 兜底" in (tags_by_key[("", "兜底")] or "")

        # Also insert legacy untagged recurring deposits (tags=NULL, source='recurring')
        l1 = db.execute(
            "INSERT INTO transactions (user_id, date, type, category, amount, note, source, created_at, tags) "
            "VALUES (?, '2026-02-05', 'savings', '定存测试A', 500.0, '', 'recurring', '2026-02-05T00:00:00', NULL)",
            (str(admin_user_id),),
        )
        tx_ids.append(l1.lastrowid)
        l2 = db.execute(
            "INSERT INTO transactions (user_id, date, type, category, amount, note, source, created_at, tags) "
            "VALUES (?, '2026-02-06', 'savings', '定存测试A', 300.0, '医疗', 'recurring', '2026-02-06T00:00:00', NULL)",
            (str(admin_user_id),),
        )
        tx_ids.append(l2.lastrowid)
        db.commit()

        balances = get_fixed_savings_balances(user_id=admin_user_id, db=db)
        by_name = {b["name"]: b for b in balances}
        assert by_name["定存测试A"]["deposited"] == 1000.0
        assert by_name["定存测试A - 医疗"]["deposited"] == 600.0
        assert by_name["储蓄 - 兜底"]["deposited"] == 200.0
        assert by_name["储蓄 - 兜底"]["category"] == "储蓄"
    finally:
        for tid in tx_ids:
            db.execute("DELETE FROM transactions WHERE id = ?", (tid,))
        for rid in rule_ids:
            db.execute("DELETE FROM recurring_rules WHERE id = ?", (rid,))
        db.commit()
        db.close()
