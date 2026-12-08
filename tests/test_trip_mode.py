import math
import sqlite3
import uuid
from datetime import datetime

import pytest
from werkzeug.security import generate_password_hash

from services.trip_service import (
    TRIP_TAG_PREFIX,
    convert_foreign_to_myr,
    create_trip,
    delete_trip,
    ensure_trips_table,
    extract_trip_name,
    get_active_trip,
    get_trip_summary,
    list_trips,
    set_active_trip,
    set_trip_tag,
    update_trip,
)


def _open_db(flask_app):
    conn = sqlite3.connect(flask_app.DB_PATH)
    conn.row_factory = sqlite3.Row
    return conn


# ---------------------------------------------------------------------------
# 1. Pure Helpers: Tags & Currency Conversion
# ---------------------------------------------------------------------------

def test_extract_and_set_trip_tag_preserves_other_tags():
    assert extract_trip_name(None) is None
    assert extract_trip_name("") is None
    assert extract_trip_name("餐饮, 聚餐") is None
    assert extract_trip_name("行程:东京五日游") == "东京五日游"
    assert extract_trip_name("动用储蓄, #行程：大阪之旅, 储蓄目标:旅行基金") == "大阪之旅"

    # Add trip tag while preserving 动用储蓄 and custom tags
    tags = set_trip_tag("动用储蓄, 储蓄目标:应急基金, 商务", "东京五日游")
    assert "动用储蓄" in tags
    assert "储蓄目标:应急基金" in tags
    assert "商务" in tags
    assert f"{TRIP_TAG_PREFIX}东京五日游" in tags
    assert extract_trip_name(tags) == "东京五日游"

    # Replace existing trip tag without losing other tags
    updated = set_trip_tag(tags, "京都自由行")
    assert "动用储蓄" in updated
    assert "储蓄目标:应急基金" in updated
    assert "商务" in updated
    assert "东京五日游" not in updated
    assert extract_trip_name(updated) == "京都自由行"

    # Remove trip tag cleanly
    removed = set_trip_tag(updated, None)
    assert extract_trip_name(removed) is None
    assert "动用储蓄" in removed
    assert "储蓄目标:应急基金" in removed
    assert "商务" in removed


def test_convert_foreign_to_myr_validation():
    assert convert_foreign_to_myr(1000, 0.03) == 30.0
    assert convert_foreign_to_myr("125.5", "3.45") == 432.98
    assert convert_foreign_to_myr(0, 4.5) == 0.0

    for bad_amt in (math.nan, math.inf, -math.inf, -10, "abc", True):
        with pytest.raises(ValueError):
            convert_foreign_to_myr(bad_amt, 1.0)

    for bad_rate in (math.nan, math.inf, -math.inf, 0, -0.5, "xyz", False):
        with pytest.raises(ValueError):
            convert_foreign_to_myr(100, bad_rate)


# ---------------------------------------------------------------------------
# 2. Service-level CRUD, Single-Active-Trip Invariant & Summary
# ---------------------------------------------------------------------------

def test_trip_service_crud_active_invariant_and_summary(flask_app, admin_user_id):
    db = _open_db(flask_app)
    created_tx_ids = []
    try:
        ensure_trips_table(db)

        t1 = create_trip(
            user_id=admin_user_id,
            name="东京美食行",
            emoji="🗼",
            budget=2000.0,
            start_date="2026-12-01",
            end_date="2026-12-06",
            currency="JPY",
            exchange_rate=0.03,
            is_active=True,
            db=db,
        )
        assert t1["is_active"] is True
        assert t1["currency"] == "JPY"
        assert t1["exchange_rate"] == 0.03

        t2 = create_trip(
            user_id=admin_user_id,
            name="槟城周末游",
            emoji="🍜",
            budget=500.0,
            is_active=True,
            db=db,
        )
        assert t2["is_active"] is True

        # Creating t2 as active must deactivate t1 (single-active-trip invariant)
        active = get_active_trip(admin_user_id, db)
        assert active is not None
        assert active["id"] == t2["id"]

        listed = list_trips(admin_user_id, db)
        active_trips = [x for x in listed if x["is_active"]]
        assert len(active_trips) == 1
        assert active_trips[0]["id"] == t2["id"]

        # Switch active back to t1
        activated = set_active_trip(admin_user_id, t1["id"], db)
        assert activated is not None
        assert activated["id"] == t1["id"]
        assert get_active_trip(admin_user_id, db)["id"] == t1["id"]

        # Deactivate all
        assert set_active_trip(admin_user_id, None, db) is None
        assert get_active_trip(admin_user_id, db) is None

        # Insert trip transactions for t1 (plus one deleted tx and one income tx that should be excluded)
        now_iso = datetime.now().isoformat()
        tx_rows = [
            (admin_user_id, "2026-12-02", "expense", "餐饮", 600.0, "一兰拉面", "行程:东京美食行", now_iso, None),
            (admin_user_id, "2026-12-03", "expense", "交通", 300.0, "西瓜卡充值", "动用储蓄, 行程:东京美食行", now_iso, None),
            (admin_user_id, "2026-12-04", "expense", "餐饮", 400.0, "筑地海鲜", "行程:东京美食行", now_iso, None),
            (admin_user_id, "2026-12-04", "expense", "购物", 999.0, "已删除", "行程:东京美食行", now_iso, now_iso),
            (admin_user_id, "2026-12-04", "income", "其他", 100.0, "退税", "行程:东京美食行", now_iso, None),
        ]
        for row in tx_rows:
            cur = db.execute(
                """
                INSERT INTO transactions (user_id, date, type, category, amount, note, tags, created_at, deleted_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                row,
            )
            created_tx_ids.append(cur.lastrowid)
        db.commit()

        summary = get_trip_summary(admin_user_id, t1["id"], db)
        assert summary is not None
        assert summary["total_spent"] == 1300.0
        assert summary["tx_count"] == 3
        assert summary["remaining_budget"] == 700.0
        assert summary["budget_ratio"] == round(1300.0 / 2000.0, 4)
        assert summary["is_over_budget"] is False

        # Category breakdown sorted descending: 餐饮 (1000) before 交通 (300)
        cats = summary["category_breakdown"]
        assert len(cats) == 2
        assert cats[0]["category"] == "餐饮"
        assert cats[0]["amount"] == 1000.0
        assert cats[0]["count"] == 2
        assert cats[0]["ratio"] == round(1000.0 / 1300.0, 4)
        assert cats[1]["category"] == "交通"
        assert cats[1]["amount"] == 300.0
        assert cats[1]["count"] == 1

        # Update trip budget to trigger over-budget state
        updated = update_trip(admin_user_id, t1["id"], budget=1000.0, db=db)
        assert updated is not None
        assert updated["total_spent"] == 1300.0
        assert updated["is_over_budget"] is True
        assert updated["remaining_budget"] == -300.0

        assert delete_trip(admin_user_id, t1["id"], db) is True
        assert delete_trip(admin_user_id, t2["id"], db) is True
        assert delete_trip(admin_user_id, t1["id"], db) is False
    finally:
        if created_tx_ids:
            placeholders = ",".join("?" for _ in created_tx_ids)
            db.execute(f"DELETE FROM transactions WHERE id IN ({placeholders})", created_tx_ids)
            db.commit()
        db.close()


# ---------------------------------------------------------------------------
# 3. REST API, Validation, Cross-User Isolation & Web Integration
# ---------------------------------------------------------------------------

def test_trip_api_crud_validation_and_page_render(logged_in_client, flask_app, admin_user_id):
    # Unauthenticated access rejected
    anon = flask_app.app.test_client()
    assert anon.get("/trips").status_code in (302, 401)
    assert anon.get("/api/trips").status_code in (302, 401)

    # Reject NaN / Infinity / negative budget / zero or blank exchange_rate on non-MYR with 400
    for bad_payload in (
        {"name": "Bad1", "budget": "NaN"},
        {"name": "Bad2", "budget": "Infinity"},
        {"name": "Bad3", "budget": -50},
        {"name": "Bad4", "currency": "JPY", "exchange_rate": "NaN"},
        {"name": "Bad5", "currency": "JPY", "exchange_rate": "Infinity"},
        {"name": "Bad6", "currency": "JPY", "exchange_rate": 0},
        {"name": "Bad7", "currency": "JPY", "exchange_rate": None},
        {"name": "Bad8", "currency": "JPY", "exchange_rate": ""},
        {"name": "", "budget": 100},
        {"name": " , ， ", "budget": 100},
    ):
        resp = logged_in_client.post("/api/trips", json=bad_payload)
        assert resp.status_code == 400, f"Expected 400 for {bad_payload}, got {resp.status_code}"

    # Create trip
    r_create = logged_in_client.post(
        "/api/trips",
        json={
            "name": "曼谷跨年行",
            "emoji": "🛺",
            "budget": 1800,
            "start_date": "2026-12-29",
            "end_date": "2027-01-03",
            "currency": "THB",
            "exchange_rate": 0.13,
            "is_active": True,
        },
    )
    assert r_create.status_code == 201
    trip = r_create.get_json()["trip"]
    trip_id = trip["id"]
    assert trip["is_active"] is True

    # GET /trips renders HTML page
    r_page = logged_in_client.get("/trips")
    assert r_page.status_code == 200
    html = r_page.get_data(as_text=True)
    assert "旅行账本" in html
    assert "曼谷跨年行" in html

    # Add transaction via /transactions/add with include_in_trip=1 -> auto-attaches active trip tag
    r_tx = logged_in_client.post(
        "/transactions/add",
        json={
            "type": "expense",
            "date": "2026-12-30",
            "category": "餐饮",
            "amount": 65.0,
            "note": "冬阴功汤",
            "tags": "动用储蓄",
            "include_in_trip": True,
        },
        headers={"X-Requested-With": "XMLHttpRequest", "Accept": "application/json"},
    )
    assert r_tx.status_code == 200
    tx_data = r_tx.get_json()
    assert tx_data["ok"] is True
    tx_id = tx_data["transaction"]["id"]
    assert tx_data["transaction"]["trip_name"] == "曼谷跨年行"
    assert "行程:曼谷跨年行" in tx_data["transaction"]["tags"]
    assert "动用储蓄" in tx_data["transaction"]["tags"]

    try:
        # Summary reflects the transaction
        r_sum = logged_in_client.get(f"/api/trips/{trip_id}/summary")
        assert r_sum.status_code == 200
        s_data = r_sum.get_json()
        assert s_data["total_spent"] == 65.0
        assert s_data["tx_count"] == 1
        assert s_data["category_breakdown"][0]["category"] == "餐饮"

        # Records page renders trip badge pill and hides raw #行程:... tag
        r_rec = logged_in_client.get("/records?partial_rows=1")
        assert r_rec.status_code == 200
        rec_html = r_rec.get_data(as_text=True)
        assert "✈️ 曼谷跨年行" in rec_html
        assert "#行程:曼谷跨年行" not in rec_html

        # PUT validation rejects NaN
        r_bad_put = logged_in_client.put(f"/api/trips/{trip_id}", json={"budget": "Infinity"})
        assert r_bad_put.status_code == 400

        # Deactivate & re-activate
        r_deact = logged_in_client.post("/api/trips/deactivate")
        assert r_deact.status_code == 200
        assert r_deact.get_json()["active_trip"] is None

        r_act = logged_in_client.post(f"/api/trips/{trip_id}/activate")
        assert r_act.status_code == 200
        assert r_act.get_json()["trip"]["is_active"] is True
    finally:
        # Clean up tx & trip
        logged_in_client.delete(f"/api/trips/{trip_id}")
        db = _open_db(flask_app)
        try:
            db.execute("DELETE FROM transactions WHERE id = ?", (tx_id,))
            db.commit()
        finally:
            db.close()


def test_trip_cross_user_isolation(logged_in_client, flask_app, admin_user_id):
    # Admin creates a trip
    r_create = logged_in_client.post(
        "/api/trips",
        json={"name": "Admin私密行程", "budget": 3000, "is_active": True},
    )
    assert r_create.status_code == 201
    admin_trip_id = r_create.get_json()["trip"]["id"]

    # Create second user directly in DB and log in with a separate test client
    other_uid = str(uuid.uuid4())
    other_username = f"trip_other_{other_uid[:8]}"
    db = _open_db(flask_app)
    try:
        db.execute(
            "INSERT INTO users (id, username, password_hash, created_at) VALUES (?, ?, ?, ?)",
            (other_uid, other_username, generate_password_hash("OtherPass123!"), datetime.now().isoformat()),
        )
        db.commit()
    finally:
        db.close()

    other_client = flask_app.app.test_client()
    with other_client.session_transaction() as sess:
        sess["logged_in"] = True
        sess["user_id"] = other_uid
        sess["username"] = other_username

    try:
        # Other user cannot see admin's trip
        r_list = other_client.get("/api/trips")
        assert r_list.status_code == 200
        assert all(t["id"] != admin_trip_id for t in r_list.get_json()["trips"])

        # Other user gets 404 on summary / update / activate / delete for admin's trip
        assert other_client.get(f"/api/trips/{admin_trip_id}/summary").status_code == 404
        assert other_client.put(f"/api/trips/{admin_trip_id}", json={"name": "Hacked"}).status_code == 404
        assert other_client.post(f"/api/trips/{admin_trip_id}/activate").status_code == 404
        assert other_client.delete(f"/api/trips/{admin_trip_id}").status_code == 404
    finally:
        logged_in_client.delete(f"/api/trips/{admin_trip_id}")
        db = _open_db(flask_app)
        try:
            db.execute("DELETE FROM users WHERE id = ?", (other_uid,))
            db.commit()
        finally:
            db.close()


def test_trip_rename_migrates_transaction_tags_and_sanitizes_commas(flask_app, admin_user_id):
    db = _open_db(flask_app)
    created_tx_ids = []
    trip_id = None
    try:
        ensure_trips_table(db)

        # Comma sanitization on create
        trip = create_trip(
            user_id=admin_user_id,
            name="Tokyo, Japan，2026",
            emoji="🗼",
            budget=3000.0,
            currency="JPY",
            exchange_rate=0.03,
            db=db,
        )
        trip_id = trip["id"]
        assert trip["name"] == "Tokyo Japan 2026"

        now_iso = datetime.now().isoformat()
        tx_rows = [
            (admin_user_id, "2026-12-02", "expense", "餐饮", 120.0, "拉面", "动用储蓄, 储蓄目标:旅行基金, 行程:tokyo japan 2026, 美食", now_iso),
            (admin_user_id, "2026-12-03", "expense", "交通", 80.0, "地铁", "行程:Tokyo Japan 2026", now_iso),
            (admin_user_id, "2026-12-03", "expense", "餐饮", 50.0, "无关消费", "行程:其他行程", now_iso),
        ]
        for row in tx_rows:
            cur = db.execute(
                """
                INSERT INTO transactions (user_id, date, type, category, amount, note, tags, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                row,
            )
            created_tx_ids.append(cur.lastrowid)
        db.commit()

        # Rename trip (with comma to verify sanitization on update too)
        renamed = update_trip(
            user_id=admin_user_id,
            trip_id=trip_id,
            name="关西, 大阪行",
            db=db,
        )
        assert renamed is not None
        assert renamed["name"] == "关西 大阪行"
        assert renamed["total_spent"] == 200.0
        assert renamed["tx_count"] == 2

        # Summary and list_trips both preserve linked transactions under new name
        summary = get_trip_summary(admin_user_id, trip_id, db)
        assert summary["total_spent"] == 200.0
        assert summary["tx_count"] == 2

        # Verify tags on first tx preserved other tags and migrated trip tag
        row0 = db.execute("SELECT tags FROM transactions WHERE id = ?", (created_tx_ids[0],)).fetchone()
        assert "动用储蓄" in row0["tags"]
        assert "储蓄目标:旅行基金" in row0["tags"]
        assert "美食" in row0["tags"]
        assert extract_trip_name(row0["tags"]) == "关西 大阪行"

        # Unrelated trip tx remains untouched
        row2 = db.execute("SELECT tags FROM transactions WHERE id = ?", (created_tx_ids[2],)).fetchone()
        assert extract_trip_name(row2["tags"]) == "其他行程"
    finally:
        if trip_id is not None:
            delete_trip(admin_user_id, trip_id, db)
        if created_tx_ids:
            placeholders = ",".join("?" for _ in created_tx_ids)
            db.execute(f"DELETE FROM transactions WHERE id IN ({placeholders})", created_tx_ids)
            db.commit()
        db.close()


def test_non_myr_trip_requires_valid_exchange_rate(flask_app, admin_user_id):
    db = _open_db(flask_app)
    trip_id = None
    try:
        ensure_trips_table(db)

        # Creating a non-MYR trip without exchange_rate or with blank/invalid rate must fail
        for bad_rate in (None, "", 0, -0.5, math.nan, math.inf):
            with pytest.raises(ValueError):
                create_trip(
                    user_id=admin_user_id,
                    name="首尔行",
                    currency="KRW",
                    exchange_rate=bad_rate,
                    db=db,
                )

        # MYR trip can omit exchange_rate and defaults to 1.0
        myr_trip = create_trip(user_id=admin_user_id, name="槟城行", currency="MYR", db=db)
        trip_id = myr_trip["id"]
        assert myr_trip["exchange_rate"] == 1.0

        # Switching MYR trip to non-MYR without providing a valid exchange_rate must fail
        with pytest.raises(ValueError):
            update_trip(user_id=admin_user_id, trip_id=trip_id, currency="JPY", exchange_rate=None, db=db)

        # Switching to non-MYR with valid rate succeeds
        jpy_trip = update_trip(user_id=admin_user_id, trip_id=trip_id, currency="JPY", exchange_rate=0.0295, db=db)
        assert jpy_trip["currency"] == "JPY"
        assert jpy_trip["exchange_rate"] == 0.0295

        # Updating only budget on existing JPY trip keeps its exchange_rate
        budget_updated = update_trip(user_id=admin_user_id, trip_id=trip_id, budget=1500.0, db=db)
        assert budget_updated["currency"] == "JPY"
        assert budget_updated["exchange_rate"] == 0.0295
        assert budget_updated["budget"] == 1500.0
    finally:
        if trip_id is not None:
            delete_trip(admin_user_id, trip_id, db)
        db.close()
