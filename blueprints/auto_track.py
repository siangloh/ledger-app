import os
import re
import hashlib
import json
import logging
import threading
from datetime import datetime, date
from urllib.parse import unquote
from flask import Blueprint, request, jsonify, render_template, session, send_from_directory, current_app, after_this_request

logger = logging.getLogger(__name__)

_IN_FLIGHT_LOCK = threading.Lock()
_IN_FLIGHT_EVENTS = {}  # (user_id, content_hash): threading.Event()

from core.db import get_db, bump_data_version, get_current_user_id, seed_learning_samples, get_user_settings
from core.config import (
    is_valid_api_key,
    get_auto_track_key,
    get_user_id_from_api_key,
    get_active_llm_provider,
    AUTO_TRACK_DEBUG_LOG
)
from services.notification_service import parse_auto_track_notification
from services.notification_dedup_service import (
    find_recent_notification, find_notification_receipt, save_notification_receipt,
)
from services.ai_service import classify_notification_with_llm
from core.utils import money_filter, check_and_record_budget_alerts
from core.extensions import csrf
from core.i18n import t, t_cat
from services.native_api_service import (
    get_native_overview_summary,
    update_transaction_quick_category,
    get_native_transactions_list,
    add_native_transaction,
    update_native_transaction_full,
    delete_native_transaction,
    get_native_accounts_summary,
    add_or_update_native_account,
    get_native_categories_list,
    get_native_tools_summary,
    get_native_recycle_bin,
    restore_native_recycle_bin,
    permanent_delete_native_recycle_bin,
    empty_native_recycle_bin,
    undo_native_operation,
    find_transaction_by_client_tx_id,
    get_sync_status
)
from services.reconciliation_service import (
    get_account_reconciliation_details,
    reconcile_account,
    toggle_transaction_reconciled
)
from services.category_rules_service import (
    get_category_rules,
    create_or_update_rule,
    delete_rule,
    toggle_rule_status,
    match_category_for_note,
    apply_rule_to_history,
    apply_all_rules_to_history
)
from services.budget_service import (
    get_budget_overview,
    set_overall_budget,
    set_category_budget as set_category_budget_svc,
    delete_category_budget
)
from services.saved_filters_service import (
    get_saved_filters,
    create_saved_filter,
    update_saved_filter,
    delete_saved_filter
)
from services.subscription_matching_service import (
    match_transaction,
    apply_subscription_match,
    apply_installment_match,
    scan_unmatched_transactions
)

auto_track_bp = Blueprint('auto_track', __name__)



@auto_track_bp.route('/api/auto-track', methods=['GET', 'POST'], endpoint='api_auto_track')
@csrf.exempt
def api_auto_track():
    req_key = request.headers.get('X-API-KEY')
    data = {}
    if request.is_json:
        data = request.get_json(silent=True) or {}
        if not req_key:
            req_key = data.get('key')
    else:
        req_key = req_key or request.form.get('key')

    if not req_key:
        req_key = request.args.get('key')

    raw_payload = request.get_data(as_text=True)
    text = request.args.get('text') or ""

    if not text and request.is_json:
        try:
            data = request.get_json(silent=True) or {}
            if isinstance(data, dict):
                text = data.get('text') or data.get('body') or data.get('message') or ""
        except Exception:
            pass

    package_name = (
        (data.get('package_name') if isinstance(data, dict) else None)
        or (data.get('packageName') if isinstance(data, dict) else None)
        or request.args.get('package_name')
        or request.form.get('package_name')
        or ""
    ).strip()

    if not text and raw_payload and len(raw_payload.strip()) > 3:
        if raw_payload.strip().startswith('{'):
            try:
                m = re.search(r'"(?:text|body|message)"\s*:\s*"(.*?)"(?:\s*,\s*"|\s*})', raw_payload, re.DOTALL)
                if m:
                    text = m.group(1).replace('\\"', '"').replace('\\n', '\n')
            except Exception:
                pass
        if not text:
            text = raw_payload

    text = (text or "").strip()
    if text.startswith('text='):
        text = unquote(text[5:]).strip()

    print(f"[AUTO_TRACK] Request from {request.remote_addr}, Method={request.method}, KeyProvided={'YES' if req_key else 'NO'}, ContentType={request.content_type}")
    print(f"[AUTO_TRACK] Extracted text: {repr(text[:120])}")

    db = get_db()
    if not is_valid_api_key(req_key, db=db):
        logger.warning("[AUTO_TRACK] Rejected: Invalid or missing API Key")
        return jsonify({'ok': False, 'message': 'API Key 无效或未在服务器配置，拒绝访问'}), 401

    if not text or text == "None" or text == "null":
        return jsonify({
            'ok': False,
            'message': '未收到有效的通知文本内容（若为手动测试，请确保当前通知栏存在真实的扣款通知）'
        }), 400

    parsed = parse_auto_track_notification(text)
    if AUTO_TRACK_DEBUG_LOG:
        print(f"[AUTO_TRACK DEBUG] Parsed result: {parsed}")

    if parsed and parsed.get('is_promo'):
        if AUTO_TRACK_DEBUG_LOG:
            print(f"[AUTO_TRACK DEBUG] Rejected as promo by blacklist: {parsed.get('reason')}")
        return jsonify({
            'ok': False,
            'verdict': 'rejected_promo',
            'message': '通知被识别为营销推广活动或非动账通知，已自动忽略入账',
            'reason': parsed.get('reason'),
            'raw_text': text
        }), 200

    if parsed and parsed.get('is_internal_transfer'):
        if AUTO_TRACK_DEBUG_LOG:
            print(f"[AUTO_TRACK DEBUG] Ignored internal transfer: {parsed.get('reason')}")
        return jsonify({
            'ok': True,
            'verdict': 'ignored_internal_transfer',
            'message': parsed.get('reason') or '钱包内部资金划转/充值，已自动忽略',
            'raw_text': text
        }), 200

    if not parsed or not parsed.get('amount'):
        if AUTO_TRACK_DEBUG_LOG:
            print("[AUTO_TRACK DEBUG] Failed to parse amount! Returning 422")
        return jsonify({
            'ok': False,
            'message': '未能从通知中提取出有效金额或商户信息',
            'raw_text': text
        }), 422

    db = get_db()
    now = datetime.now().isoformat()
    target_user_id = data.get('user_id') or request.args.get('user_id')
    raw_target_username = str(data.get('username') or request.args.get('username') or '').strip()
    if raw_target_username and not target_user_id:
        u_row = db.execute("SELECT id, username FROM users WHERE LOWER(username) = LOWER(?)", (raw_target_username,)).fetchone()
        if u_row:
            target_user_id = u_row['id']
            logger.info("[AUTO_TRACK] Request bound to username '%s' (user_id: %s)", u_row['username'], target_user_id)
        else:
            logger.warning("[AUTO_TRACK] Username '%s' not found in database! Falling back to admin.", raw_target_username)

    if not target_user_id:
        logger.info("[AUTO_TRACK] No user specified in notification request. Falling back to admin/primary user.")
        admin_row = db.execute("SELECT id FROM users WHERE username = 'admin'").fetchone()
        if admin_row:
            target_user_id = admin_row['id']
        else:
            first_row = db.execute("SELECT id FROM users ORDER BY created_at ASC LIMIT 1").fetchone()
            target_user_id = first_row['id'] if first_row else None

    # ---------------------------------------------------------
    # 幂等防重门禁 (Idempotency & Concurrency Guard - 执行于任何大模型之前)
    # ---------------------------------------------------------
    clean_text = re.sub(r'\s+', ' ', text.strip().lower())
    hash_input = package_name + '\n' + clean_text if package_name else clean_text
    content_hash = hashlib.sha256(hash_input.encode('utf-8')).hexdigest()
    payload = request.get_json(silent=True)
    user_settings = get_user_settings(target_user_id, db=db)
    user_lang = (
        (payload.get('lang') if isinstance(payload, dict) else None) or
        data.get('lang') or
        request.args.get('lang') or
        (request.headers.get('Accept-Language', '')[:2].lower() if request.headers.get('Accept-Language') else None) or
        user_settings.get('language') or
        'zh'
    )
    if user_lang not in ('zh', 'en', 'ms', 'zh_TW'):
        user_lang = user_settings.get('language') or 'zh'
        if user_lang not in ('zh', 'en', 'ms', 'zh_TW'):
            user_lang = 'zh'

    event_id = payload.get('notification_event_id') if isinstance(payload, dict) else None
    if event_id is not None:
        if not isinstance(event_id, str) or not re.fullmatch(r'[A-Za-z0-9:_-]{1,160}', event_id):
            return jsonify({'ok': False, 'message': 'Invalid notification_event_id'}), 400
        receipt = find_notification_receipt(db, target_user_id, event_id)
        if receipt:
            if receipt['content_hash'] != content_hash:
                return jsonify({'ok': False, 'message': 'Notification ID reused with different content'}), 409
            replay = json.loads(receipt['response_json'])
            replay['verdict'] = 'duplicate_ignored'
            return jsonify(replay), 200

        @after_this_request
        def remember_notification_response(response):
            result = response.get_json(silent=True)
            if response.status_code in (200, 201) and isinstance(result, dict) and result.get('ok'):
                save_notification_receipt(db, target_user_id, event_id, content_hash, json.dumps(result))
            return response


    try:
        db.execute('''
            CREATE TABLE IF NOT EXISTS processed_notifications (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                user_id TEXT,
                content_hash TEXT NOT NULL,
                raw_text TEXT,
                amount REAL,
                transaction_id INTEGER,
                created_at TEXT NOT NULL
            )
        ''')
    except Exception as e:
        logger.debug("Table check processed_notifications: %s", e)

    # 1. Content-only retries expire after thirty seconds; text alone cannot identify a payment forever.
    existing_notif = find_recent_notification(db, target_user_id, content_hash)

    if existing_notif:
        if AUTO_TRACK_DEBUG_LOG:
            print(f"[AUTO_TRACK DEBUG] Duplicate notification rejected via content_hash: {content_hash}")
        return jsonify({
            'ok': True,
            'verdict': 'duplicate_ignored',
            'message': '检测到完全相同的通知此前已成功处理，已自动忽略重复入账',
            'transaction_id': existing_notif['transaction_id'],
            'notification_title': '重复通知已忽略 ℹ️',
            'notification_body': f"通知【{parsed.get('note') or '交易'}】此前已入账，系统已自动防止重复记账",
            'raw_text': text,
            'parsed': parsed
        }), 200

    # 2. 并发处理互斥门禁 (In-Flight Request Lock: 杜绝并发重试穿透)
    dedup_key = (str(target_user_id), content_hash)
    with _IN_FLIGHT_LOCK:
        if dedup_key in _IN_FLIGHT_EVENTS:
            evt = _IN_FLIGHT_EVENTS[dedup_key]
            is_owner = False
        else:
            evt = threading.Event()
            _IN_FLIGHT_EVENTS[dedup_key] = evt
            is_owner = True

    if not is_owner:
        logger.info("[AUTO_TRACK] Concurrent identical notification in flight: %s. Waiting...", dedup_key)
        evt.wait(timeout=60.0)
        try:
            db.rollback()
        except Exception as e:
            logger.debug("[AUTO_TRACK] db.rollback on concurrent wait notice: %s", e)
        existing_after = find_recent_notification(db, target_user_id, content_hash)
        if existing_after:
            return jsonify({
                'ok': True,
                'verdict': 'duplicate_ignored',
                'message': '检测到完全相同的通知此前已成功处理，已自动忽略重复入账',
                'transaction_id': existing_after['transaction_id'],
                'notification_title': '重复通知已忽略 ℹ️',
                'notification_body': f"通知【{parsed.get('note') or '交易'}】此前已入账，系统已自动防止重复记账",
                'raw_text': text,
                'parsed': parsed
            }), 200

    # 2.5 待确认转账与自转门禁 (On Hold - 暂存由用户在前端决定，不计入日常消费支出)
    if parsed.get('is_on_hold'):
        if is_owner:
            with _IN_FLIGHT_LOCK:
                _IN_FLIGHT_EVENTS.pop(dedup_key, None)
            evt.set()

        cur_pending = db.execute('''
            INSERT INTO pending_transactions (
                user_id, date, type, amount, group_name, category, merchant, note, channel, raw_text, status, on_hold_reason, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'on_hold', ?, ?)
        ''', (
            str(target_user_id),
            parsed.get('date') or date.today().isoformat(),
            parsed.get('type') or 'expense',
            parsed['amount'],
            parsed.get('group_name'),
            parsed.get('category') or '转账/充值',
            parsed.get('merchant') or parsed.get('note'),
            parsed.get('note'),
            parsed.get('channel') or 'Bank',
            text,
            parsed.get('on_hold_reason') or '检测到转账/充值，已暂存待确认',
            now
        ))
        pending_id = cur_pending.lastrowid
        try:
            db.execute('''
                INSERT INTO processed_notifications (user_id, content_hash, raw_text, amount, transaction_id, created_at)
                VALUES (?, ?, ?, ?, NULL, ?)
            ''', (str(target_user_id), content_hash, text, parsed['amount'], now))
        except Exception as e:
            logger.debug("Failed to record processed_notification on on_hold: %s", e)

        db.commit()

        bump_data_version('pending_transaction', {
            'action': 'created',
            'pending_id': pending_id,
            'amount': parsed['amount'],
            'note': parsed.get('note'),
            'user_id': target_user_id
        })

        notif_title = "待确认转账 ⏸️"
        notif_body = f"收到转账【{parsed.get('note')} {money_filter(parsed['amount'])}】，已暂存待您决定用途"

        return jsonify({
            'ok': True,
            'verdict': 'on_hold',
            'message': parsed.get('on_hold_reason') or '检测到转账/充值，已暂存待您决定用途',
            'pending_id': pending_id,
            'notification_title': notif_title,
            'notification_body': notif_body,
            'parsed': parsed,
            'raw_text': text
        }), 200

    # 3. 智能多渠道与语义防重 (Multi-Channel & Semantic Fuzzy Deduplication)
    candidate_txs = db.execute('''
        SELECT id, note, category, amount, created_at, source FROM transactions
        WHERE user_id = ? AND type = ? AND abs(amount - ?) < 0.005
        ORDER BY id DESC LIMIT 10
    ''', (str(target_user_id), parsed['type'], parsed['amount'])).fetchall()

    GENERIC_CHANNEL_NAMES = {
        'tng', 'tng digital', 'touchngo', 'touch n go', "touch 'n go", 'tng消费', 'tng ewallet',
        'your tng e-wallet', 'tng e-wallet', 'your tng ewallet', 'your tng e-wallet.', 'tng ewallet.',
        'grab', 'grabpay', 'grab消费', 'grabcar', 'grabfood',
        'maybank', 'mae', 'm2u', 'maybank支出', 'cimb', 'public bank', 'bank card', '银行卡消费',
        '自动追踪消费', '自动追踪入账', 'duitnow', 'duitnow qr', 'qr pay'
    }

    new_note = (parsed.get('note') or '').strip()
    new_note_lower = new_note.lower()

    for cand in candidate_txs:
        cand_id = cand['id']
        cand_note = (cand['note'] or '').strip()
        cand_note_lower = cand_note.lower()

        time_diff_sec = 999999.0
        try:
            cand_dt = datetime.fromisoformat(cand['created_at'])
            time_diff_sec = abs((datetime.now() - cand_dt).total_seconds())
        except Exception:
            time_diff_sec = 0.0

        is_dup = False
        reason = ""

        # Only a short 30-second burst may be considered a duplicate.
        if time_diff_sec <= 30:
            if cand_note_lower == new_note_lower or (cand_note_lower and cand_note_lower in new_note_lower) or (new_note_lower and new_note_lower in cand_note_lower):
                is_dup = True
                reason = "30秒内相同/相似商户交易"
            elif cand_note_lower in GENERIC_CHANNEL_NAMES or new_note_lower in GENERIC_CHANNEL_NAMES:
                is_dup = True
                reason = "30秒内电子钱包与银行卡双通道重复通知"

            if is_dup:
                if cand_note_lower in GENERIC_CHANNEL_NAMES and new_note_lower not in GENERIC_CHANNEL_NAMES and new_note:
                    try:
                        db.execute('UPDATE transactions SET note = ?, category = ? WHERE id = ?',
                                   (new_note, parsed.get('category') or cand['category'], cand_id))
                        db.commit()
                        logger.info("[AUTO_TRACK] Enriched generic transaction note from '%s' to '%s' (id: %s)", cand_note, new_note, cand_id)
                    except Exception as e:
                        logger.debug("Failed to enrich transaction note: %s", e)


        if is_dup:
            if is_owner:
                with _IN_FLIGHT_LOCK:
                    _IN_FLIGHT_EVENTS.pop(dedup_key, None)
                evt.set()

            if AUTO_TRACK_DEBUG_LOG:
                print(f"[AUTO_TRACK DEBUG] Duplicate transaction flagged for review ({reason}): cand_id={cand_id}, amount={parsed['amount']}")

            cur_pending = db.execute('''
                INSERT INTO pending_transactions (
                    user_id, date, type, amount, group_name, category, merchant, note, channel, raw_text, status, on_hold_reason, review_reason, suspected_duplicate_id, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'on_hold', ?, 'suspected_duplicate', ?, ?)
            ''', (
                str(target_user_id),
                parsed.get('date') or date.today().isoformat(),
                parsed.get('type') or 'expense',
                parsed['amount'],
                parsed.get('group_name'),
                parsed.get('category') or cand['category'] or '其他',
                parsed.get('merchant') or parsed.get('note'),
                parsed.get('note'),
                parsed.get('channel') or 'Bank',
                text,
                f"短时间内检测到疑似重复（{reason}，参考交易 #{cand_id}）",
                cand_id,
                now
            ))
            pending_id = cur_pending.lastrowid
            try:
                db.execute('''
                    INSERT INTO processed_notifications (user_id, content_hash, raw_text, amount, transaction_id, created_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                ''', (str(target_user_id), content_hash, text, parsed['amount'], cand_id, now))
                db.commit()
            except Exception as e:
                logger.debug("Failed to record processed_notification on dup: %s", e)

            bump_data_version('pending_transaction_added', {'pending_id': pending_id, 'user_id': target_user_id})

            return jsonify({
                'ok': True,
                'verdict': 'duplicate_ignored',
                'message': f'检测到短时间内相同交易已入账（{reason}），已转入待确认中心供您核对或合并',
                'transaction_id': cand_id,
                'pending_id': pending_id,
                'suspected_duplicate_id': cand_id,
                'notification_title': '重复通知已转入待确认 ℹ️',
                'notification_body': f"检测到相同的【{parsed['note']} {money_filter(parsed['amount'])}】已入账，可在待确认中心合并或标记非重复",
                'raw_text': text,
                'parsed': parsed
            }), 200

    try:
        merchant_note = (parsed.get('note') or '').strip()
        if merchant_note:
            matched_cat = match_category_for_note(merchant_note, target_user_id, db)
            if matched_cat:
                parsed['category'] = matched_cat
                if AUTO_TRACK_DEBUG_LOG:
                    print(f"[AUTO_TRACK DEBUG] Applied remembered merchant rule: '{merchant_note}' -> '{matched_cat}'")

        is_real, llm_data = classify_notification_with_llm(text)

        if not is_real:
            if AUTO_TRACK_DEBUG_LOG:
                print(f"[AUTO_TRACK DEBUG] Notification rejected by Phase-2 LLM as promotional: {repr(text)}")
            return jsonify({
                'ok': False,
                'verdict': 'rejected_promo',
                'message': '通知被识别为营销推广或非真实交易，已忽略入账',
                'parsed': parsed,
                'raw_text': text
            }), 200

        if llm_data and isinstance(llm_data, dict):
            label_type = llm_data.get('label_type')
            if label_type == 'income_transfer':
                parsed['type'] = 'income'
                if not parsed.get('group_name'):
                    parsed['group_name'] = 'main' if any(k in text.lower() for k in ['salary', 'payroll', '工资', '薪资', '薪水']) else 'side'
            elif label_type in ('expense', 'expense_transfer'):
                parsed['type'] = 'expense'
                parsed['group_name'] = None

            if parsed.get('category') == '其他' and llm_data.get('category') and llm_data['category'] != '其他':
                parsed['category'] = str(llm_data['category']).strip()
            if parsed.get('note') in ('自动追踪消费', '自动追踪入账') and llm_data.get('merchant'):
                parsed['note'] = str(llm_data['merchant']).strip()

        # 4. 智能退款冲减原预扣支出
        if parsed.get('is_refund'):
            matched_expense = None
            merchant_search = (parsed.get('note') or '').strip()
            if merchant_search and merchant_search not in ('自动追踪消费', '自动追踪入账'):
                matched_expense = db.execute('''
                    SELECT id, date, category, amount, note 
                    FROM transactions 
                    WHERE user_id = ? AND type = 'expense' AND deleted_at IS NULL
                      AND (note LIKE ? OR ? LIKE '%' || note || '%' OR (category = '交通' AND ? = '交通'))
                    ORDER BY date DESC, created_at DESC, id DESC LIMIT 1
                ''', (target_user_id, f"%{merchant_search}%", merchant_search, parsed.get('category'))).fetchone()

            if not matched_expense:
                matched_expense = db.execute('''
                    SELECT id, date, category, amount, note 
                    FROM transactions 
                    WHERE user_id = ? AND type = 'expense' AND deleted_at IS NULL
                    ORDER BY date DESC, created_at DESC, id DESC LIMIT 1
                ''', (target_user_id,)).fetchone()

            if matched_expense:
                old_amount = float(matched_expense['amount'])
                refund_amount = float(parsed['amount'])
                new_amount = max(0.0, round(old_amount - refund_amount, 2))

                tag = t('transactions.refund_tag', '[已扣减退款 {amount}]', lang=user_lang, amount=money_filter(refund_amount))
                old_note = (matched_expense['note'] or '').strip()
                new_note = f"{old_note} {tag}".strip()

                db.execute('UPDATE transactions SET amount = ?, note = ? WHERE id = ?', (new_amount, new_note, matched_expense['id']))
                db.commit()

                bump_data_version('transaction_offset', {
                    'offset_expense_id': matched_expense['id'],
                    'original_amount': old_amount,
                    'new_amount': new_amount,
                    'offset_amount': refund_amount,
                    'note': new_note,
                    'category': matched_expense['category'],
                    'user_id': target_user_id
                })

                try:
                    db.execute('''
                        INSERT INTO processed_notifications (user_id, content_hash, raw_text, amount, transaction_id, created_at)
                        VALUES (?, ?, ?, ?, ?, ?)
                    ''', (str(target_user_id), content_hash, text, refund_amount, matched_expense['id'], now))
                    db.commit()
                except Exception as e:
                    logger.debug("Failed to record processed_notification on refund: %s", e)

                cat_display = t_cat(matched_expense['category'], lang=user_lang)
                notif_title = t('auto_track.refund_title', '加油/消费退款已冲减 ⛽', lang=user_lang)
                notif_body = t(
                    'auto_track.refund_body',
                    '收到退款 {refund_amt}，已自动从原【{category}】支出中扣除（由 {old_amt} 变更为 {new_amt}）',
                    lang=user_lang,
                    refund_amt=money_filter(refund_amount),
                    category=cat_display,
                    old_amt=money_filter(old_amount),
                    new_amt=money_filter(new_amount)
                )
                ret_msg = t(
                    'auto_track.refund_msg',
                    '收到退款 {refund_amt}，已自动冲减原支出【{category}】（现为 {new_amt}）！',
                    lang=user_lang,
                    refund_amt=money_filter(refund_amount),
                    category=cat_display,
                    new_amt=money_filter(new_amount)
                )
                return jsonify({
                    'ok': True,
                    'verdict': 'refund_offset_success',
                    'message': ret_msg,
                    'offset_expense_id': matched_expense['id'],
                    'original_amount': old_amount,
                    'new_amount': new_amount,
                    'offset_amount': refund_amount,
                    'notification_title': notif_title,
                    'notification_body': notif_body,
                    'parsed': parsed
                }), 200

        # 5. 智能朋友还款冲抵支出 (支持时间窗口限定、自己转账自转排除与品类安全门禁)
        offset_window_minutes = int(user_settings.get('repayment_offset_window_minutes', 120))

        # 排除自己转账给自己的关键词 (Self-Transfer / Own Account)
        SELF_TRANSFER_KEYWORDS = [
            'own account', 'transfer to own', 'self transfer', 'to own', 'from own',
            'myself', 'transfer to self', '本人', '自己账户', '自己', '本人账户',
            '自转', '互转', '内部转账', '自己名下', '自有账户', '同一人'
        ]
        raw_text_lower = text.lower()
        parsed_note_lower = (parsed.get('note') or '').lower()
        parsed_merchant_lower = (parsed.get('merchant') or '').lower()

        is_self_transfer = any(
            k in raw_text_lower or k in parsed_note_lower or k in parsed_merchant_lower
            for k in SELF_TRANSFER_KEYWORDS
        )

        # 进一步核对用户已注册的自有银行/账户名称与本人银行转账法定户名别名 (如 LOH SIANG, SIANG LOH)
        if not is_self_transfer and target_user_id:
            try:
                acc_rows = db.execute("SELECT name FROM accounts WHERE user_id = ?", (target_user_id,)).fetchall()
                user_acc_names = [r['name'].strip().lower() for r in acc_rows if r['name'] and len(r['name'].strip()) >= 2]
                u_row = db.execute("SELECT username FROM users WHERE id = ?", (target_user_id,)).fetchone()
                if u_row and u_row['username'] and len(u_row['username'].strip()) >= 2:
                    user_acc_names.append(u_row['username'].strip().lower())

                # 提取用户在偏好设置中配置的本人银行户名 / DuitNow 姓名别名
                raw_holder_names = user_settings.get('bank_holder_names', '')
                if raw_holder_names:
                    for h_name in raw_holder_names.split(','):
                        h_clean = h_name.strip().lower()
                        if len(h_clean) >= 2:
                            user_acc_names.append(h_clean)

                for aname in user_acc_names:
                    if aname in raw_text_lower or aname in parsed_note_lower or aname in parsed_merchant_lower:
                        if any(prefix in raw_text_lower for prefix in [f"from {aname}", f"to {aname}", f"via {aname}", f"dari {aname}"]) or aname == parsed_merchant_lower:
                            is_self_transfer = True
                            break
            except Exception as e:
                logger.debug("Failed to check user accounts for self-transfer: %s", e)

        # 5.1 检查短时间窗口（5分钟内）同金额镜像划转 (Mirror Pairing)
        if not is_self_transfer and parsed['type'] == 'income' and target_user_id:
            try:
                recent_mirror = db.execute('''
                    SELECT id, raw_text, transaction_id, created_at
                    FROM processed_notifications
                    WHERE user_id = ? AND ABS(amount - ?) < 0.01
                      AND created_at >= datetime('now', '-5 minutes')
                    ORDER BY id DESC LIMIT 1
                ''', (str(target_user_id), parsed['amount'])).fetchone()

                if recent_mirror:
                    m_raw = (recent_mirror['raw_text'] or '').lower()
                    is_mirror_out = any(k in m_raw for k in [
                        'transfer to', 'transferred to', 'duitnow to', 'paid', 'deducted', 'debited', 'spent', '转账给', '扣款'
                    ])
                    if is_mirror_out:
                        is_self_transfer = True
                        logger.info("Detected mirror pair transfer within 5m for user %s: amount=%s", target_user_id, parsed['amount'])
                        if recent_mirror['transaction_id']:
                            db.execute(
                                "UPDATE transactions SET category = '内部划转', note = note || ' [镜像互转对齐]' WHERE id = ?",
                                (recent_mirror['transaction_id'],)
                            )
                            db.commit()
            except Exception as e:
                logger.debug("Failed to check mirror pair transfer: %s", e)

        # 若识别为本人自转或内部划转，记录幂等后直接安全忽略，不计入日常收支
        if is_self_transfer:
            logger.info("Recognized self-transfer for user %s: %s", target_user_id, text)
            try:
                db.execute('''
                    INSERT INTO processed_notifications (user_id, content_hash, raw_text, amount, transaction_id, created_at)
                    VALUES (?, ?, ?, ?, NULL, ?)
                ''', (str(target_user_id), content_hash, text, parsed['amount'], now))
                db.commit()
            except Exception as e:
                logger.debug("Failed to record processed_notification on self_transfer: %s", e)

            return jsonify({
                'ok': True,
                'verdict': 'ignored_internal_transfer',
                'message': f"识别为本人账户间划转/充值 ({parsed.get('note') or '本人自转'})，已自动识别为内部资金划转，不计入日常收支",
                'is_self_transfer': True,
                'raw_text': text,
                'parsed': parsed
            }), 200

        is_repayment = (
            offset_window_minutes > 0
            and not is_self_transfer
            and parsed['type'] == 'income'
            and not parsed.get('is_internal_transfer')
            and not parsed.get('is_refund')
            and any(k in raw_text_lower for k in [
                'duitnow transfer', 'transfer from', 'transferred from', 'received from', 'received',
                '转入', '收到转账', '转账给您', '付款给您', '还款', '还钱'
            ])
            and not any(k in raw_text_lower for k in ['salary', 'payroll', '工资', '薪资', '薪水'])
        )

        if is_repayment:
            NON_SPLITTABLE_CATEGORIES = {
                '房租', '房贷', '车贷', '分期', '贷款', '保险', '理财', '投资', '储蓄', '定期存款',
                '应急基金', '心愿基金', '信用卡还款', '学费', '税务', '罚单',
                'rent', 'mortgage', 'loan', 'installment', 'insurance', 'investment',
                'savings', 'tax', 'credit card'
            }

            last_expense = db.execute('''
                SELECT id, date, category, amount, note, created_at 
                FROM transactions 
                WHERE user_id = ? AND type = 'expense' AND deleted_at IS NULL
                ORDER BY date DESC, created_at DESC, id DESC LIMIT 1
            ''', (target_user_id,)).fetchone()

            if last_expense:
                old_amount = float(last_expense['amount'])
                offset_amount = float(parsed['amount'])
                exp_cat = (last_expense['category'] or '').strip().lower()

                if any(nc in exp_cat for nc in NON_SPLITTABLE_CATEGORIES):
                    last_expense = None
                elif offset_amount > (old_amount + 0.05):
                    last_expense = None
                else:
                    is_within_window = False
                    exp_date = str(last_expense['date'] or '')
                    current_date = str(parsed.get('date') or date.today().isoformat())

                    created_at_val = last_expense['created_at']
                    if created_at_val:
                        try:
                            exp_created_str = str(created_at_val).replace('T', ' ')
                            if '.' in exp_created_str:
                                exp_created_str = exp_created_str.split('.')[0]
                            exp_dt = datetime.strptime(exp_created_str, '%Y-%m-%d %H:%M:%S')
                            now_dt = datetime.now()
                            diff_minutes = (now_dt - exp_dt).total_seconds() / 60.0
                            if -5 <= diff_minutes <= offset_window_minutes:
                                is_within_window = True
                        except Exception as e:
                            logger.debug("Failed to parse created_at for window check: %s", e)

                    if not is_within_window and exp_date == current_date and offset_window_minutes >= 720:
                        is_within_window = True

                    if not is_within_window:
                        last_expense = None

            if last_expense:
                old_amount = float(last_expense['amount'])
                offset_amount = float(parsed['amount'])
                new_amount = max(0.0, round(old_amount - offset_amount, 2))

                tag = t('transactions.repayment_offset_tag', '[收到还款冲减 {amount}]', lang=user_lang, amount=money_filter(offset_amount))
                old_note = (last_expense['note'] or '').strip()
                new_note = f"{old_note} {tag}".strip()

                db.execute('UPDATE transactions SET amount = ?, note = ? WHERE id = ?', (new_amount, new_note, last_expense['id']))
                db.commit()

                bump_data_version('transaction_offset', {
                    'offset_expense_id': last_expense['id'],
                    'original_amount': old_amount,
                    'new_amount': new_amount,
                    'offset_amount': offset_amount,
                    'note': new_note,
                    'category': last_expense['category'],
                    'user_id': target_user_id
                })

                try:
                    db.execute('''
                        INSERT INTO processed_notifications (user_id, content_hash, raw_text, amount, transaction_id, created_at)
                        VALUES (?, ?, ?, ?, ?, ?)
                    ''', (str(target_user_id), content_hash, text, offset_amount, last_expense['id'], now))
                    db.commit()
                except Exception as e:
                    logger.debug("Failed to record processed_notification on repayment: %s", e)

                cat_display = t_cat(last_expense['category'], lang=user_lang)
                notif_title = t('auto_track.repayment_title', '已自动冲抵支出 💸', lang=user_lang)
                notif_body = t(
                    'auto_track.repayment_body',
                    '收到还款 {offset_amt}，已自动冲减上一笔【{category}】支出（由 {old_amt} 扣减为 {new_amt}）',
                    lang=user_lang,
                    offset_amt=money_filter(offset_amount),
                    category=cat_display,
                    old_amt=money_filter(old_amount),
                    new_amt=money_filter(new_amount)
                )
                ret_msg = t(
                    'auto_track.repayment_msg',
                    '收到朋友还款 {offset_amt}，已自动从上一笔支出【{category}】中扣除（现为 {new_amt}）！',
                    lang=user_lang,
                    offset_amt=money_filter(offset_amount),
                    category=cat_display,
                    new_amt=money_filter(new_amount)
                )
                return jsonify({
                    'ok': True,
                    'verdict': 'offset_success',
                    'message': ret_msg,
                    'offset_expense_id': last_expense['id'],
                    'original_amount': old_amount,
                    'new_amount': new_amount,
                    'offset_amount': offset_amount,
                    'notification_title': notif_title,
                    'notification_body': notif_body,
                    'parsed': parsed
                }), 200

        # 智能匹配周期订阅与分期计划
        match_info = match_transaction(
            user_id=target_user_id,
            amount=parsed['amount'],
            note=parsed.get('note') or '',
            merchant=parsed.get('merchant') or '',
            raw_text=text,
            tx_date=parsed.get('date'),
            db=db
        )
        if match_info.get('subscription'):
            sub = match_info['subscription']
            # 若订阅标记为打算退订，触发拦截高亮预警
            if sub.get('target_to_cancel'):
                notification_title = "⚠️【打算退订预警】"
                notification_body = f"已标记打算退订的【{sub['name']}】发生扣款 {money_filter(parsed['amount'])}！请检查是否已在服务商处解绑"
            # 若当前分类为默认/未分类，自动同步为订阅专属分类
            if parsed.get('category') in ('其他', '未分类', '待分类', '') and sub.get('category'):
                parsed['category'] = sub['category']

        from services.source_tracking_service import normalize_channel, resolve_account_for_channel
        channel_val = normalize_channel(parsed.get('channel'), raw_text=text, package_name=package_name) or 'generic'
        source_ref_val = content_hash[:16]
        account_id_val = resolve_account_for_channel(db, target_user_id, channel=channel_val, raw_text=text, note=parsed.get('note'))
        cur = db.execute(
            'INSERT INTO transactions (user_id, date, type, group_name, category, amount, note, source, channel, source_ref, created_at, account_id) '
            'VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)',
            (
                target_user_id,
                parsed['date'],
                parsed['type'],
                parsed['group_name'],
                parsed['category'],
                parsed['amount'],
                parsed['note'],
                'notification',
                channel_val,
                source_ref_val,
                now,
                account_id_val
            )
        )
        try:
            db.execute('''
                INSERT INTO processed_notifications (user_id, content_hash, raw_text, amount, transaction_id, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
            ''', (str(target_user_id), content_hash, text, parsed['amount'], cur.lastrowid, now))
        except Exception as e:
            logger.debug("Failed to record processed_notification on insert: %s", e)

        db.commit()
        bump_data_version('auto_track', {
            'id': cur.lastrowid,
            'note': parsed['note'],
            'amount': parsed['amount'],
            'category': parsed['category'],
            'type': parsed['type'],
            'date': parsed['date'],
            'source': 'auto_track',
            'user_id': target_user_id
        })

        type_text = t(f'common.{parsed["type"]}', '支出' if parsed['type'] == 'expense' else '收入', lang=user_lang)
        cat_display = t_cat(parsed['category'], lang=user_lang)
        note_str = f" ({parsed['note']})" if parsed['note'] else ""
        if not match_info.get('subscription') or not match_info['subscription'].get('target_to_cancel'):
            notification_title = t('auto_track.success_title', '自动记账成功 💸', lang=user_lang)
            notification_body = t(
                'auto_track.success_body',
                '已自动记入【{type_text} · {category}】{amount}{note}',
                lang=user_lang,
                type_text=type_text,
                category=cat_display,
                amount=money_filter(parsed['amount']),
                note=note_str
            )

        # 自动顺延匹配的订阅或递增分期期数
        if match_info.get('subscription') and match_info['subscription'].get('confidence') in ('exact', 'high'):
            try:
                apply_subscription_match(
                    user_id=target_user_id,
                    sub_id=match_info['subscription']['id'],
                    tx_id=cur.lastrowid,
                    db=db
                )
            except Exception as e:
                logger.debug("Failed to apply subscription match in auto_track: %s", e)
        elif match_info.get('installment') and match_info['installment'].get('confidence') in ('exact', 'high'):
            try:
                apply_installment_match(
                    user_id=target_user_id,
                    inst_id=match_info['installment']['id'],
                    tx_id=cur.lastrowid,
                    db=db
                )
            except Exception as e:
                logger.debug("Failed to apply installment match in auto_track: %s", e)

        budget_alert = None
        if parsed['type'] == 'expense':
            budget_alert = check_and_record_budget_alerts(db, target_user_id, parsed['category'], parsed['date'][:7])

        return jsonify({
            'ok': True,
            'verdict': 'accepted',
            'message': t(
                'auto_track.success_msg',
                '成功自动记账：{note} {amount} ({category})',
                lang=user_lang,
                note=parsed['note'],
                amount=money_filter(parsed['amount']),
                category=cat_display
            ),
            'transaction_id': cur.lastrowid,
            'parsed': parsed,
            'matched_subscription': match_info.get('subscription'),
            'matched_installment': match_info.get('installment'),
            'notification_title': notification_title,
            'notification_body': notification_body,
            'budget_alert': budget_alert
        }), 201

    finally:
        if is_owner:
            with _IN_FLIGHT_LOCK:
                _IN_FLIGHT_EVENTS.pop(dedup_key, None)
            evt.set()


@auto_track_bp.route('/api/categories', methods=['GET'], endpoint='api_get_categories')
@csrf.exempt
def api_get_categories():
    req_key = request.headers.get('X-API-KEY')
    if not is_valid_api_key(req_key):
        return jsonify({'ok': False, 'message': 'API Key 无效'}), 401

    db = get_db()
    user_id = get_current_user_id()
    target_username = request.args.get('username')
    if target_username:
        u_row = db.execute("SELECT id FROM users WHERE username = ?", (target_username,)).fetchone()
        if u_row:
            user_id = u_row['id']

    rows = db.execute('SELECT id, name, type, group_name FROM categories WHERE user_id = ? ORDER BY type, id', (user_id,)).fetchall()
    categories = [{'id': r['id'], 'name': r['name'], 'type': r['type'], 'group_name': r['group_name']} for r in rows]
    return jsonify({'ok': True, 'categories': categories})


@auto_track_bp.route('/api/transactions/sync', methods=['POST'], endpoint='api_sync_transactions')
@csrf.exempt
def api_sync_transactions():
    db = get_db()
    req_key = request.headers.get('X-API-KEY')
    if not is_valid_api_key(req_key, db=db):
        return jsonify({'ok': False, 'message': 'API Key 无效'}), 401

    payload = request.get_json(silent=True) or {}
    txs = payload.get('transactions', [])
    if not txs:
        return jsonify({'ok': True, 'synced_count': 0, 'synced_ids': []})

    user_id = get_current_user_id()
    target_username = payload.get('username') or request.args.get('username')
    if target_username:
        u_row = db.execute("SELECT id FROM users WHERE username = ?", (target_username,)).fetchone()
        if u_row:
            user_id = u_row['id']

    synced_ids = []
    failed_items = []
    deduplicated_count = 0
    server_ids = {}
    for item in txs:
        local_id = item.get('local_id') or item.get('id')
        client_tx_id = (item.get('client_tx_id') or '').strip()
        try:
            # 优先基于 client_tx_id 执行严格幂等防重（断网重试直接命中已有记录，绝不重复入库）
            if client_tx_id:
                existing_by_cid = find_transaction_by_client_tx_id(
                    user_id=user_id,
                    client_tx_id=client_tx_id,
                    db=db,
                )
                if existing_by_cid is not None:
                    deduplicated_count += 1
                    server_ids[client_tx_id] = existing_by_cid
                    if local_id is not None:
                        synced_ids.append(local_id)
                    continue

            amt = float(item.get('amount') or 0.0)
            t_date = item.get('date') or date.today().isoformat()
            t_type = item.get('type') or 'expense'
            t_note = (item.get('note') or '离线录入').strip()

            # 离线同步兜底防重检查：未提供 client_tx_id 时按同日期/同类型/同金额/同备注去重
            if not client_tx_id:
                existing = db.execute('''
                    SELECT id FROM transactions
                    WHERE user_id = ? AND date = ? AND (type = ? OR (type IN ('expense', 'income') AND ? = 'transfer')) AND abs(amount - ?) < 0.005 AND note = ? AND deleted_at IS NULL
                    LIMIT 1
                ''', (str(user_id), t_date, t_type, t_type, amt, t_note)).fetchone()

                if existing:
                    deduplicated_count += 1
                    if local_id is not None:
                        synced_ids.append(local_id)
                    continue

            # 复用核心业务服务以完整支持 account_id, to_account_id (双端配对转账), tags, 储蓄等完整语义
            res = add_native_transaction(user_id=user_id, data=item, db=db)
            if res.get('ok'):
                if res.get('deduplicated'):
                    deduplicated_count += 1
                if client_tx_id and res.get('id') is not None:
                    server_ids[client_tx_id] = res['id']
                if local_id is not None:
                    synced_ids.append(local_id)
            else:
                # 若指定的离线账户已被删除或失效，降级剔除失效账户写入，确保离线账目永不丢失
                logger.warning("[SYNC WARN] add_native_transaction validation rejected for offline tx (%s), trying safe fallback", res.get('message'))
                fallback_item = dict(item)
                if fallback_item.get('type') == 'transfer':
                    fallback_item['category'] = fallback_item.get('category') or '内部划转'
                    fallback_item['type'] = 'expense'
                    if not fallback_item.get('note'):
                        fallback_item['note'] = '离线转账'
                fallback_item.pop('account_id', None)
                fallback_item.pop('to_account_id', None)
                fallback_res = add_native_transaction(user_id=user_id, data=fallback_item, db=db)
                if fallback_res.get('ok'):
                    if client_tx_id and fallback_res.get('id') is not None:
                        server_ids[client_tx_id] = fallback_res['id']
                    if local_id is not None:
                        synced_ids.append(local_id)
                elif local_id is not None:
                    failed_items.append({'local_id': local_id, 'reason': res.get('message') or '记账校验失败'})
        except Exception as e:
            logger.error("[SYNC ERROR] Failed to insert offline transaction: %s", e)
            if local_id is not None:
                failed_items.append({'local_id': local_id, 'reason': str(e)})

    db.commit()
    if synced_ids:
        bump_data_version('sync', {
            'count': len(synced_ids),
            'user_id': user_id
        }, user_id=user_id, db=db)
    return jsonify({
        'ok': True,
        'synced_count': len(synced_ids),
        'synced_ids': synced_ids,
        'deduplicated_count': deduplicated_count,
        'server_ids': server_ids,
        'failed_items': failed_items
    })


@auto_track_bp.route('/api/sync/status', methods=['GET'], endpoint='api_sync_status')
@csrf.exempt
def api_sync_status():
    """Return cross-device sync status (supports both Web session and mobile API key)."""
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]
    res = get_sync_status(user_id=user_id, db=db)
    return jsonify(res), 200 if res.get('ok') else 400


@auto_track_bp.route('/download/apk', endpoint='download_apk')
def download_apk():
    root = current_app.root_path
    download_dir = os.path.join(root, 'static', 'download')
    response = send_from_directory(download_dir, 'ledger-app.apk', as_attachment=True, download_name='我的账本.apk')
    response.headers['Cache-Control'] = 'no-cache, no-store, must-revalidate, max-age=0'
    response.headers['Pragma'] = 'no-cache'
    response.headers['Expires'] = '0'
    return response


@auto_track_bp.route('/auto-track', endpoint='auto_track_page')
def auto_track_page():
    scheme = request.headers.get('X-Forwarded-Proto', request.scheme)
    if 'onrender.com' in request.host:
        scheme = 'https'
    base_url = f"{scheme}://{request.host}".rstrip('/')
    api_key = get_auto_track_key()
    current_username = session.get('username') or 'admin'
    webhook_url = f"{base_url}/api/auto-track?username={current_username}"
    webhook_url_with_key = f"{base_url}/api/auto-track?key={api_key}&username={current_username}"
    db = get_db()
    samples = db.execute("SELECT * FROM llm_learning_samples ORDER BY id ASC").fetchall()
    return render_template(
        'auto_track.html',
        api_key=api_key,
        webhook_url=webhook_url,
        webhook_url_with_key=webhook_url_with_key,
        current_username=current_username,
        llm_info=get_active_llm_provider(),
        samples=samples
    )


@auto_track_bp.route('/api/llm-samples', methods=['GET'], endpoint='api_llm_samples_list')
def api_llm_samples_list():
    db = get_db()
    rows = db.execute("SELECT * FROM llm_learning_samples ORDER BY id ASC").fetchall()
    return jsonify({'ok': True, 'samples': [dict(r) for r in rows]})


@auto_track_bp.route('/api/llm-samples/add', methods=['POST'], endpoint='api_llm_samples_add')
def api_llm_samples_add():
    if not session.get('logged_in'):
        return jsonify({'ok': False, 'message': '请先登录后再添加样本'}), 401
    db = get_db()
    data = request.get_json(silent=True) or request.form
    text = (data.get('text') or '').strip()
    if not text:
        return jsonify({'ok': False, 'message': '样本通知文本不能为空'}), 400

    label_type = (data.get('label_type') or 'expense').strip()
    is_real = 1 if data.get('is_real_transaction') in (True, 1, '1', 'true', 'True') else 0
    if label_type in ('promo', 'otp_notice'):
        is_real = 0

    amount = data.get('sample_amount')
    try:
        amount = float(amount) if amount not in (None, '', 'null') else None
    except Exception:
        amount = None

    merchant = (data.get('sample_merchant') or '').strip() or None
    category = (data.get('sample_category') or '').strip() or None
    notes = (data.get('notes') or '').strip() or None
    now = datetime.now().isoformat()
    user_id = session.get('user_id')

    db.execute('''
        INSERT INTO llm_learning_samples (user_id, text, label_type, is_real_transaction, sample_amount, sample_merchant, sample_category, notes, created_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
    ''', (user_id, text, label_type, is_real, amount, merchant, category, notes, now))
    db.commit()

    return jsonify({'ok': True, 'message': t('auto_track.sample_added_success', '成功录入学习样本库！大模型下次遇到类似通知将照此学习。')})


@auto_track_bp.route('/api/llm-samples/delete/<int:sample_id>', methods=['POST'], endpoint='api_llm_samples_delete')
def api_llm_samples_delete(sample_id):
    if not session.get('logged_in'):
        return jsonify({'ok': False, 'message': t('common.please_login', '请先登录')}), 401
    db = get_db()
    db.execute("DELETE FROM llm_learning_samples WHERE id = ?", (sample_id,))
    db.commit()
    return jsonify({'ok': True, 'message': t('auto_track.sample_deleted_success', '样本已成功删除')})


@auto_track_bp.route('/api/llm-samples/reset', methods=['POST'], endpoint='api_llm_samples_reset')
def api_llm_samples_reset():
    if not session.get('logged_in'):
        return jsonify({'ok': False, 'message': t('common.please_login', '请先登录')}), 401
    db = get_db()
    db.execute("DELETE FROM llm_learning_samples")
    db.commit()
    seed_learning_samples(db)
    return jsonify({'ok': True, 'message': t('auto_track.sample_reset_success', '已成功将学习样本库恢复为官方预设语料库！')})


def _resolve_native_user(db):
    req_key = request.headers.get('X-API-KEY') or request.headers.get('X-Auto-Track-Key')
    data = (request.get_json(silent=True) or request.form) if (request.is_json or request.form) else {}
    if not req_key and isinstance(data, dict):
        req_key = data.get('key')
    if not req_key:
        req_key = request.args.get('key')

    # 1. 优先通过 API Key 认证（原生 Companion App 标准通信方式，免 Cookie 与 CSRF 限制）
    if req_key and is_valid_api_key(req_key, db=db):
        req_clean = str(req_key).strip()
        # 检查是否为专属个人 API Key
        personal_user_id = None
        try:
            u_row = db.execute("SELECT id FROM users WHERE api_key = ?", (req_clean,)).fetchone()
            if u_row:
                personal_user_id = u_row['id']
        except Exception as e:
            logger.debug("Check personal api key in _resolve_native_user skipped: %s", e)

        if personal_user_id:
            # 个人 API Key 严格绑定其所属用户，禁止外部通过 username 参数越权访问其他用户
            return personal_user_id, None

        # 系统全局 API Key：允许指定特定 username 访问，或回退至默认关联用户
        target_username = (data.get('username') if isinstance(data, dict) else None) or request.args.get('username')
        if target_username:
            u_row = db.execute("SELECT id FROM users WHERE LOWER(username) = LOWER(?)", (target_username,)).fetchone()
            if not u_row:
                return None, (f"指定用户 '{target_username}' 不存在", 404)
            return u_row['id'], None

        user_id = get_user_id_from_api_key(req_clean, db=db)
        if not user_id:
            user_id = get_current_user_id()
        return user_id, None

    # 2. 如果未提供有效 API Key，检查 Web 会话 (Session Cookie)
    user_id = session.get('user_id')
    if not user_id:
        return None, ('未授权访问', 401)

    # 针对纯 Cookie 会话认证的写操作（POST / PUT / DELETE / PATCH），强制校验 CSRF 与跨源限制
    if request.method in ('POST', 'PUT', 'DELETE', 'PATCH'):
        origin = request.headers.get('Origin') or request.headers.get('Referer')
        host = request.headers.get('Host')
        if origin and host and host not in origin:
            return None, ('CSRF / 跨源校验失败：禁止跨域写操作', 403)

        if current_app.config.get('WTF_CSRF_ENABLED', True):
            csrf_token = (
                request.headers.get('X-CSRFToken') or
                request.headers.get('X-CSRF-Token') or
                (data.get('csrf_token') if isinstance(data, dict) else None)
            )
            try:
                from flask_wtf.csrf import validate_csrf
                validate_csrf(csrf_token)
            except Exception as e:
                logger.warning("Native endpoint session CSRF validation failed: %s", e)
                return None, ('CSRF 校验失败，请提供有效 CSRF Token 或 API Key', 403)

    return user_id, None


@auto_track_bp.route('/api/native/overview', methods=['GET'], endpoint='api_native_overview')
@csrf.exempt
def api_native_overview():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    period = request.args.get('period', 'month')
    selected_month = request.args.get('month')
    lang = request.args.get('lang') or request.headers.get('Accept-Language', 'zh')[:2].lower()
    if lang not in ('zh', 'en', 'ms'):
        lang = 'zh'
    res = get_native_overview_summary(user_id=user_id, period=period, selected_month=selected_month, db=db, lang=lang)
    return jsonify(res)


@auto_track_bp.route('/api/native/cashflow-analysis', methods=['GET', 'POST'])
@csrf.exempt
def api_native_cashflow_analysis():
    from services.cashflow_analysis_service import (
        get_monthly_cashflow_summary, update_bill_payment, update_bill, confirm_scheduled_transaction,
    )
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]
    try:
        if request.method == 'POST':
            payload = request.get_json(silent=True) or {}
            if not isinstance(payload, dict):
                raise ValueError('Expected a JSON object')
            if payload.get('action') == 'confirm':
                result = confirm_scheduled_transaction(user_id, int(payload.get('transaction_id', 0)), db,
                                                       undo=payload.get('undo') is True)
            elif payload.get('action') == 'bill':
                result = update_bill(user_id, payload.get('month'), payload.get('bill_key'), db,
                                     cancelled=payload.get('cancelled') is True,
                                     duplicate_of=payload.get('duplicate_of'), amount=payload.get('amount'))
            else:
                result = update_bill_payment(user_id, payload.get('month'), payload.get('bill_key'),
                                         int(payload.get('transaction_id', 0)), db,
                                         unlink=payload.get('unlink') is True, refund=payload.get('refund') is True)
        else:
            result = get_monthly_cashflow_summary(user_id, request.args.get('month') or date.today().strftime('%Y-%m'),
                                                  db, request.args.get('currency'))
        return jsonify(result)
    except (ValueError, TypeError) as error:
        db.rollback()
        return jsonify({'ok': False, 'message': str(error)}), 400


@auto_track_bp.route('/api/native/quick-categorize', methods=['POST'], endpoint='api_native_quick_categorize')
@csrf.exempt
def api_native_quick_categorize():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    data = request.get_json(silent=True) or request.form

    tx_id = data.get('transaction_id')
    category = data.get('category')
    remember = bool(data.get('remember_merchant', False))
    note = data.get('note')

    try:
        tx_id = int(tx_id)
    except (TypeError, ValueError):
        return jsonify({'ok': False, 'message': '无效的交易 ID'}), 400

    res = update_transaction_quick_category(
        user_id=user_id,
        transaction_id=tx_id,
        category=category,
        remember_merchant=remember,
        custom_note=note,
        db=db
    )
    if res.get('ok'):
        bump_data_version('transaction_update', {
            'id': tx_id,
            'category': category,
            'user_id': user_id
        })
    return jsonify(res)


@auto_track_bp.route('/api/native/transactions', methods=['GET', 'POST'], endpoint='api_native_transactions')
@csrf.exempt
def api_native_transactions():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    if request.method == 'GET':
        tx_type = request.args.get('type')
        month = request.args.get('month')
        category = request.args.get('category')
        search = request.args.get('search')
        account_id = request.args.get('account_id')
        start = request.args.get('start')
        end = request.args.get('end')
        min_amount = request.args.get('min_amount')
        max_amount = request.args.get('max_amount')
        source = request.args.get('source')
        channel = request.args.get('channel')
        try:
            account_id = int(account_id) if account_id else None
        except (ValueError, TypeError):
            account_id = None
        try:
            page = int(request.args.get('page', 1))
        except (ValueError, TypeError):
            page = 1
        try:
            limit = int(request.args.get('limit', 50))
        except (ValueError, TypeError):
            limit = 50

        lang = request.args.get('lang') or request.headers.get('Accept-Language', 'zh')[:2].lower()
        if lang not in ('zh', 'en', 'ms'):
            lang = 'zh'

        res = get_native_transactions_list(
            user_id=user_id,
            tx_type=tx_type,
            month=month,
            category=category,
            search=search,
            account_id=account_id,
            start=start,
            end=end,
            min_amount=min_amount,
            max_amount=max_amount,
            source=source,
            channel=channel,
            page=page,
            limit=limit,
            db=db,
            lang=lang
        )
        return jsonify(res)

    # POST: 新增交易
    data = request.get_json(silent=True) or request.form
    res = add_native_transaction(user_id=user_id, data=data, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/saved-filters', methods=['GET', 'POST'], endpoint='api_native_saved_filters')
@csrf.exempt
def api_native_saved_filters():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    if request.method == 'GET':
        filters = get_saved_filters(user_id=user_id, db=db)
        return jsonify({'ok': True, 'filters': filters})

    data = request.get_json(silent=True) or request.form
    name = data.get('name', '')
    criteria = data.get('criteria', {})
    is_pinned = int(data.get('is_pinned', 0))
    res = create_saved_filter(user_id=user_id, name=name, criteria=criteria, is_pinned=is_pinned, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/saved-filters/<int:filter_id>', methods=['PUT', 'POST', 'DELETE'], endpoint='api_native_saved_filter_item')
@csrf.exempt
def api_native_saved_filter_item(filter_id: int):
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    if request.method == 'DELETE':
        res = delete_saved_filter(user_id=user_id, filter_id=filter_id, db=db)
        status_code = 200 if res.get('ok') else 400
        return jsonify(res), status_code

    data = request.get_json(silent=True) or request.form
    name = data.get('name')
    criteria = data.get('criteria')
    is_pinned = data.get('is_pinned')
    order_num = data.get('order_num')
    res = update_saved_filter(
        user_id=user_id,
        filter_id=filter_id,
        name=name,
        criteria=criteria,
        is_pinned=is_pinned,
        order_num=order_num,
        db=db
    )
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/subscriptions/matches', methods=['GET'], endpoint='api_native_subscription_matches')
@csrf.exempt
def api_native_subscription_matches():
    """伴侣端智能获取近期支出与活跃订阅/分期计划的匹配候选"""
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]
    limit = request.args.get('limit', 50, type=int)
    matches = scan_unmatched_transactions(user_id=user_id, limit=limit, db=db)
    return jsonify({
        'ok': True,
        'matches': matches,
        'count': len(matches)
    })


@auto_track_bp.route('/api/native/subscriptions/<int:sub_id>/apply-match', methods=['POST'], endpoint='api_native_apply_subscription_match')
@csrf.exempt
def api_native_apply_subscription_match(sub_id: int):
    """伴侣端确认将指定交易与订阅匹配并顺延扣款日"""
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]
    data = request.get_json(silent=True) or request.form or {}
    tx_id = data.get('tx_id') or data.get('transaction_id')
    res = apply_subscription_match(user_id=user_id, sub_id=sub_id, tx_id=int(tx_id) if tx_id else None, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/installments/<int:inst_id>/apply-match', methods=['POST'], endpoint='api_native_apply_installment_match')
@csrf.exempt
def api_native_apply_installment_match(inst_id: int):
    """伴侣端确认将指定交易与分期计划匹配并递增期数"""
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]
    data = request.get_json(silent=True) or request.form or {}
    tx_id = data.get('tx_id') or data.get('transaction_id')
    res = apply_installment_match(user_id=user_id, inst_id=inst_id, tx_id=int(tx_id) if tx_id else None, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code



@auto_track_bp.route('/api/native/undo-transaction', methods=['POST'])
@csrf.exempt
def api_native_undo_transaction():
    from services.native_api_service import undo_native_transaction
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]
    data = request.get_json(silent=True)
    if not isinstance(data, dict):
        return jsonify({'ok': False, 'message': 'Expected a JSON object'}), 400
    tx_id = data.get('transaction_id')
    if isinstance(tx_id, bool) or not isinstance(tx_id, int) or tx_id <= 0:
        return jsonify({'ok': False, 'message': 'Invalid transaction_id'}), 400
    result = undo_native_transaction(user_id=user_id, tx_id=tx_id, db=db)
    return jsonify(result), 200 if result.get('ok') else 404


@auto_track_bp.route('/api/native/transactions/<int:tx_id>', methods=['PUT', 'POST', 'DELETE'], endpoint='api_native_transaction_item')
@csrf.exempt
def api_native_transaction_item(tx_id: int):
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    if request.method == 'DELETE':
        res = delete_native_transaction(user_id=user_id, tx_id=tx_id, db=db)
        status_code = 200 if res.get('ok') else 400
        return jsonify(res), status_code

    # PUT or POST (update)
    data = request.get_json(silent=True) or request.form
    res = update_native_transaction_full(user_id=user_id, tx_id=tx_id, data=data, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/accounts', methods=['GET', 'POST'], endpoint='api_native_accounts')
@csrf.exempt
def api_native_accounts():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    if request.method == 'GET':
        res = get_native_accounts_summary(user_id=user_id, db=db)
        return jsonify(res)

    data = request.get_json(silent=True) or request.form
    res = add_or_update_native_account(user_id=user_id, data=data, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/categories', methods=['GET'], endpoint='api_native_categories')
@csrf.exempt
def api_native_categories():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    res = get_native_categories_list(user_id=user_id, db=db)
    return jsonify(res)


@auto_track_bp.route('/api/native/tools-summary', methods=['GET'], endpoint='api_native_tools_summary')
@csrf.exempt
def api_native_tools_summary():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    res = get_native_tools_summary(user_id=user_id, db=db)
    return jsonify(res)


@auto_track_bp.route('/api/native/recycle-bin', methods=['GET'], endpoint='api_native_recycle_bin')
@csrf.exempt
def api_native_recycle_bin():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]
    page = request.args.get('page', 1, type=int)
    limit = request.args.get('limit', 50, type=int)
    search = request.args.get('search', '').strip() or None
    res = get_native_recycle_bin(user_id=user_id, page=page, limit=limit, search=search, db=db)
    return jsonify(res)


@auto_track_bp.route('/api/native/recycle-bin/<int:tx_id>/restore', methods=['POST'], endpoint='api_native_recycle_bin_restore')
@csrf.exempt
def api_native_recycle_bin_restore(tx_id: int):
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]
    res = restore_native_recycle_bin(user_id=user_id, tx_id=tx_id, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/recycle-bin/<int:tx_id>/permanent-delete', methods=['POST', 'DELETE'], endpoint='api_native_recycle_bin_permanent_delete')
@csrf.exempt
def api_native_recycle_bin_permanent_delete(tx_id: int):
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]
    res = permanent_delete_native_recycle_bin(user_id=user_id, tx_id=tx_id, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/recycle-bin/empty', methods=['POST', 'DELETE'], endpoint='api_native_recycle_bin_empty')
@csrf.exempt
def api_native_recycle_bin_empty():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]
    res = empty_native_recycle_bin(user_id=user_id, db=db)
    return jsonify(res)


@auto_track_bp.route('/api/native/records/undo/<int:snapshot_id>', methods=['POST'], endpoint='api_native_records_undo')
@csrf.exempt
def api_native_records_undo(snapshot_id: int):
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]
    res = undo_native_operation(user_id=user_id, snapshot_id=snapshot_id, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/accounts/<int:acc_id>/reconciliation', methods=['GET'], endpoint='api_native_account_reconciliation')
@csrf.exempt
def api_native_account_reconciliation(acc_id: int):
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]
    limit = request.args.get('limit', 50, type=int)
    res = get_account_reconciliation_details(account_id=acc_id, user_id=user_id, db=db, limit=limit)
    status_code = 200 if res.get('ok') else 404
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/accounts/<int:acc_id>/reconcile', methods=['POST'], endpoint='api_native_account_reconcile')
@csrf.exempt
def api_native_account_reconcile(acc_id: int):
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    data = request.get_json(silent=True) or request.form
    try:
        statement_balance = float(data.get('statement_balance', 0.0))
    except (ValueError, TypeError):
        return jsonify({'ok': False, 'message': '对账单余额格式不正确'}), 400

    auto_adjust = data.get('auto_adjust') in (True, 'true', '1', 1)
    note = (data.get('note') or '').strip()

    res = reconcile_account(
        account_id=acc_id,
        user_id=user_id,
        statement_balance=statement_balance,
        auto_adjust=auto_adjust,
        note=note,
        db=db
    )
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/transactions/<int:tx_id>/toggle-reconciled', methods=['POST'], endpoint='api_native_toggle_reconciled')
@csrf.exempt
def api_native_toggle_reconciled(tx_id: int):
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    data = request.get_json(silent=True) or request.form
    is_rec = data.get('is_reconciled')
    if is_rec is not None:
        is_rec = is_rec in (True, 'true', '1', 1)

    res = toggle_transaction_reconciled(tx_id=tx_id, user_id=user_id, db=db, is_reconciled=is_rec)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


# ---------------------------------------------------------------------------
# 原生伴侣端商户分类规则与纠正记忆 API (Native Category Rules API)
# ---------------------------------------------------------------------------

@auto_track_bp.route('/api/native/category-rules', methods=['GET'], endpoint='api_native_category_rules_list')
@csrf.exempt
def api_native_category_rules_list():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    search = request.args.get('search')
    page = request.args.get('page', 1, type=int)
    limit = request.args.get('limit', 50, type=int)

    res = get_category_rules(user_id=user_id, db=db, search=search, page=page, limit=limit)
    return jsonify(res), 200


@auto_track_bp.route('/api/native/category-rules', methods=['POST'], endpoint='api_native_category_rules_save')
@csrf.exempt
def api_native_category_rules_save():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    data = request.get_json(silent=True) or request.form
    merchant_pattern = (data.get('merchant_pattern') or data.get('pattern') or '').strip()
    category = (data.get('category') or '').strip()
    match_type = (data.get('match_type') or 'contains').strip()
    is_active = data.get('is_active', 1)
    if isinstance(is_active, str):
        is_active = 1 if is_active in ('1', 'true', 'True') else 0

    res = create_or_update_rule(
        user_id=user_id,
        merchant_pattern=merchant_pattern,
        category=category,
        match_type=match_type,
        is_active=is_active,
        db=db
    )
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/category-rules/delete', methods=['POST', 'DELETE'], endpoint='api_native_category_rules_delete')
@csrf.exempt
def api_native_category_rules_delete():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    data = request.get_json(silent=True) or request.form
    merchant_pattern = (data.get('merchant_pattern') or data.get('pattern') or request.args.get('merchant_pattern') or '').strip()

    res = delete_rule(user_id=user_id, merchant_pattern=merchant_pattern, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/category-rules/toggle', methods=['POST'], endpoint='api_native_category_rules_toggle')
@csrf.exempt
def api_native_category_rules_toggle():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    data = request.get_json(silent=True) or request.form
    merchant_pattern = (data.get('merchant_pattern') or data.get('pattern') or '').strip()

    res = toggle_rule_status(user_id=user_id, merchant_pattern=merchant_pattern, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/category-rules/apply-history', methods=['POST'], endpoint='api_native_category_rules_apply_history')
@csrf.exempt
def api_native_category_rules_apply_history():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    data = request.get_json(silent=True) or request.form
    merchant_pattern = (data.get('merchant_pattern') or data.get('pattern') or '').strip()
    category = (data.get('category') or '').strip()
    match_type = (data.get('match_type') or 'contains').strip()
    only_uncat = data.get('only_uncategorized') in (True, 'true', '1', 1)

    res = apply_rule_to_history(
        user_id=user_id,
        merchant_pattern=merchant_pattern,
        category=category,
        match_type=match_type,
        only_uncategorized=only_uncat,
        db=db
    )
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/category-rules/apply-all', methods=['POST'], endpoint='api_native_category_rules_apply_all')
@csrf.exempt
def api_native_category_rules_apply_all():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    data = request.get_json(silent=True) or request.form
    only_uncat = data.get('only_uncategorized') in (True, 'true', '1', 1, None)  # 默认 True

    res = apply_all_rules_to_history(
        user_id=user_id,
        only_uncategorized=only_uncat,
        db=db
    )
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


# ---------------------------------------------------------------------------
# 原生伴侣端预算管理 API (Native Budget API)
# ---------------------------------------------------------------------------

@auto_track_bp.route('/api/native/budgets', methods=['GET'], endpoint='api_native_budgets_overview')
@csrf.exempt
def api_native_budgets_overview():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    month = request.args.get('month')
    res = get_budget_overview(user_id=user_id, month=month, db=db)
    return jsonify(res), 200


@auto_track_bp.route('/api/native/budgets/overall', methods=['POST'], endpoint='api_native_budgets_overall')
@csrf.exempt
def api_native_budgets_overall():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    data = request.get_json(silent=True) or request.form
    try:
        limit = float(data.get('monthly_limit') or data.get('limit') or 0.0)
    except (ValueError, TypeError):
        limit = 0.0

    res = set_overall_budget(user_id=user_id, monthly_limit=limit, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/budgets/category', methods=['POST'], endpoint='api_native_budgets_category')
@csrf.exempt
def api_native_budgets_category():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    data = request.get_json(silent=True) or request.form
    category = (data.get('category') or '').strip()
    try:
        limit = float(data.get('monthly_limit') or data.get('limit') or 0.0)
    except (ValueError, TypeError):
        limit = 0.0

    res = set_category_budget_svc(user_id=user_id, category=category, monthly_limit=limit, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@auto_track_bp.route('/api/native/budgets/delete', methods=['POST', 'DELETE'], endpoint='api_native_budgets_delete')
@csrf.exempt
def api_native_budgets_delete():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        return jsonify({'ok': False, 'message': err[0]}), err[1]

    data = request.get_json(silent=True) or request.form
    category = (data.get('category') or '').strip()
    res = delete_category_budget(user_id=user_id, category=category, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code





