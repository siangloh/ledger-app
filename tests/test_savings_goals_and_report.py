import sqlite3
from datetime import datetime

from core.db import get_db
from services.poster_service import build_yearly_report
from services.savings_service import (
    FROM_SAVINGS_TAG,
    SAVINGS_GOAL_TAG_PREFIX,
    adjust_savings_goal,
    create_savings_goal,
    delete_savings_goal,
    ensure_savings_goals_table,
    extract_savings_goal_name,
    list_savings_goals,
    toggle_from_savings_tag,
    update_savings_goal,
)


def _open_db(flask_app):
    conn = sqlite3.connect(flask_app.DB_PATH)
    conn.row_factory = sqlite3.Row
    return conn


# ---------------------------------------------------------------------------
# 1. Savings Goals Service & API Tests
# ---------------------------------------------------------------------------

def test_savings_goals_service_crud_and_clamping(flask_app, admin_user_id):
    db = _open_db(flask_app)
    try:
        ensure_savings_goals_table(db)
        created = create_savings_goal(
            admin_user_id, "日本旅行基金", 5000.0, 500.0, "✈️", "2027-06-01", db
        )
        assert created["id"] is not None
        assert created["name"] == "日本旅行基金"
        assert created["target_amount"] == 5000.0
        assert created["current_amount"] == 500.0
        assert created["emoji"] == "✈️"
        assert created["deadline"] == "2027-06-01"
        assert created["progress_pct"] == 10.0
        assert created["is_completed"] is False

        listed = list_savings_goals(admin_user_id, db)
        assert any(g["id"] == created["id"] for g in listed)

        updated = update_savings_goal(
            admin_user_id, created["id"], "东京自由行", 4000.0, 1000.0, "🗼", "2027-07-01", db
        )
        assert updated is not None
        assert updated["name"] == "东京自由行"
        assert updated["target_amount"] == 4000.0
        assert updated["current_amount"] == 1000.0
        assert updated["progress_pct"] == 25.0

        deposited = adjust_savings_goal(admin_user_id, created["id"], 500.0, db)
        assert deposited["current_amount"] == 1500.0
        assert deposited["applied_delta"] == 500.0

        # Withdraw more than current balance -> must clamp at 0.0
        clamped = adjust_savings_goal(admin_user_id, created["id"], -9999.0, db)
        assert clamped["current_amount"] == 0.0
        assert clamped["applied_delta"] == -1500.0

        assert delete_savings_goal(admin_user_id, created["id"], db) is True
        assert delete_savings_goal(admin_user_id, created["id"], db) is False
    finally:
        db.close()


def test_savings_goals_api_crud_and_record_tx(client, logged_in_client, flask_app, admin_user_id):
    # Unauthenticated check on fresh client
    anon = flask_app.app.test_client()
    assert anon.get("/api/savings-goals").status_code in (302, 401)

    # Create
    r_create = logged_in_client.post(
        "/api/savings-goals",
        json={
            "name": "应急储备金",
            "target_amount": 10000,
            "current_amount": 1000,
            "emoji": "🛡️",
            "deadline": "2027-12-31",
        },
    )
    assert r_create.status_code == 201
    goal = r_create.get_json()["goal"]
    goal_id = goal["id"]
    assert goal["current_amount"] == 1000.0

    # List
    r_list = logged_in_client.get("/api/savings-goals")
    assert r_list.status_code == 200
    list_data = r_list.get_json()
    assert list_data["ok"] is True
    assert any(g["id"] == goal_id for g in list_data["goals"])

    # Update
    r_put = logged_in_client.put(
        f"/api/savings-goals/{goal_id}",
        json={"name": "家庭应急储备金", "target_amount": 12000},
    )
    assert r_put.status_code == 200
    assert r_put.get_json()["goal"]["name"] == "家庭应急储备金"

    # Deposit with record_tx=True -> creates a `savings` transaction
    r_dep = logged_in_client.post(
        f"/api/savings-goals/{goal_id}/adjust",
        json={"delta": 600.0, "record_tx": True, "date": "2026-11-10", "note": "发薪定存"},
    )
    assert r_dep.status_code == 200
    dep_data = r_dep.get_json()
    assert dep_data["goal"]["current_amount"] == 1600.0
    dep_tx_id = dep_data["transaction_id"]
    assert dep_tx_id is not None

    # Withdraw with record_tx=True -> creates an `expense` transaction with `动用储蓄` tag
    r_wdr = logged_in_client.post(
        f"/api/savings-goals/{goal_id}/adjust",
        json={"delta": -250.0, "record_tx": True, "date": "2026-11-12", "note": "临时急用"},
    )
    assert r_wdr.status_code == 200
    wdr_data = r_wdr.get_json()
    assert wdr_data["goal"]["current_amount"] == 1350.0
    wdr_tx_id = wdr_data["transaction_id"]
    assert wdr_tx_id is not None

    db = _open_db(flask_app)
    try:
        dep_row = db.execute("SELECT type, amount, note FROM transactions WHERE id = ?", (dep_tx_id,)).fetchone()
        assert dep_row["type"] == "savings"
        assert dep_row["amount"] == 600.0

        wdr_row = db.execute(
            "SELECT type, amount, tags, from_savings FROM transactions WHERE id = ?", (wdr_tx_id,)
        ).fetchone()
        assert wdr_row["type"] == "expense"
        assert wdr_row["amount"] == 250.0
        assert wdr_row["from_savings"] == 1
        assert FROM_SAVINGS_TAG in (wdr_row["tags"] or "")
    finally:
        db.execute("DELETE FROM transactions WHERE id IN (?, ?)", (dep_tx_id, wdr_tx_id))
        db.commit()
        db.close()

    # Delete
    r_del = logged_in_client.delete(f"/api/savings-goals/{goal_id}")
    assert r_del.status_code == 200
    assert r_del.get_json()["ok"] is True


# ---------------------------------------------------------------------------
# 2. Monthly & Yearly Financial Report + Print View Tests
# ---------------------------------------------------------------------------

def test_yearly_report_and_report_endpoints(logged_in_client, flask_app, admin_user_id):
    now_str = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
    test_year = 2029
    prev_year = 2028

    with flask_app.app.app_context():
        db = get_db()
        # Previous year baseline for YoY comparison
        db.execute(
            """
            INSERT INTO transactions (user_id, date, type, group_name, category, amount, note, from_savings, tags, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (admin_user_id, f"{prev_year}-03-10", "income", "main", "工资", 8000.0, "上年薪水", 0, "", now_str),
        )
        db.execute(
            """
            INSERT INTO transactions (user_id, date, type, group_name, category, amount, note, from_savings, tags, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (admin_user_id, f"{prev_year}-03-15", "expense", None, "餐饮", 2000.0, "上年餐饮", 0, "", now_str),
        )

        # Target year data: income, regular expense, savings deposit, and expense from savings via tag
        tx_rows = [
            (admin_user_id, f"{test_year}-01-05", "income", "main", "工资", 10000.0, "1月工资", 0, "", now_str),
            (admin_user_id, f"{test_year}-01-12", "expense", None, "餐饮", 1200.0, "日常餐饮", 0, "", now_str),
            (admin_user_id, f"{test_year}-02-01", "savings", None, "定期存款", 2000.0, "年度定存", 0, "", now_str),
            (admin_user_id, f"{test_year}-06-20", "expense", None, "旅行", 800.0, "机票酒店", 0, FROM_SAVINGS_TAG, now_str),
            (admin_user_id, f"{test_year}-08-08", "expense", None, "房租", 1500.0, "房租", 0, "", now_str),
        ]
        db.executemany(
            """
            INSERT INTO transactions (user_id, date, type, group_name, category, amount, note, from_savings, tags, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            tx_rows,
        )
        db.commit()

        try:
            yearly = build_yearly_report(user_id=admin_user_id, year=test_year, db=db, lang="zh")
            assert yearly["ok"] is True
            assert yearly["mode"] == "year"
            assert yearly["year"] == test_year
            m = yearly["metrics"]
            assert m["total_income"] == 10000.0
            assert m["total_expense"] == 3500.0
            assert m["regular_expense"] == 2700.0
            assert m["from_savings_expense"] == 800.0
            assert m["savings_in"] == 2000.0
            # net savings = 2000 - 800 = 1200; net_balance = 10000 - 3500 - 1200 = 5300 (no double penalty!)
            assert m["savings"] == 1200.0
            assert m["net_balance"] == 5300.0
            assert m["savings_rate"] == 65.0
            assert len(yearly["monthly_breakdown"]) == 12
            assert yearly["top_categories"][0]["raw_name"] == "房租"
            assert yearly["comparison"]["yoy"]["has_data"] is True
            assert yearly["comparison"]["yoy"]["income_diff"] == 2000.0

            # API endpoint (year & month)
            r_year = logged_in_client.get(f"/api/report?mode=year&period={test_year}")
            assert r_year.status_code == 200
            y_json = r_year.get_json()
            assert y_json["ok"] is True
            assert y_json["mode"] == "year"
            assert y_json["metrics"]["from_savings_expense"] == 800.0

            r_month = logged_in_client.get(f"/api/report?mode=month&period={test_year}-06")
            assert r_month.status_code == 200
            m_json = r_month.get_json()
            assert m_json["ok"] is True
            assert m_json["mode"] == "month"
            assert m_json["metrics"]["from_savings_expense"] == 800.0

            # Printable HTML view
            r_html = logged_in_client.get(f"/report?mode=year&period={test_year}")
            assert r_html.status_code == 200
            html = r_html.get_data(as_text=True)
            assert "@media print" in html
            assert "window.print()" in html
            assert f"{test_year}" in html
        finally:
            db.execute(
                "DELETE FROM transactions WHERE user_id = ? AND (date LIKE ? OR date LIKE ?)",
                (admin_user_id, f"{test_year}-%", f"{prev_year}-%"),
            )
            db.commit()


# ---------------------------------------------------------------------------
# 3. Cross-Device Sync Status & Idempotent Deduplication Tests
# ---------------------------------------------------------------------------

def test_sync_status_session_and_api_key(logged_in_client, flask_app):
    # Unauthenticated rejected
    anon = flask_app.app.test_client()
    r_unauth = anon.get("/api/sync/status")
    assert r_unauth.status_code == 401

    # Authenticated via Web session
    r_sess = logged_in_client.get("/api/sync/status")
    assert r_sess.status_code == 200
    s_data = r_sess.get_json()
    assert s_data["ok"] is True
    for key in ("data_version", "transaction_count", "account_count", "server_time", "last_updated"):
        assert key in s_data

    # Authenticated via API Key
    r_key = anon.get("/api/sync/status", headers={"X-API-KEY": "test-auto-track-key"})
    assert r_key.status_code == 200
    k_data = r_key.get_json()
    assert k_data["ok"] is True
    assert isinstance(k_data["transaction_count"], int)
    assert isinstance(k_data["account_count"], int)


def test_mobile_push_and_batch_sync_client_tx_id_idempotency(flask_app, admin_user_id):
    client = flask_app.app.test_client()
    headers = {"X-API-KEY": "test-auto-track-key", "Content-Type": "application/json"}

    # 1. Single push via /api/native/transactions with client_tx_id
    p1 = {
        "client_tx_id": "mobile-retry-1",
        "date": "2026-12-01",
        "type": "expense",
        "category": "餐饮",
        "amount": 22.50,
        "note": "海南鸡饭",
    }
    r1 = client.post("/api/native/transactions", json=p1, headers=headers)
    assert r1.status_code == 200
    d1 = r1.get_json()
    assert d1["ok"] is True
    tx_id_1 = d1["id"]

    # Exact retry -> returns same ID without inserting duplicate
    r1_retry = client.post("/api/native/transactions", json=p1, headers=headers)
    assert r1_retry.status_code == 200
    d1_retry = r1_retry.get_json()
    assert d1_retry["ok"] is True
    assert d1_retry["id"] == tx_id_1
    assert d1_retry.get("deduplicated") is True

    # Prefix-similar client_tx_id ("mobile-retry-10") must NOT collide with "mobile-retry-1"
    p10 = dict(p1, client_tx_id="mobile-retry-10", note="海南鸡饭加蛋", amount=25.00)
    r10 = client.post("/api/native/transactions", json=p10, headers=headers)
    assert r10.status_code == 200
    tx_id_10 = r10.get_json()["id"]
    assert tx_id_10 != tx_id_1

    # 2. Batch sync via /api/transactions/sync with client_tx_id retry
    batch_payload = {
        "username": "admin",
        "transactions": [
            {
                "local_id": 501,
                "client_tx_id": "batch-cid-alpha",
                "date": "2026-12-02",
                "type": "expense",
                "category": "交通",
                "amount": 18.00,
                "note": "Grab 打车",
            }
        ],
    }
    rb1 = client.post("/api/transactions/sync", json=batch_payload, headers=headers)
    assert rb1.status_code == 200
    db1 = rb1.get_json()
    assert db1["ok"] is True
    assert 501 in db1["synced_ids"]
    first_server_id = db1["server_ids"]["batch-cid-alpha"]

    # Retry batch sync (even if note differs slightly, client_tx_id guarantees idempotency)
    batch_retry = {
        "username": "admin",
        "transactions": [
            {
                "local_id": 501,
                "client_tx_id": "batch-cid-alpha",
                "date": "2026-12-02",
                "type": "expense",
                "category": "交通",
                "amount": 18.00,
                "note": "Grab 打车（重试）",
            }
        ],
    }
    rb2 = client.post("/api/transactions/sync", json=batch_retry, headers=headers)
    assert rb2.status_code == 200
    db2 = rb2.get_json()
    assert db2["ok"] is True
    assert db2["deduplicated_count"] == 1
    assert db2["server_ids"]["batch-cid-alpha"] == first_server_id

    db = _open_db(flask_app)
    try:
        cnt = db.execute(
            "SELECT COUNT(*) FROM transactions WHERE tags LIKE '%client_id:batch-cid-alpha%'"
        ).fetchone()[0]
        assert cnt == 1
    finally:
        db.execute("DELETE FROM transactions WHERE id IN (?, ?, ?)", (tx_id_1, tx_id_10, first_server_id))
        db.commit()
        db.close()


# ---------------------------------------------------------------------------
# 4. Security, Validation (NaN/Infinity), Cross-User Isolation & Annual Copy
# ---------------------------------------------------------------------------

def test_savings_goals_rejects_nan_and_infinity(logged_in_client):
    # Create with NaN / Infinity / -Infinity must return 400 (never 500 or storing inf)
    for bad_target in ("NaN", "Infinity", "-Infinity"):
        r = logged_in_client.post(
            "/api/savings-goals",
            json={"name": "非法目标", "target_amount": bad_target, "current_amount": 0},
        )
        assert r.status_code == 400
        assert r.get_json()["ok"] is False

    for bad_current in ("NaN", "Infinity", "-Infinity"):
        r = logged_in_client.post(
            "/api/savings-goals",
            json={"name": "非法已存", "target_amount": 1000, "current_amount": bad_current},
        )
        assert r.status_code == 400
        assert r.get_json()["ok"] is False

    # Create a valid goal with initial balance 500
    r_ok = logged_in_client.post(
        "/api/savings-goals",
        json={"name": "稳健储备", "target_amount": 2000, "current_amount": 500},
    )
    assert r_ok.status_code == 201
    goal_id = r_ok.get_json()["goal"]["id"]

    try:
        # Update with NaN / Infinity must return 400
        for bad_val in ("NaN", "Infinity", "-Infinity"):
            r_u1 = logged_in_client.put(
                f"/api/savings-goals/{goal_id}",
                json={"target_amount": bad_val},
            )
            assert r_u1.status_code == 400

            r_u2 = logged_in_client.put(
                f"/api/savings-goals/{goal_id}",
                json={"current_amount": bad_val},
            )
            assert r_u2.status_code == 400

        # Adjust with NaN / Infinity / -Infinity must return 400 and NOT wipe balance
        for bad_delta in ("NaN", "Infinity", "-Infinity"):
            r_adj = logged_in_client.post(
                f"/api/savings-goals/{goal_id}/adjust",
                json={"delta": bad_delta, "record_tx": True},
            )
            assert r_adj.status_code == 400
            assert r_adj.get_json()["ok"] is False

        # Verify balance is untouched (still 500.0)
        r_list = logged_in_client.get("/api/savings-goals")
        goals = r_list.get_json()["goals"]
        found = next(g for g in goals if g["id"] == goal_id)
        assert found["current_amount"] == 500.0
    finally:
        logged_in_client.delete(f"/api/savings-goals/{goal_id}")


def test_savings_goals_cross_user_isolation_and_foreign_account_rejection(logged_in_client, flask_app, admin_user_id):
    # Create a goal owned by admin
    r_create = logged_in_client.post(
        "/api/savings-goals",
        json={"name": "Admin私密目标", "target_amount": 3000, "current_amount": 400},
    )
    assert r_create.status_code == 201
    goal_id = r_create.get_json()["goal"]["id"]

    # Create a second user ("other_user") and an account owned by other_user
    other_user_id = "other-user-isolation-test-uid"
    now_iso = datetime.now().isoformat()
    db = _open_db(flask_app)
    other_account_id = None
    try:
        db.execute(
            "INSERT OR IGNORE INTO users (id, username, password_hash, created_at) VALUES (?, ?, ?, ?)",
            (other_user_id, "other_isolation_user", "dummy-hash", now_iso),
        )
        cur = db.execute(
            """
            INSERT INTO accounts (user_id, name, type, currency, is_active, created_at)
            VALUES (?, ?, 'bank', 'MYR', 1, ?)
            """,
            (other_user_id, "Other User Bank", now_iso),
        )
        other_account_id = cur.lastrowid
        db.commit()
    finally:
        db.close()

    # Client logged in as other_user must NOT see or mutate admin's goal
    other_client = flask_app.app.test_client()
    with other_client.session_transaction() as sess:
        sess["logged_in"] = True
        sess["user_id"] = other_user_id
        sess["username"] = "other_isolation_user"

    try:
        r_other_list = other_client.get("/api/savings-goals")
        assert r_other_list.status_code == 200
        assert all(g["id"] != goal_id for g in r_other_list.get_json()["goals"])

        assert other_client.put(
            f"/api/savings-goals/{goal_id}",
            json={"name": "篡改名称"},
        ).status_code == 404

        assert other_client.post(
            f"/api/savings-goals/{goal_id}/adjust",
            json={"delta": 100.0},
        ).status_code == 404

        assert other_client.delete(f"/api/savings-goals/{goal_id}").status_code == 404

        # Admin attempting to inject other_user's account_id into adjust must fail with 400
        # and atomically leave the goal balance untouched
        r_inject = logged_in_client.post(
            f"/api/savings-goals/{goal_id}/adjust",
            json={"delta": 250.0, "record_tx": True, "account_id": other_account_id},
        )
        assert r_inject.status_code == 400
        assert r_inject.get_json()["ok"] is False

        r_check = logged_in_client.get("/api/savings-goals")
        goal_after = next(g for g in r_check.get_json()["goals"] if g["id"] == goal_id)
        assert goal_after["current_amount"] == 400.0
    finally:
        logged_in_client.delete(f"/api/savings-goals/{goal_id}")
        db = _open_db(flask_app)
        try:
            if other_account_id is not None:
                db.execute("DELETE FROM accounts WHERE id = ?", (other_account_id,))
            db.execute("DELETE FROM users WHERE id = ?", (other_user_id,))
            db.commit()
        finally:
            db.close()


def test_yearly_report_uses_annual_copy(flask_app, admin_user_id):
    with flask_app.app.app_context():
        db = get_db()
        for lang, forbidden_tokens in [
            ("zh", ("本月", "下月")),
            ("en", ("this month", "next month", "monthly")),
            ("ms", ("bulan ini", "bulan depan", "sebulan")),
        ]:
            report = build_yearly_report(user_id=admin_user_id, year=2031, db=db, lang=lang)
            assert report["ok"] is True
            combined = report["persona"]["commentary"] + " " + " ".join(
                f"{s.get('badge', '')} {s.get('detail', '')}" for s in report["savings_strategies"]
            )
            lower_combined = combined.lower()
            for token in forbidden_tokens:
                assert token.lower() not in lower_combined, f"Found '{token}' in yearly report ({lang}): {combined}"


# ---------------------------------------------------------------------------
# 5. Savings Goals Cloud Sync API Tests (Web Session + API Key)
# ---------------------------------------------------------------------------

def test_savings_goals_sync_session_api_key_and_idempotency(logged_in_client, flask_app, admin_user_id):
    anon = flask_app.app.test_client()
    api_headers = {"X-API-KEY": "test-auto-track-key", "Content-Type": "application/json"}

    # Unauthenticated sync rejected
    r_unauth = anon.post("/api/savings-goals/sync", json={"goals": []})
    assert r_unauth.status_code == 401

    created_ids = []
    try:
        # 1. Sync via Mobile API Key (creates two goals)
        r_sync1 = anon.post(
            "/api/savings-goals/sync",
            json={
                "goals": [
                    {
                        "name": "Sync Emergency Fund",
                        "target_amount": 8000,
                        "current_amount": 1200,
                        "emoji": "🛡️",
                        "deadline": "2027-12-31",
                    },
                    {
                        "name": "Sync Japan Trip",
                        "target_amount": 5000,
                        "current_amount": 500,
                        "emoji": "✈️",
                        "deadline": "2027-06-01",
                    },
                ]
            },
            headers=api_headers,
        )
        assert r_sync1.status_code == 200
        d1 = r_sync1.get_json()
        assert d1["ok"] is True
        by_name1 = {g["name"]: g for g in d1["goals"]}
        assert "Sync Emergency Fund" in by_name1
        assert "Sync Japan Trip" in by_name1
        em_id = by_name1["Sync Emergency Fund"]["id"]
        jp_id = by_name1["Sync Japan Trip"]["id"]
        created_ids.extend([em_id, jp_id])

        # GET /api/savings-goals via API Key also works
        r_get_key = anon.get("/api/savings-goals", headers=api_headers)
        assert r_get_key.status_code == 200
        assert any(g["id"] == em_id for g in r_get_key.get_json()["goals"])

        # 2. Idempotent re-sync via Web Session:
        #    - match by normalized name (different casing & whitespace)
        #    - match by explicit id (with renamed title)
        r_sync2 = logged_in_client.post(
            "/api/savings-goals/sync",
            json={
                "goals": [
                    {
                        "name": "  sync emergency fund  ",
                        "target_amount": 9000,
                        "current_amount": 2500,
                        "emoji": "🛡️",
                        "deadline": "2027-12-31",
                    },
                    {
                        "id": jp_id,
                        "name": "Sync Tokyo Trip",
                        "target_amount": 5500,
                        "current_amount": 1500,
                        "emoji": "🗼",
                        "deadline": "2027-07-01",
                    },
                ]
            },
        )
        assert r_sync2.status_code == 200
        d2 = r_sync2.get_json()
        assert d2["ok"] is True
        matching_em = [g for g in d2["goals"] if g["id"] == em_id or g["name"].lower() == "sync emergency fund"]
        assert len(matching_em) == 1
        assert matching_em[0]["id"] == em_id
        assert matching_em[0]["target_amount"] == 9000.0
        assert matching_em[0]["current_amount"] == 2500.0

        matching_jp = [g for g in d2["goals"] if g["id"] == jp_id]
        assert len(matching_jp) == 1
        assert matching_jp[0]["name"] == "Sync Tokyo Trip"
        assert matching_jp[0]["current_amount"] == 1500.0
    finally:
        for gid in created_ids:
            logged_in_client.delete(f"/api/savings-goals/{gid}")


def test_savings_goals_sync_rejects_nan_infinity_and_isolates_users(logged_in_client, flask_app, admin_user_id):
    # Create an admin goal first
    r_create = logged_in_client.post(
        "/api/savings-goals",
        json={"name": "Admin Sync Target", "target_amount": 4000, "current_amount": 800},
    )
    assert r_create.status_code == 201
    admin_goal_id = r_create.get_json()["goal"]["id"]

    other_user_id = "other-sync-isolation-uid"
    now_iso = datetime.now().isoformat()
    db = _open_db(flask_app)
    try:
        db.execute(
            "INSERT OR IGNORE INTO users (id, username, password_hash, created_at) VALUES (?, ?, ?, ?)",
            (other_user_id, "other_sync_user", "dummy-hash", now_iso),
        )
        db.commit()
    finally:
        db.close()

    other_client = flask_app.app.test_client()
    with other_client.session_transaction() as sess:
        sess["logged_in"] = True
        sess["user_id"] = other_user_id
        sess["username"] = "other_sync_user"

    try:
        # 1. NaN / Infinity / -Infinity rejected atomically with 400 (valid item in same batch must NOT be persisted)
        for bad_val in ("NaN", "Infinity", "-Infinity"):
            r_bad_target = logged_in_client.post(
                "/api/savings-goals/sync",
                json={
                    "goals": [
                        {"name": "Should Not Persist Atomic", "target_amount": 1000, "current_amount": 100},
                        {"name": "Bad Target", "target_amount": bad_val, "current_amount": 0},
                    ]
                },
            )
            assert r_bad_target.status_code == 400
            assert r_bad_target.get_json()["ok"] is False

            r_bad_curr = logged_in_client.post(
                "/api/savings-goals/sync",
                json={
                    "goals": [
                        {"name": "Bad Current", "target_amount": 1000, "current_amount": bad_val},
                    ]
                },
            )
            assert r_bad_curr.status_code == 400
            assert r_bad_curr.get_json()["ok"] is False

        r_check_atomic = logged_in_client.get("/api/savings-goals")
        assert all(g["name"] != "Should Not Persist Atomic" for g in r_check_atomic.get_json()["goals"])

        # 2. Cross-user isolation: other_user sending admin_goal_id must NOT mutate admin's goal
        r_other_sync = other_client.post(
            "/api/savings-goals/sync",
            json={
                "goals": [
                    {
                        "id": admin_goal_id,
                        "name": "Hijacked Name",
                        "target_amount": 99999,
                        "current_amount": 99999,
                    }
                ]
            },
        )
        assert r_other_sync.status_code == 200
        other_goals = r_other_sync.get_json()["goals"]
        assert len(other_goals) == 1
        assert other_goals[0]["id"] != admin_goal_id
        assert other_goals[0]["user_id"] == other_user_id

        # Admin's goal remains completely untouched
        r_admin_after = logged_in_client.get("/api/savings-goals")
        admin_goal = next(g for g in r_admin_after.get_json()["goals"] if g["id"] == admin_goal_id)
        assert admin_goal["name"] == "Admin Sync Target"
        assert admin_goal["target_amount"] == 4000.0
        assert admin_goal["current_amount"] == 800.0
    finally:
        logged_in_client.delete(f"/api/savings-goals/{admin_goal_id}")
        db = _open_db(flask_app)
        try:
            db.execute("DELETE FROM savings_goals WHERE user_id = ?", (other_user_id,))
            db.execute("DELETE FROM users WHERE id = ?", (other_user_id,))
            db.commit()
        finally:
            db.close()


# ---------------------------------------------------------------------------
# 6. Choose Specific Savings Goal when Paying from Savings Tests
# ---------------------------------------------------------------------------

def test_toggle_from_savings_tag_with_goal_name_and_extract():
    # Enabling with goal_name embeds both tags while preserving custom tags
    tags = toggle_from_savings_tag("旅行, 机票", True, goal_name="日本旅行基金")
    assert FROM_SAVINGS_TAG in tags
    assert f"{SAVINGS_GOAL_TAG_PREFIX}日本旅行基金" in tags
    assert "旅行" in tags and "机票" in tags
    assert extract_savings_goal_name(tags) == "日本旅行基金"

    # Switching to another goal replaces the old 储蓄目标:* tag cleanly without duplicates
    switched = toggle_from_savings_tag(tags, True, goal_name="应急储备金")
    assert switched.count(FROM_SAVINGS_TAG) == 1
    assert "日本旅行基金" not in switched
    assert extract_savings_goal_name(switched) == "应急储备金"

    # Enabling with goal_name=None (general savings) strips old 储蓄目标:* tag
    general = toggle_from_savings_tag(switched, True)
    assert FROM_SAVINGS_TAG in general
    assert extract_savings_goal_name(general) is None
    assert "旅行" in general

    # Disabling strips both 动用储蓄 and 储蓄目标:* while keeping custom tags
    disabled = toggle_from_savings_tag(switched, False)
    assert FROM_SAVINGS_TAG not in disabled
    assert extract_savings_goal_name(disabled) is None
    assert "旅行" in disabled and "机票" in disabled

    # Extraction handles leading '#' and full-width colon and returns None when absent
    assert extract_savings_goal_name("#动用储蓄, #储蓄目标:买房首付") == "买房首付"
    assert extract_savings_goal_name("日常, 储蓄目标：教育基金") == "教育基金"
    assert extract_savings_goal_name("日常, 外食") is None
    assert extract_savings_goal_name("") is None
    assert extract_savings_goal_name(None) is None


def test_add_expense_from_specific_savings_goal_and_cross_user_isolation(logged_in_client, flask_app, admin_user_id):
    # Create two goals owned by admin
    r_g1 = logged_in_client.post(
        "/api/savings-goals",
        json={"name": "东京旅行基金", "target_amount": 5000, "current_amount": 1000, "emoji": "✈️"},
    )
    assert r_g1.status_code == 201
    g1_id = r_g1.get_json()["goal"]["id"]

    r_g2 = logged_in_client.post(
        "/api/savings-goals",
        json={"name": "应急备用金", "target_amount": 8000, "current_amount": 500, "emoji": "🛡️"},
    )
    assert r_g2.status_code == 201
    g2_id = r_g2.get_json()["goal"]["id"]

    # Create another user and their private savings goal
    other_user_id = "other-tx-goal-isolation-uid"
    now_iso = datetime.now().isoformat()
    other_goal_id = None
    created_tx_ids = []

    db = _open_db(flask_app)
    try:
        db.execute(
            "INSERT OR IGNORE INTO users (id, username, password_hash, created_at) VALUES (?, ?, ?, ?)",
            (other_user_id, "other_tx_goal_user", "dummy-hash", now_iso),
        )
        other_goal = create_savings_goal(other_user_id, "他人私密储蓄", 3000.0, 900.0, "🔒", "", db)
        other_goal_id = other_goal["id"]
        db.commit()
    finally:
        db.close()

    try:
        # 1. Add expense with from_savings=1 and savings_goal_id=g1_id
        r_add = logged_in_client.post(
            "/transactions/add",
            data={
                "type": "expense",
                "date": "2026-12-08",
                "amount": "320.50",
                "category": "旅行",
                "note": "订东京酒店",
                "from_savings": "1",
                "savings_goal_id": str(g1_id),
                "tags": "酒店",
            },
            headers={"X-Requested-With": "XMLHttpRequest", "Accept": "application/json"},
        )
        assert r_add.status_code == 200
        add_data = r_add.get_json()
        assert add_data["ok"] is True
        tx_id = add_data["transaction"]["id"]
        created_tx_ids.append(tx_id)

        # Verify goal balance decreased: 1000.0 - 320.50 = 679.50
        r_goals = logged_in_client.get("/api/savings-goals")
        g1_after = next(g for g in r_goals.get_json()["goals"] if g["id"] == g1_id)
        assert g1_after["current_amount"] == 679.5

        # Verify transaction saved with 动用储蓄 and 储蓄目标:东京旅行基金
        db = _open_db(flask_app)
        try:
            row = db.execute("SELECT from_savings, tags FROM transactions WHERE id = ?", (tx_id,)).fetchone()
            assert row["from_savings"] == 1
            assert FROM_SAVINGS_TAG in row["tags"]
            assert f"{SAVINGS_GOAL_TAG_PREFIX}东京旅行基金" in row["tags"]
            assert "酒店" in row["tags"]
        finally:
            db.close()

        # Verify /records renders badge "动用储蓄 · 东京旅行基金"
        r_rec = logged_in_client.get("/records?q=订东京酒店")
        assert r_rec.status_code == 200
        rec_html = r_rec.get_data(as_text=True)
        assert "动用储蓄 · 东京旅行基金" in rec_html

        # 2. Edit record to switch savings_goal_id to g2_id -> tag updates cleanly
        r_edit = logged_in_client.post(
            f"/records/{tx_id}/edit",
            data={
                "type": "expense",
                "date": "2026-12-08",
                "amount": "320.50",
                "category": "旅行",
                "note": "订东京酒店",
                "from_savings": "1",
                "savings_goal_id": str(g2_id),
                "tags": "酒店, 动用储蓄, 储蓄目标:东京旅行基金",
            },
            headers={"X-Requested-With": "XMLHttpRequest", "Accept": "application/json"},
        )
        assert r_edit.status_code == 200
        assert r_edit.get_json()["ok"] is True
        assert extract_savings_goal_name(r_edit.get_json()["tags"]) == "应急备用金"

        # 3. Cross-user savings_goal_id must be safely ignored (no deduction, no name leak)
        r_cross = logged_in_client.post(
            "/transactions/add",
            data={
                "type": "expense",
                "date": "2026-12-08",
                "amount": "200.00",
                "category": "购物",
                "note": "跨用户目标测试",
                "from_savings": "1",
                "savings_goal_id": str(other_goal_id),
            },
            headers={"X-Requested-With": "XMLHttpRequest", "Accept": "application/json"},
        )
        assert r_cross.status_code == 200
        cross_tx_id = r_cross.get_json()["transaction"]["id"]
        created_tx_ids.append(cross_tx_id)

        db = _open_db(flask_app)
        try:
            cross_row = db.execute("SELECT from_savings, tags FROM transactions WHERE id = ?", (cross_tx_id,)).fetchone()
            assert cross_row["from_savings"] == 1
            assert FROM_SAVINGS_TAG in cross_row["tags"]
            assert extract_savings_goal_name(cross_row["tags"]) is None
            assert "他人私密储蓄" not in cross_row["tags"]

            other_goal_row = db.execute(
                "SELECT current_amount FROM savings_goals WHERE id = ?", (other_goal_id,)
            ).fetchone()
            assert float(other_goal_row["current_amount"]) == 900.0
        finally:
            db.close()

        # 4. Adding a savings transaction with savings_goal_id adds to goal balance
        r_sav = logged_in_client.post(
            "/transactions/add",
            data={
                "type": "savings",
                "date": "2026-12-08",
                "amount": "150.00",
                "category": "心愿基金",
                "note": "补充应急金",
                "savings_goal_id": str(g2_id),
            },
            headers={"X-Requested-With": "XMLHttpRequest", "Accept": "application/json"},
        )
        assert r_sav.status_code == 200
        sav_tx_id = r_sav.get_json()["transaction"]["id"]
        created_tx_ids.append(sav_tx_id)

        r_goals2 = logged_in_client.get("/api/savings-goals")
        goals_after = r_goals2.get_json()["goals"]
        g1_reconciled = next(g for g in goals_after if g["id"] == g1_id)
        g2_after = next(g for g in goals_after if g["id"] == g2_id)
        # Step 2 switched 320.50 expense from g1 -> g2 (refunding g1 back to 1000.0, deducting g2 to 179.5),
        # then step 4 added 150.0 savings to g2 -> 329.5.
        assert g1_reconciled["current_amount"] == 1000.0
        assert g2_after["current_amount"] == 329.5
    finally:
        logged_in_client.delete(f"/api/savings-goals/{g1_id}")
        logged_in_client.delete(f"/api/savings-goals/{g2_id}")
        db = _open_db(flask_app)
        try:
            for tid in created_tx_ids:
                db.execute("DELETE FROM transactions WHERE id = ?", (tid,))
            if other_goal_id is not None:
                db.execute("DELETE FROM savings_goals WHERE id = ?", (other_goal_id,))
            db.execute("DELETE FROM users WHERE id = ?", (other_user_id,))
            db.commit()
        finally:
            db.close()
