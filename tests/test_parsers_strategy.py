from services.parsers.tng_parser import TouchNGoParser
from services.parsers.maybank_parser import MaybankParser
from services.parsers.grab_parser import GrabParser
from services.parsers.bank_card_parser import BankCardParser
from services.parsers.shopee_parser import ShopeeParser
from services.parsers.registry import NotificationParserComposite, _PARSER_REGISTRY
from services.notification_service import parse_auto_track_notification


def test_tng_parser_payment():
    parser = TouchNGoParser()
    text = "Touch 'n Go eWallet: You have paid RM 25.50 to FamilyMart on 2026-03-15."
    assert parser.can_handle(text) is True
    res = parser.parse(text)
    assert res is not None
    assert res.amount == 25.50
    assert res.type == "expense"
    assert "FamilyMart" in res.merchant
    assert res.channel == "TnG"


def test_tng_parser_refund():
    parser = TouchNGoParser()
    text = "Touch 'n Go eWallet: Payment refunded of RM 120.00 from PETRONAS."
    assert parser.can_handle(text) is True
    res = parser.parse(text)
    assert res is not None
    assert res.amount == 120.00
    assert res.type == "income"
    assert res.is_refund is True


def test_maybank_parser():
    parser = MaybankParser()
    text = "MAE by Maybank2u: RM 45.00 transferred to Ah Seng via DuitNow."
    assert parser.can_handle(text) is True
    res = parser.parse(text)
    assert res is not None
    assert res.amount == 45.00
    assert res.type == "expense"
    assert "Ah Seng" in res.merchant


def test_grab_parser():
    parser = GrabParser()
    text = "GrabPay: You paid RM 18.90 for your GrabFood order."
    assert parser.can_handle(text) is True
    res = parser.parse(text)
    assert res is not None
    assert res.amount == 18.90
    assert res.type == "expense"
    assert res.category == "餐饮"


def test_bank_card_parser():
    parser = BankCardParser()
    text = "Public Bank: RM 150.00 spent at UNIQULO on 12/03 with card ending 8888."
    assert parser.can_handle(text) is True
    res = parser.parse(text)
    assert res is not None
    assert res.amount == 150.00
    assert res.type == "expense"
    assert "UNIQULO" in res.merchant


def test_composite_promo_and_internal_transfer_filtering():
    composite = NotificationParserComposite()

    # 1. 营销广告
    promo_text = "Apply online today for Public Bank Credit Card and get 100% cashback! T&Cs apply."
    res_promo = composite.parse(promo_text)
    assert res_promo is not None
    assert res_promo.is_promo is True

    # 2. 内部划转
    transfer_text = "Touch 'n Go eWallet: RM 50.00 cashed in into your GO+ account."
    res_transfer = composite.parse(transfer_text)
    assert res_transfer is not None
    assert res_transfer.is_internal_transfer is True


def test_backward_compatibility_parse_auto_track_notification():
    """验证顶层函数 parse_auto_track_notification 依然返回原版字典结构"""
    raw_text = "Touch 'n Go eWallet: You have paid RM 35.00 to Shell."
    d = parse_auto_track_notification(raw_text)
    assert isinstance(d, dict)
    assert d["amount"] == 35.00
    assert d["type"] == "expense"
    assert d["category"] == "交通"  # 经由商户映射表成功强化
    assert "Shell" in d["note"]


def test_registry_has_auto_registered_parsers():
    """验证装饰器已成功自动注册策略类"""
    assert len(_PARSER_REGISTRY) >= 4


def test_shopee_promo_containing_grab_is_rejected():
    """验证包含 grab 动词的电商/Shopee营销通知不会被当作 Grab 交易，并被识别为广告"""
    parser = GrabParser()
    composite = NotificationParserComposite()

    t1 = "Time to REBUT RM500! Tebus Baucar Padu RM500 NOW & grab Yamaha Motor @ RM10 + Baucar Gempak 30% OFF!"
    t2 = "Dreame Super Brand Day ✨ Grab the new arrival AQUA20 Robot Vacuum & more + RM300 OFF. Upgrade to Dreame now!"
    t3 = "50% OFF + PS5 at RM10! 😍 Claim 50% OFF + Free Shipping to checkout PS5 @ RM10 & Casio Men Watch @ RM106 NOW!"
    t4 = "MONTIGO @ RM10!! 😄 SAVE up to 50% OFF on MONTIGO Whimsical Bottle + Free Shipping! Add to cart NOW! 🛒"

    # Grab 策略绝不接管此类营销文案
    assert parser.can_handle(t1) is False
    assert parser.can_handle(t2) is False

    # 复合解析器将其正确判定为营销广告
    for text in [t1, t2, t3, t4]:
        res = composite.parse(text)
        assert res is not None, f"Expected promo parsed for: {text}"
        assert res.is_promo is True, f"Expected is_promo=True for: {text}"

    # 顶层包装函数一致性
    p1 = parse_auto_track_notification(t1)
    assert p1 is not None and p1.get('is_promo') is True
    p2 = parse_auto_track_notification(t2)
    assert p2 is not None and p2.get('is_promo') is True


def test_auto_track_deduplication(client, admin_user_id):
    """验证完全相同的通知重复提交时触发防重机制，杜绝多次记账"""
    text = "Touch 'n Go eWallet: You have paid RM 9.00 to Golden Roastery."
    headers = {"X-API-KEY": "test-auto-track-key", "Content-Type": "application/json"}

    # 第 1 次提交：成功入账
    r1 = client.post("/api/auto-track", json={"text": text, "user_id": admin_user_id}, headers=headers)
    assert r1.status_code == 201
    d1 = r1.get_json()
    assert d1["ok"] is True
    assert d1["verdict"] == "accepted"
    tx_id = d1["transaction_id"]

    # 第 2 次提交（模拟离线队列重试或网络重复报送）：幂等拦截
    r2 = client.post("/api/auto-track", json={"text": text, "user_id": admin_user_id}, headers=headers)
    assert r2.status_code == 200
    d2 = r2.get_json()
    assert d2["ok"] is True
    assert d2["verdict"] == "duplicate_ignored"
    assert d2["transaction_id"] == tx_id


def test_auto_track_multi_user_isolation(client, admin_user_id, flask_app):
    """验证多用户通过 username 指定记账时，数据严格隔离且不可互相越权查看"""
    import uuid
    from werkzeug.security import generate_password_hash
    import sqlite3

    db = sqlite3.connect(flask_app.DB_PATH)
    db.row_factory = sqlite3.Row
    alice_id = str(uuid.uuid4())
    db.execute(
        "INSERT INTO users (id, username, password_hash, created_at) VALUES (?, ?, ?, ?)",
        (alice_id, "alice", generate_password_hash("Pass123!"), "2026-09-15T00:00:00")
    )
    db.commit()

    headers = {"X-API-KEY": "test-auto-track-key", "Content-Type": "application/json"}
    text = "Touch 'n Go eWallet: You have paid RM 15.00 to Kinokuniya Bookstore."

    # 手机端/Webhook 携带 username=alice 上报
    res = client.post("/api/auto-track", json={"text": text, "username": "alice"}, headers=headers)
    assert res.status_code == 201
    d = res.get_json()
    assert d["ok"] is True
    assert d["verdict"] == "accepted"
    tx_id = d["transaction_id"]

    # 1. 验证交易在数据库中严格归属于 alice
    row = db.execute("SELECT user_id, amount, note FROM transactions WHERE id = ?", (tx_id,)).fetchone()
    assert row["user_id"] == alice_id
    assert row["amount"] == 15.00
    assert "Kinokuniya" in row["note"]

    # 2. 验证 admin 账号的明细中完全没有这笔记录，且 tx_id 绝不在 admin 交易列表中
    admin_rows = db.execute("SELECT id FROM transactions WHERE user_id = ? AND note LIKE '%Kinokuniya%'", (admin_user_id,)).fetchall()
    assert len(admin_rows) == 0
    all_admin_tx_ids = [r["id"] for r in db.execute("SELECT id FROM transactions WHERE user_id = ?", (admin_user_id,)).fetchall()]
    assert tx_id not in all_admin_tx_ids
    db.close()

    # 3. 验证 alice 登录后打开 /auto-track 页面时，生成的 Webhook 地址自动包含其专属 username
    with client.session_transaction() as sess:
        sess["logged_in"] = True
        sess["user_id"] = alice_id
        sess["username"] = "alice"

    page_resp = client.get("/auto-track")
    assert page_resp.status_code == 200
    html = page_resp.get_data(as_text=True)
    assert "username=alice" in html
    assert "专属绑定用户：alice" in html


def test_auto_track_dual_channel_deduplication(client, admin_user_id):
    """验证电子钱包消费 + 银行卡扣款短信双通道到达时，自动智能识别重复并忽略，同时保留具体商户名"""
    headers = {"X-API-KEY": "test-auto-track-key", "Content-Type": "application/json"}

    # 1. 钱包端扣款通知（商户为 Shell）
    t_wallet = "Touch 'n Go eWallet: You have paid RM 35.00 to Shell Bangsar."
    r1 = client.post("/api/auto-track", json={"text": t_wallet, "user_id": admin_user_id}, headers=headers)
    assert r1.status_code == 201
    d1 = r1.get_json()
    assert d1["verdict"] == "accepted"
    tx_id = d1["transaction_id"]

    # 2. 银行卡扣款短信（商户为通用渠道名 TNG DIGITAL）在短时间内紧随而至
    t_bank = "RM 35.00 spent at TNG DIGITAL on your card."
    r2 = client.post("/api/auto-track", json={"text": t_bank, "user_id": admin_user_id}, headers=headers)
    assert r2.status_code == 200
    d2 = r2.get_json()
    assert d2["ok"] is True
    assert d2["verdict"] == "duplicate_ignored"
    assert d2["transaction_id"] == tx_id


def test_bank_to_wallet_reload_is_internal_transfer(client, admin_user_id):
    """验证商业银行转账/充值至 Touch'n Go 或 Grab 识别为内部资金划转，不计入日常消费支出"""
    headers = {"X-API-KEY": "test-auto-track-key", "Content-Type": "application/json"}
    t_reload = "Maybank: RM 100.00 transferred to TNG DIGITAL SDN BHD."

    r = client.post("/api/auto-track", json={"text": t_reload, "user_id": admin_user_id}, headers=headers)
    assert r.status_code == 200
    d = r.get_json()
    assert d["verdict"] == "ignored_internal_transfer"


def test_api_sync_transactions_deduplication(client, admin_user_id):
    """验证离线记账批量同步接口幂等性，重复上报时不生成多重重复记录"""
    headers = {"X-API-KEY": "test-auto-track-key", "Content-Type": "application/json"}
    tx_item = {
        "local_id": 999,
        "date": "2026-09-29",
        "type": "expense",
        "amount": 28.50,
        "note": "Kopitiam Test Sync",
        "category": "餐饮"
    }

    # 第 1 次同步
    r1 = client.post("/api/transactions/sync", json={"username": "admin", "transactions": [tx_item]}, headers=headers)
    assert r1.status_code == 200
    assert r1.get_json()["synced_count"] == 1

    # 第 2 次重复同步（模拟网络重试）
    r2 = client.post("/api/transactions/sync", json={"username": "admin", "transactions": [tx_item]}, headers=headers)
    assert r2.status_code == 200
    # 仍返回 1 确认已同步以供客户端清理，但数据库不重复新增
    assert r2.get_json()["synced_count"] == 1


def test_tng_deducted_notification_format():
    """验证 Touch'n Go eWallet 常见扣款通知格式（含双倍商户名清洗与餐饮自动归类）"""
    text = "Payment To: KING ECONOMY BEE HOON KING ECONOMY BEE HOON: RM10.00 has been deducted from your TNG e-wallet. Merchant Reference No. MGTWFIFI"
    parsed = parse_auto_track_notification(text)
    assert parsed is not None
    assert parsed["amount"] == 10.0
    assert parsed["type"] == "expense"
    assert parsed["note"] == "KING ECONOMY BEE HOON"
    assert parsed["category"] == "餐饮"
    assert parsed["channel"] == "TnG"


def test_auto_track_concurrent_idempotency(client, admin_user_id):
    """验证多线程并发重试或离线队列突发重试时，严格幂等拦截并发穿透，保证只记一笔账"""
    import threading
    import uuid

    uid = uuid.uuid4().hex[:6]
    text = f"Payment To: WARUNG {uid}: RM 15.00 has been deducted from your TNG e-wallet. Merchant Reference No. {uid}"
    headers = {"X-API-KEY": "test-auto-track-key", "Content-Type": "application/json"}

    results = []

    def send_request():
        res = client.post("/api/auto-track", json={"text": text, "user_id": admin_user_id}, headers=headers)
        results.append((res.status_code, res.get_json()["verdict"]))

    t1 = threading.Thread(target=send_request)
    t2 = threading.Thread(target=send_request)
    t1.start()
    t2.start()
    t1.join()
    t2.join()

    # 两个并发请求必须恰好一个 accepted (201)，一个 duplicate_ignored (200)
    statuses = sorted([r[0] for r in results])
    verdicts = sorted([r[1] for r in results])
    assert statuses == [200, 201]
    assert verdicts == ["accepted", "duplicate_ignored"]


def test_shopee_cashback_promo_is_rejected(client, admin_user_id):
    """验证包含 DuitNow QR 和金额的 Shopee 返现广告会被可靠拦截为营销推广，绝不入账"""
    raw_ad_text = "RM6 Just for You! 💰 RM6 Cashback, no min. spend! 💰 Pay with DuitNow QR this Oct. Limited redemptions."
    shopee_ad_text = f"Shopee: {raw_ad_text}"

    # 1. 策略层验证（显式 Shopee 渠道通知）
    shopee_parser = ShopeeParser()
    assert shopee_parser.can_handle(shopee_ad_text) is True
    res = shopee_parser.parse(shopee_ad_text)
    assert res is not None
    assert res.is_promo is True

    # 2. 复合引擎验证（即使通知仅为纯广告文本未带前缀，也必须被拦截）
    composite = NotificationParserComposite()
    c_res = composite.parse(raw_ad_text)
    assert c_res is not None
    assert c_res.is_promo is True

    # 3. auto_track 接口级端到端验证
    headers = {"X-API-KEY": "test-auto-track-key", "Content-Type": "application/json"}
    resp = client.post("/api/auto-track", json={"text": raw_ad_text, "user_id": admin_user_id}, headers=headers)
    assert resp.status_code == 200
    data = resp.get_json()
    assert data["ok"] is False
    assert data["verdict"] == "rejected_promo"


def test_shopee_genuine_payment():
    """验证 Shopee / ShopeePay 真实扣款通知正常解析入账"""
    text = "ShopeePay: You have successfully paid RM 18.50 to FamilyMart."
    shopee_parser = ShopeeParser()
    assert shopee_parser.can_handle(text) is True
    res = shopee_parser.parse(text)
    assert res is not None
    assert res.is_promo is False
    assert res.amount == 18.50
    assert "FamilyMart" in res.merchant
    assert res.channel == "shopeepay"


def test_tng_reward_points_is_rejected():
    """验证 TNG/电子钱包积分奖励通知被识别为非动账营销通知"""
    text = "You've just earned 8 points! You've received 8 points from your transaction! Use them now to redeem great rewards."
    composite = NotificationParserComposite()
    res = composite.parse(text)
    assert res is not None
    assert res.is_promo is True


def test_tng_friend_cash_in_is_not_blocked(client, admin_user_id):
    """验证朋友通过 DuitNow 或 Cash In 转入资金绝不被误判为内部充值，而是被正确识别为收款入账"""
    headers = {"X-API-KEY": "test-auto-track-key", "Content-Type": "application/json"}
    t_friend = "Touch 'n Go eWallet: Cashed in RM 50.00 from TAN AH KOW via DuitNow Transfer."

    r = client.post("/api/auto-track", json={"text": t_friend, "user_id": admin_user_id}, headers=headers)
    assert r.status_code in (200, 201)
    d = r.get_json()
    assert d["ok"] is True
    assert d["verdict"] in ("accepted", "offset_success")
    assert d["parsed"]["amount"] == 50.0
    assert "TAN AH KOW" in d["parsed"]["merchant"]


def test_self_transfer_via_bank_holder_name(client, admin_user_id, flask_app):
    """验证配置本人银行户名后，自己从银行转入钱包自动识别为本人自转，不虚增收入"""
    from core.db import update_user_settings, get_db

    with flask_app.app.app_context():
        db = get_db()
        update_user_settings(admin_user_id, {"bank_holder_names": "LOH SIANG, SIANG LOH"}, db=db)

    headers = {"X-API-KEY": "test-auto-track-key", "Content-Type": "application/json"}
    t_self = "Touch 'n Go eWallet: DuitNow Transfer from LOH SIANG: You have received RM 100.00."

    r = client.post("/api/auto-track", json={"text": t_self, "user_id": admin_user_id}, headers=headers)
    assert r.status_code == 200
    d = r.get_json()
    assert d["ok"] is True
    assert d["verdict"] == "ignored_internal_transfer"
    assert d.get("is_self_transfer") is True


def test_public_bank_parser_gxbank_on_hold():
    """验证从 Public Bank 转出至 GXBank 数字银行触发 on_hold 待确认暂存"""
    from services.parsers.public_bank_parser import PublicBankParser
    parser = PublicBankParser()
    text = "Money Sent PBB. You have made a DuitNow Online Banking/Wallets Payment of RM1,500.00 to GX BANK BERHAD."

    assert parser.can_handle(text) is True
    res = parser.parse(text)
    assert res is not None
    assert res.amount == 1500.00
    assert res.type == "expense"
    assert "GX BANK BERHAD" in res.merchant
    assert res.is_on_hold is True
    assert "GX BANK BERHAD" in res.on_hold_reason


def test_public_bank_parser_tng_digital_on_hold():
    """验证从 Public Bank 充值 Touch 'n Go 钱包触发 on_hold 待确认暂存"""
    from services.parsers.public_bank_parser import PublicBankParser
    parser = PublicBankParser()
    text = "Money Sent PBB. You have made a DuitNow Online Banking/Wallets Payment of RM50.00 to TNG DIGITAL SDN BHD."

    assert parser.can_handle(text) is True
    res = parser.parse(text)
    assert res is not None
    assert res.amount == 50.00
    assert res.is_on_hold is True


def test_public_bank_parser_qr_expense():
    """验证 Public Bank DuitNow QR 实体商户消费正常直接入账"""
    from services.parsers.public_bank_parser import PublicBankParser
    parser = PublicBankParser()
    text = "Money Sent PBB. You have made a DuitNow QR Payment of RM15.00 to RESTORAN HUA XING."

    assert parser.can_handle(text) is True
    res = parser.parse(text)
    assert res is not None
    assert res.amount == 15.00
    assert res.type == "expense"
    assert res.is_on_hold is False
    assert "RESTORAN HUA XING" in res.merchant


def test_public_bank_parser_received_income():
    """验证 Public Bank 收到转账入账"""
    from services.parsers.public_bank_parser import PublicBankParser
    parser = PublicBankParser()
    text = "Money Received PBB. You have received RM300.00 from CHONG WEI via DuitNow."

    assert parser.can_handle(text) is True
    res = parser.parse(text)
    assert res is not None
    assert res.amount == 300.00
    assert res.type == "income"
    assert res.is_on_hold is False
    assert "CHONG WEI" in res.merchant


def test_auto_track_gxbank_triggers_on_hold_and_confirm_workflow(client, admin_user_id, flask_app):
    """验证转账至 GXBank 进入待确认暂存队列，不破坏月度支出统计，且支持一键忽略或确认为真实支出"""
    from core.db import get_db

    headers = {"X-API-KEY": "test-auto-track-key", "Content-Type": "application/json"}
    raw_pbb = "Money Sent PBB. You have made a DuitNow Online Banking/Wallets Payment of RM1,500.00 to GX BANK BERHAD."

    # 1. 提交通知到 /api/auto-track
    r = client.post("/api/auto-track", json={"text": raw_pbb, "user_id": admin_user_id}, headers=headers)
    assert r.status_code == 200
    d = r.get_json()
    assert d["ok"] is True
    assert d["verdict"] == "on_hold"
    pending_id = d.get("pending_id")
    assert pending_id is not None

    # 2. 验证财务安全门禁：transactions 表中坚决不增加这笔 GX Bank 转账支出
    with flask_app.app.app_context():
        db = get_db()
        tx_row = db.execute(
            "SELECT COUNT(*) as cnt FROM transactions WHERE user_id = ? AND (note LIKE '%GX BANK%' OR note LIKE '%GXBank%')",
            (str(admin_user_id),)
        ).fetchone()
        assert tx_row["cnt"] == 0

        # 3. 验证 pending_transactions 表中正确暂存
        pending_row = db.execute(
            "SELECT * FROM pending_transactions WHERE id = ?",
            (pending_id,)
        ).fetchone()
        assert pending_row is not None
        assert pending_row["status"] == "on_hold"
        assert pending_row["amount"] == 1500.0

    # 4. 获取待确认转账列表 API（通过登录 session）
    with client.session_transaction() as sess:
        sess['user_id'] = admin_user_id
        sess['username'] = 'admin'
        sess['logged_in'] = True

    r_list = client.get("/api/pending-transactions")
    assert r_list.status_code == 200
    d_list = r_list.get_json()
    assert d_list["ok"] is True
    assert any(item["id"] == pending_id for item in d_list["items"])

    # 5. 测试用户一键忽略 (本人自转/储蓄)
    r_ignore = client.post(f"/api/pending-transactions/{pending_id}/ignore")
    assert r_ignore.status_code == 200
    assert r_ignore.get_json()["ok"] is True

    with flask_app.app.app_context():
        db = get_db()
        updated_pending = db.execute("SELECT status FROM pending_transactions WHERE id = ?", (pending_id,)).fetchone()
        assert updated_pending["status"] == "ignored"

        # 再次确保 transactions 表仍然没有这笔支出
        tx_cnt = db.execute(
            "SELECT COUNT(*) as cnt FROM transactions WHERE user_id = ? AND (note LIKE '%GX BANK%' OR note LIKE '%GXBank%')",
            (str(admin_user_id),)
        ).fetchone()
        assert tx_cnt["cnt"] == 0

    # 6. 测试另一笔转账通过 confirm 确认为正式支出
    raw_pbb_2 = "Money Sent PBB. You have made a DuitNow Online Banking/Wallets Payment of RM88.00 to TNG DIGITAL SDN BHD."
    r2 = client.post("/api/auto-track", json={"text": raw_pbb_2, "user_id": admin_user_id}, headers=headers)
    assert r2.status_code == 200
    p2_id = r2.get_json()["pending_id"]

    r_confirm = client.post(f"/api/pending-transactions/{p2_id}/confirm", json={"category": "交通", "note": "TNG 充值用于过路费"})
    assert r_confirm.status_code == 200
    d_conf = r_confirm.get_json()
    assert d_conf["ok"] is True
    assert d_conf["transaction_id"] is not None

    with flask_app.app.app_context():
        db = get_db()
        new_tx = db.execute("SELECT * FROM transactions WHERE id = ?", (d_conf["transaction_id"],)).fetchone()
        assert new_tx is not None
        assert new_tx["amount"] == 88.0
        assert new_tx["category"] == "交通"
        assert new_tx["source"] in ("notification", "auto_track_confirmed")


def test_public_bank_parser_card_transaction_alert():
    """验证 Public Bank 银行卡/借记卡扣款通知成功解析，并自动剔除店号数字且智能分类至餐饮"""
    from services.parsers.public_bank_parser import PublicBankParser
    from services.notification_service import parse_auto_track_notification

    raw_text = "Card Transaction Alert PBB/PIBB: Thank you for using your cd ending 1515 @ McDonalds 101041 RM13.95 Oct27 07:42pm. Pls call Public Bank if you didn't use it."
    parser = PublicBankParser()
    assert parser.can_handle(raw_text) is True
    res = parser.parse(raw_text)
    assert res is not None
    assert res.amount == 13.95
    assert res.type == "expense"
    assert res.merchant == "McDonalds"
    assert res.channel == "Public Bank"
    assert res.is_on_hold is False

    top_result = parse_auto_track_notification(raw_text)
    assert top_result is not None
    assert top_result["amount"] == 13.95
    assert top_result["type"] == "expense"
    assert top_result["category"] == "餐饮"
    assert top_result["merchant"] == "McDonalds"


def test_tng_parser_refund_and_rebate():
    """验证 Touch'n Go 预授权/加油退款与返现回扣通知均能准确识别为收入退款或返现"""
    parser = TouchNGoParser()

    refund_text = "Touch 'n Go eWallet: Payment of RM150.00 from PETRONAS has been refunded to your eWallet."
    res_refund = parser.parse(refund_text)
    assert res_refund is not None
    assert res_refund.type == "income"
    assert res_refund.category == "退款"
    assert res_refund.amount == 150.0
    assert res_refund.is_refund is True

    rebate_text = "Touch 'n Go eWallet: Cashback of RM 2.50 from PETRONAS credited to your eWallet."
    res_rebate = parser.parse(rebate_text)
    assert res_rebate is not None
    assert res_rebate.type == "income"
    assert res_rebate.category == "返现"
    assert res_rebate.amount == 2.5
    assert res_rebate.is_refund is True


def test_public_bank_to_moomoo_transfer_is_internal_transfer():
    """验证 Public Bank 转账至 Moomoo Malaysia 投资账户自动识别为内部划转（待核实自转）"""
    from services.parsers.public_bank_parser import PublicBankParser

    text = "Money Sent PBB. You have made a DuitNow Online Banking/Wallets Payment of RM500.00 to MOOMOO MALAYSIA."
    parser = PublicBankParser()
    res = parser.parse(text)
    assert res is not None
    assert res.amount == 500.0
    assert res.category == "转账/充值"
    assert res.is_on_hold is True
    assert res.channel == "Public Bank"


def test_public_bank_to_gxbank_transfer_on_hold_and_category():
    """验证 Public Bank DuitNow 转账至 GX BANK BERHAD 解析为 is_on_hold=True 且 category='转账/充值'"""
    from services.parsers.public_bank_parser import PublicBankParser

    text = "Money Sent PBB. You have made a DuitNow Online Banking/Wallets Payment of RM250.00 to GX BANK BERHAD."
    parser = PublicBankParser()
    assert parser.can_handle(text) is True
    res = parser.parse(text)
    assert res is not None
    assert res.amount == 250.0
    assert res.type == "expense"
    assert res.is_on_hold is True
    assert res.category == "转账/充值"
    assert res.channel == "Public Bank"


def test_normalize_channel_gxbank_moomoo_and_digital_banks():
    """验证 normalize_channel 正确归一化 gxbank、moomoo 及其他马来西亚数字银行/钱包渠道"""
    from services.source_tracking_service import normalize_channel, CHANNEL_DEFINITIONS

    # GXBank
    assert normalize_channel(None, package_name="my.com.gxbank.app") == "gxbank"
    assert normalize_channel(None, raw_text="GXBank: You have paid RM 12.00 to Zus Coffee.") == "gxbank"
    assert normalize_channel("GXBank") == "gxbank"
    assert "gxbank" in CHANNEL_DEFINITIONS
    assert CHANNEL_DEFINITIONS["gxbank"]["color"] == "#7c3aed"

    # Moomoo
    assert normalize_channel(None, package_name="com.moomoo.trade") == "moomoo"
    assert normalize_channel(None, raw_text="Moomoo: Deposit of RM 500.00 received.") == "moomoo"
    assert normalize_channel("Moomoo") == "moomoo"

    # Boost Bank, AEON Bank, Wise, BigPay
    assert normalize_channel(None, package_name="com.boost.my") == "boost_bank"
    assert normalize_channel("Boost Bank") == "boost_bank"
    assert normalize_channel(None, package_name="my.com.aeonbank.app") == "aeon_bank"
    assert normalize_channel("AEON Bank") == "aeon_bank"
    assert normalize_channel(None, package_name="com.transferwise.android") == "wise"
    assert normalize_channel("Wise") == "wise"
    assert normalize_channel(None, package_name="com.bigpay.android") == "bigpay"

    # International wallets & banks
    assert normalize_channel(None, package_name="com.eg.android.AlipayGphone") == "alipay"
    assert normalize_channel("支付宝") == "alipay"
    assert normalize_channel(None, package_name="com.tencent.mm") == "wechat"
    assert normalize_channel("WeChat Pay") == "wechat"
    assert normalize_channel(None, package_name="co.youtrip.app") == "youtrip"
    assert normalize_channel(None, package_name="com.revolut.revolut") == "revolut"
    assert normalize_channel("PayPal") == "paypal"
    assert normalize_channel("DBS") == "dbs"
    assert normalize_channel("BigPay") == "bigpay"
    assert normalize_channel(None, package_name="th.co.truemoney.wallet") == "truemoney"
    assert normalize_channel("TrueMoney") == "truemoney"
    assert normalize_channel(None, raw_text="TrueMoney Wallet: Paid THB 120.00") == "truemoney"
    assert normalize_channel(None, package_name="com.linecorp.linepay") == "linepay"
    assert normalize_channel("LINE Pay") == "linepay"
    assert normalize_channel(None, raw_text="LINE Pay payment of TWD 250 completed") == "linepay"
    assert normalize_channel(None, package_name="jp.ne.paypay.android.app") == "paypay"
    assert normalize_channel("PayPay") == "paypay"
    assert normalize_channel(None, raw_text="PayPay: Paid JPY 850 at Lawson") == "paypay"

    # CHANNEL_DEFINITIONS parity for all 9 international channels
    intl_channels = [
        "alipay", "wechat", "youtrip", "revolut", "paypal",
        "dbs", "truemoney", "linepay", "paypay",
    ]
    for ch in intl_channels:
        assert ch in CHANNEL_DEFINITIONS, f"{ch} missing from CHANNEL_DEFINITIONS"
        assert CHANNEL_DEFINITIONS[ch]["id"] == ch


def test_resolve_account_for_channel_new_channels_and_fallback():
    """验证 resolve_account_for_channel 支持全部 15 个新增渠道（含 direct 与 else 回退分支）"""
    import sqlite3
    from services.source_tracking_service import resolve_account_for_channel

    db = sqlite3.connect(":memory:")
    db.row_factory = sqlite3.Row
    db.execute(
        "CREATE TABLE accounts (id INTEGER PRIMARY KEY, user_id TEXT, name TEXT, type TEXT, is_active INTEGER)"
    )

    accounts = [
        (1, "u1", "Moomoo MY", "investment", 1),
        (2, "u1", "GXBank Savings", "bank", 1),
        (3, "u1", "Boost Bank", "bank", 1),
        (4, "u1", "AEON Bank", "bank", 1),
        (5, "u1", "Wise Multi-Currency", "e_wallet", 1),
        (6, "u1", "Big Pay Card", "e_wallet", 1),
        (7, "u1", "Alipay 支付宝", "e_wallet", 1),
        (8, "u1", "WeChat Pay 微信", "e_wallet", 1),
        (9, "u1", "YouTrip Travel", "e_wallet", 1),
        (10, "u1", "Revolut Card", "e_wallet", 1),
        (11, "u1", "PayPal USD", "e_wallet", 1),
        (12, "u1", "DBS Multiplier", "bank", 1),
        (13, "u1", "TrueMoney TH", "e_wallet", 1),
        (14, "u1", "LINE Pay", "e_wallet", 1),
        (15, "u1", "PayPay JP", "e_wallet", 1),
    ]
    db.executemany("INSERT INTO accounts VALUES (?, ?, ?, ?, ?)", accounts)

    direct_cases = [
        ("moomoo", 1),
        ("gxbank", 2),
        ("boost_bank", 3),
        ("aeon_bank", 4),
        ("wise", 5),
        ("bigpay", 6),
        ("alipay", 7),
        ("wechat", 8),
        ("youtrip", 9),
        ("revolut", 10),
        ("paypal", 11),
        ("dbs", 12),
        ("truemoney", 13),
        ("linepay", 14),
        ("paypay", 15),
    ]
    for chan, expected_id in direct_cases:
        assert resolve_account_for_channel(db, "u1", channel=chan) == expected_id

    fallback_cases = [
        ("Paid via Moomoo", 1),
        ("GX Bank transfer", 2),
        ("Boost Bank savings", 3),
        ("AEON Bank debit", 4),
        ("Wise card spend", 5),
        ("Big Pay reload", 6),
        ("支付宝消费", 7),
        ("微信支付商户", 8),
        ("YouTrip overseas", 9),
        ("Revolut FX", 10),
        ("PayPal checkout", 11),
        ("DBS digibank", 12),
        ("TrueMoney QR", 13),
        ("LINE Pay order", 14),
        ("PayPay scan", 15),
    ]
    for note_text, expected_id in fallback_cases:
        assert resolve_account_for_channel(db, "u1", channel="duitnow", note=note_text) == expected_id

    db.close()


def test_normalize_channel_and_public_bank_no_false_positives():
    """验证 normalize_channel 与 PublicBankParser 不会因 otherwise/future/booster/wisetech 误匹配"""
    from services.source_tracking_service import normalize_channel
    from services.parsers.public_bank_parser import PublicBankParser

    # Word-boundary & package-name false positive guards
    assert normalize_channel(None, raw_text="Please confirm, otherwise ignore this alert.") is None
    assert normalize_channel(None, raw_text="Keep this receipt for future reference.") is None
    assert normalize_channel(None, package_name="com.samsung.gamebooster") is None
    assert normalize_channel(None, package_name="com.wisetech.app") is None

    # Positive checks still pass
    assert normalize_channel(None, raw_text="Wise: You spent MYR 20.00") == "wise"
    assert normalize_channel(None, raw_text="Futu Malaysia deposit received") == "moomoo"
    assert normalize_channel(None, package_name="com.wise.android") == "wise"

    # Public Bank QR payment to FUTURE TECH SDN BHD must NOT trigger on_hold
    parser = PublicBankParser()
    text = "Money Sent PBB. You have made a DuitNow QR Payment of RM45.00 to FUTURE TECH SDN BHD."
    res = parser.parse(text)
    assert res is not None
    assert res.amount == 45.0
    assert res.is_on_hold is False
    assert "FUTURE TECH" in res.merchant
