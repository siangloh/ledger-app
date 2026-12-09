import json
import math
import os
import re
import uuid
import sqlite3
import logging
from calendar import monthrange
from datetime import datetime, date
import pandas as pd
from flask import Blueprint, request, redirect, url_for, render_template, flash, jsonify, session

logger = logging.getLogger(__name__)

from core.config import UPLOAD_DIR
from core.db import (
    get_db,
    get_current_user_id,
    bump_data_version,
    get_latest_event,
    get_categories
)
from core.auth import is_ajax_request
from core.utils import (
    money_filter,
    get_savings_breakdown,
    get_category_budget_status,
    check_and_record_budget_alerts,
    generate_due_recurring
)
from services.ai_service import parse_nlp_with_llm
from services.notification_service import parse_nlp_text
from services.merchant_service import get_merchant_suggestions
from services.savings_service import (
    is_from_savings_tag,
    extract_savings_goal_name,
    extract_fixed_savings_name_from_tags,
    toggle_from_savings_tag,
    set_savings_goal_tag,
    get_savings_goal_name_by_id,
    apply_savings_goal_link_for_transaction,
    reconcile_savings_goal_for_transaction_edit,
    reverse_savings_goal_for_transaction_delete,
)
from services.trip_service import (
    extract_trip_name,
    set_trip_tag,
    get_active_trip,
)
from services.category_rules_service import (
    get_category_rules,
    create_or_update_rule,
    delete_rule,
    toggle_rule_status,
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
    delete_saved_filter,
    build_filter_sql,
    resolve_date_range
)
from services.source_tracking_service import (
    record_import_batch,
    get_transaction_source_details,
    get_supported_sources_for_filter,
    get_supported_channels_for_filter,
    format_source_display
)
from core.i18n import t

transactions_bp = Blueprint('transactions', __name__)



# ---------------------------------------------------------------------------
# 交易记录：新增 / 编辑 / 删除 / 列表
# ---------------------------------------------------------------------------

@transactions_bp.route('/transactions/add', methods=['POST'], endpoint='add_transaction')
def add_transaction():
    user_id = get_current_user_id()
    db = get_db()
    f = request.get_json(silent=True) if request.is_json else request.form
    if f is None:
        f = request.form
    try:
        amount = float(f.get('amount') or 0)
    except (ValueError, TypeError):
        amount = 0
    if not math.isfinite(amount) or amount <= 0:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.amount_must_be_positive', '金额必须是大于 0 的数字')}), 400
        flash(t('transactions.amount_must_be_positive', '金额必须是大于 0 的数字'), 'error')
        return redirect(url_for('index'))

    tx_type = f.get('type')
    group_name = f.get('group_name') or None
    if tx_type != 'income':
        group_name = None

    tx_date = f.get('date') or date.today().isoformat()
    tags = (f.get('tags') or '').strip()
    from_savings = 1 if (tx_type == 'expense' and (f.get('from_savings') in (1, '1', True, 'true', 'on') or is_from_savings_tag(tags))) else 0
    savings_goal_id = f.get('savings_goal_id')
    linked_goal_name = None
    linked_fixed_savings_name = None
    raw_gid_str = str(savings_goal_id).strip() if savings_goal_id is not None else ''
    if tx_type == 'expense' and from_savings and raw_gid_str.startswith('fixed:'):
        linked_fixed_savings_name = raw_gid_str[len('fixed:'):].strip() or None
        tags = toggle_from_savings_tag(tags, True, fixed_savings_name=linked_fixed_savings_name)
    elif ((tx_type == 'expense' and from_savings) or tx_type == 'savings') and raw_gid_str and not raw_gid_str.startswith('fixed:'):
        linked_goal_name = apply_savings_goal_link_for_transaction(
            user_id=user_id,
            tx_type=tx_type,
            amount=amount,
            goal_id=raw_gid_str,
            db=db,
        )
        if tx_type == 'expense' and from_savings:
            tags = toggle_from_savings_tag(tags, True, goal_name=linked_goal_name)
        elif tx_type == 'savings' and linked_goal_name:
            tags = set_savings_goal_tag(tags, linked_goal_name)
    elif tx_type == 'expense' and from_savings:
        linked_fixed_savings_name = extract_fixed_savings_name_from_tags(tags)
        linked_goal_name = extract_savings_goal_name(tags) if not linked_fixed_savings_name else None
        tags = toggle_from_savings_tag(
            tags,
            True,
            goal_name=linked_goal_name,
            fixed_savings_name=linked_fixed_savings_name,
        )

    raw_trip_name = (f.get('trip_name') or '').strip()
    include_in_trip = f.get('include_in_trip') in (1, '1', True, 'true', 'True', 'on')
    if tx_type == 'expense':
        if raw_trip_name:
            tags = set_trip_tag(tags, raw_trip_name)
        elif include_in_trip:
            active_trip = get_active_trip(user_id=user_id, db=db)
            if active_trip and active_trip.get('name'):
                tags = set_trip_tag(tags, active_trip['name'])
    elif raw_trip_name:
        tags = set_trip_tag(tags, raw_trip_name)

    from_savings_category = (f.get('from_savings_category') or '').strip() if from_savings else None
    if from_savings and not from_savings_category:
        from_savings_category = linked_fixed_savings_name or linked_goal_name or f.get('category') or '储蓄'

    account_id = f.get('account_id')
    try:
        account_id = int(account_id) if account_id else None
    except (ValueError, TypeError):
        account_id = None

    cur = db.execute(
        'INSERT INTO transactions (user_id, date, type, group_name, category, amount, note, source, created_at, from_savings, from_savings_category, tags, account_id) '
        'VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)',
        (user_id, tx_date, tx_type, group_name, f.get('category'), amount, f.get('note', ''),
         f.get('source', 'manual'), datetime.now().isoformat(), from_savings, from_savings_category, tags, account_id)
    )

    clean_tx_note = (f.get('note') or '').strip()
    clean_tx_cat = (f.get('category') or '').strip()
    if clean_tx_note and clean_tx_cat and tx_type == 'expense':
        try:
            db.execute(
                'INSERT OR REPLACE INTO merchant_category_overrides (user_id, merchant_note, category, updated_at) VALUES (?, ?, ?, ?)',
                (str(user_id), clean_tx_note, clean_tx_cat, datetime.now().isoformat())
            )
        except Exception as e:
            logger.debug("Auto-save merchant override in add_transaction skipped: %s", e)

    db.commit()
    new_version = bump_data_version('add', {
        'id': cur.lastrowid,
        'note': f.get('note', ''),
        'amount': amount,
        'category': f.get('category'),
        'type': tx_type,
        'date': tx_date,
        'from_savings': from_savings,
        'from_savings_category': from_savings_category,
        'source': f.get('source', 'manual'),
        'user_id': user_id
    }, user_id=user_id, db=db)

    budget_alert = None
    if tx_type == 'expense':
        budget_alert = check_and_record_budget_alerts(db, user_id, f.get('category'), tx_date[:7])
        if budget_alert and not is_ajax_request():
            flash(budget_alert['message'], 'warning' if budget_alert['threshold'] < 100 else 'error')

    if is_ajax_request():
        savings_pool, total_pool = get_savings_breakdown(db, user_id)
        # 实时计算当月的最新收入构成与支出分类占比，供前端即时局部更新图表与图例
        tx_month = tx_date[:7]
        y, m = map(int, tx_month.split('-'))
        ld = monthrange(y, m)[1]
        m_start = f'{tx_month}-01'
        m_end = f'{tx_month}-{ld:02d}'
        m_rows = db.execute(
            'SELECT type, group_name, category, amount FROM transactions WHERE user_id = ? AND date BETWEEN ? AND ? AND deleted_at IS NULL',
            (user_id, m_start, m_end)
        ).fetchall()
        m_inc = {'main': 0.0, 'side': 0.0}
        m_exp = {}
        for r in m_rows:
            if r['type'] == 'income':
                gn = r['group_name'] or 'main'
                m_inc[gn] = m_inc.get(gn, 0.0) + r['amount']
            elif r['type'] == 'expense':
                c = r['category'] or '其他'
                m_exp[c] = m_exp.get(c, 0.0) + r['amount']

        return jsonify({
            'ok': True,
            'message': t('transactions.record_added', '记录已添加'),
            'version': new_version,
            'transaction': {
                'id': cur.lastrowid,
                'date': tx_date,
                'type': tx_type,
                'group_name': group_name,
                'category': f.get('category'),
                'amount': amount,
                'note': f.get('note', ''),
                'tags': tags,
                'from_savings': from_savings,
                'from_savings_category': from_savings_category,
                'savings_goal_name': linked_goal_name,
                'fixed_savings_name': linked_fixed_savings_name,
                'trip_name': extract_trip_name(tags),
            },
            'savings_pool': savings_pool,
            'total_savings_pool': total_pool,
            'chart_data': {
                'month': tx_month,
                'income': {
                    'labels': ['主业收入', '副业收入'],
                    'values': [round(m_inc.get('main', 0.0), 2), round(m_inc.get('side', 0.0), 2)]
                },
                'expense': {
                    'labels': [k for k, _ in sorted(m_exp.items(), key=lambda x: x[1], reverse=True)],
                    'values': [round(v, 2) for _, v in sorted(m_exp.items(), key=lambda x: x[1], reverse=True)]
                }
            },
            'budget_alert': budget_alert
        })

    flash(t('transactions.record_added', '记录已添加'), 'success')
    return redirect(url_for('index', month=tx_date[:7]))


@transactions_bp.route('/records', endpoint='records')
def records():
    user_id = get_current_user_id()
    db = get_db()

    filter_id = request.args.get('filter_id', type=int)
    saved_filter_obj = None
    if filter_id:
        filter_row = db.execute("SELECT * FROM saved_filters WHERE id = ? AND user_id = ?", (filter_id, str(user_id))).fetchone()
        if filter_row:
            try:
                saved_filter_obj = json.loads(filter_row['criteria']) if isinstance(filter_row['criteria'], str) else (filter_row['criteria'] or {})
            except Exception:
                saved_filter_obj = {}

    criteria = saved_filter_obj or {}

    # 优先从 request.args 取值，若未传递且指定了 filter_id 则使用预设中的条件
    q = request.args.get('q', criteria.get('q', ''))
    start = request.args.get('start', criteria.get('start', ''))
    end = request.args.get('end', criteria.get('end', ''))
    date_range = request.args.get('date_range', criteria.get('date_range', ''))
    type_ = request.args.get('type', criteria.get('type', ''))
    category = request.args.get('category', criteria.get('category', ''))
    account_id = request.args.get('account_id', criteria.get('account_id', ''))
    min_amount = request.args.get('min_amount', criteria.get('min_amount', ''))
    max_amount = request.args.get('max_amount', criteria.get('max_amount', ''))
    source = request.args.get('source', criteria.get('source', ''))
    channel = request.args.get('channel', criteria.get('channel', ''))

    page = request.args.get('page', 1, type=int)
    if page < 1:
        page = 1
    page_size = request.args.get('page_size', 25, type=int)
    if page_size < 1 or page_size > 100:
        page_size = 25

    effective_start, effective_end = resolve_date_range(date_range, start, end)

    where_sql, params = build_filter_sql(
        user_id=user_id,
        q=q,
        tx_type=type_,
        category=category,
        account_id=account_id,
        start=start,
        end=end,
        date_range=date_range,
        min_amount=min_amount,
        max_amount=max_amount,
        source=source,
        channel=channel
    )

    # 1. 单次快速聚合汇总统计总览金额与匹配总笔数（无需加载全量记录到内存）
    agg_sql = f'''
        SELECT
            COUNT(*) as total_count,
            COALESCE(SUM(CASE WHEN type = 'income' THEN amount ELSE 0 END), 0.0) as total_income,
            COALESCE(SUM(CASE WHEN type = 'expense' THEN amount ELSE 0 END), 0.0) as total_expense,
            COALESCE(SUM(CASE
                WHEN type = 'savings' THEN amount
                WHEN type = 'expense' AND (
                    COALESCE(from_savings, 0) = 1
                    OR LOWER(COALESCE(tags, '')) LIKE '%动用储蓄%'
                    OR LOWER(COALESCE(tags, '')) LIKE '%from_savings%'
                ) THEN -amount
                ELSE 0
            END), 0.0) as total_savings
        FROM transactions
        WHERE {where_sql}
    '''
    agg_row = db.execute(agg_sql, params).fetchone()
    total_count = agg_row['total_count'] if agg_row else 0
    total_income = agg_row['total_income'] if agg_row else 0.0
    total_expense = agg_row['total_expense'] if agg_row else 0.0
    total_savings = agg_row['total_savings'] if agg_row else 0.0

    # 2. 分页懒加载：仅拉取当前页记录，滑动到底部时流式增量读取
    offset = (page - 1) * page_size
    query = f'SELECT * FROM transactions WHERE {where_sql} ORDER BY date DESC, id DESC LIMIT ? OFFSET ?'
    rows = db.execute(query, params + [page_size, offset]).fetchall()

    has_more = (offset + len(rows)) < total_count
    next_page = page + 1 if has_more else None

    all_categories = db.execute(
        'SELECT DISTINCT category FROM transactions WHERE user_id = ? AND category IS NOT NULL AND deleted_at IS NULL ORDER BY category',
        (user_id,)
    ).fetchall()
    categories = [c['category'] for c in all_categories]

    accounts = db.execute(
        'SELECT id, name, type, currency FROM accounts WHERE user_id = ? AND is_active = 1 ORDER BY id',
        (user_id,)
    ).fetchall()

    saved_filters = get_saved_filters(user_id=user_id, db=db)

    latest_evt = get_latest_event(user_id=user_id, db=db)
    latest_id = latest_evt['data'].get('id') if latest_evt and latest_evt.get('data') else None

    # HTMX 触底流式加载更多行（仅返回追加的 <tr> 列表和下一个触底哨兵）
    if request.args.get('partial_rows') == '1':
        return render_template(
            'partials/records_rows.html',
            rows=rows,
            has_more=has_more,
            page=page,
            next_page=next_page,
            total_count=total_count,
            latest_id=latest_id,
            start=start,
            end=end,
            date_range=date_range,
            type=type_,
            type_=type_,
            category=category,
            account_id=account_id,
            min_amount=min_amount,
            max_amount=max_amount,
            source=source,
            channel=channel,
            supported_sources=get_supported_sources_for_filter(),
            supported_channels=get_supported_channels_for_filter(),
            format_source_display=format_source_display,
            is_from_savings_tag=is_from_savings_tag,
            extract_savings_goal_name=extract_savings_goal_name,
            extract_fixed_savings_name_from_tags=extract_fixed_savings_name_from_tags,
            extract_trip_name=extract_trip_name,
            q=q,
            filter_id=filter_id,
            page_size=page_size
        )

    # 局部更新（如筛选表单提交、实时 WebSocket/轮询同步）
    if request.args.get('partial') == '1':
        return render_template(
            'partials/records_content.html',
            rows=rows,
            total_income=total_income,
            total_expense=total_expense,
            total_savings=total_savings,
            total_count=total_count,
            has_more=has_more,
            page=page,
            next_page=next_page,
            latest_id=latest_id,
            start=start,
            end=end,
            date_range=date_range,
            type=type_,
            type_=type_,
            category=category,
            account_id=account_id,
            min_amount=min_amount,
            max_amount=max_amount,
            source=source,
            channel=channel,
            supported_sources=get_supported_sources_for_filter(),
            supported_channels=get_supported_channels_for_filter(),
            format_source_display=format_source_display,
            is_from_savings_tag=is_from_savings_tag,
            extract_savings_goal_name=extract_savings_goal_name,
            extract_fixed_savings_name_from_tags=extract_fixed_savings_name_from_tags,
            extract_trip_name=extract_trip_name,
            q=q,
            filter_id=filter_id,
            page_size=page_size
        )

    income_categories = {
        'main': get_categories(db, 'income', 'main', user_id),
        'side': get_categories(db, 'income', 'side', user_id),
    }
    expense_categories = get_categories(db, 'expense', None, user_id)
    savings_categories = get_categories(db, 'savings', None, user_id)
    savings_pool_by_category, total_savings_pool = get_savings_breakdown(db, user_id)

    return render_template(
        'records.html',
        rows=rows,
        start=start,
        end=end,
        date_range=date_range,
        effective_start=effective_start,
        effective_end=effective_end,
        type=type_,
        type_=type_,
        category=category,
        account_id=account_id,
        min_amount=min_amount,
        max_amount=max_amount,
        source=source,
        channel=channel,
        supported_sources=get_supported_sources_for_filter(),
        supported_channels=get_supported_channels_for_filter(),
        format_source_display=format_source_display,
        is_from_savings_tag=is_from_savings_tag,
        extract_savings_goal_name=extract_savings_goal_name,
        extract_fixed_savings_name_from_tags=extract_fixed_savings_name_from_tags,
        extract_trip_name=extract_trip_name,
        q=q,
        filter_id=filter_id,
        categories=categories,
        accounts=accounts,
        saved_filters=saved_filters,
        income_categories=income_categories,
        expense_categories=expense_categories,
        savings_categories=savings_categories,
        savings_pool_by_category=savings_pool_by_category,
        total_income=total_income,
        total_expense=total_expense,
        total_savings=total_savings,
        total_count=total_count,
        has_more=has_more,
        page=page,
        next_page=next_page,
        latest_id=latest_id,
        page_size=page_size
    )


@transactions_bp.route('/api/saved-filters', methods=['GET', 'POST'], endpoint='api_saved_filters')
def api_saved_filters():
    user_id = get_current_user_id()
    db = get_db()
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


@transactions_bp.route('/api/saved-filters/<int:filter_id>', methods=['PUT', 'POST', 'DELETE'], endpoint='api_saved_filter_item')
def api_saved_filter_item(filter_id: int):
    user_id = get_current_user_id()
    db = get_db()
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


@transactions_bp.route('/api/saved-filters/<int:filter_id>/toggle-pin', methods=['POST'], endpoint='api_saved_filter_toggle_pin')
def api_saved_filter_toggle_pin(filter_id: int):
    user_id = get_current_user_id()
    db = get_db()
    row = db.execute("SELECT is_pinned FROM saved_filters WHERE id = ? AND user_id = ?", (filter_id, str(user_id))).fetchone()
    if not row:
        return jsonify({'ok': False, 'message': 'Filter not found'}), 404
    new_pinned = 0 if row['is_pinned'] else 1
    res = update_saved_filter(user_id=user_id, filter_id=filter_id, is_pinned=new_pinned, db=db)
    if res.get('ok'):
        res['is_pinned'] = bool(new_pinned)
    return jsonify(res)



@transactions_bp.route('/records/<int:tx_id>/edit', methods=['GET', 'POST'], endpoint='edit_record')
def edit_record(tx_id):
    user_id = get_current_user_id()
    db = get_db()
    if request.method == 'POST':
        f = request.get_json(silent=True) if request.is_json else request.form
        if f is None:
            f = request.form
        tx_type = f.get('type')
        group_name = f.get('group_name') or None
        if tx_type != 'income':
            group_name = None
        try:
            amount = float(f.get('amount') or 0)
        except (ValueError, TypeError):
            amount = 0
        new_category = f.get('category')

        # 检查是否为 auto_track / notification 来源且修改了分类，若是则记忆商户-分类映射覆盖
        current_tx = db.execute(
            'SELECT source, note, category, type, amount, from_savings, tags FROM transactions WHERE id=? AND user_id=?',
            (tx_id, user_id),
        ).fetchone()
        if current_tx and current_tx['source'] in ('auto_track', 'auto_track_confirmed', 'notification') and current_tx['note'] and new_category:
            merchant_note = current_tx['note'].strip()
            if merchant_note:
                now_str = datetime.now().isoformat()
                db.execute(
                    'INSERT OR REPLACE INTO merchant_category_overrides (user_id, merchant_note, category, updated_at) VALUES (?, ?, ?, ?)',
                    (str(user_id), merchant_note, new_category, now_str)
                )

        tags = (f.get('tags') or '').strip()
        raw_from_savings = f.get('from_savings')
        if raw_from_savings in (0, '0', False, 'false'):
            from_savings = 0
        else:
            from_savings = 1 if (tx_type == 'expense' and (raw_from_savings in (1, '1', True, 'true', 'on') or is_from_savings_tag(tags))) else 0

        fixed_name = None
        linked_goal_name = None
        if from_savings:
            if 'savings_goal_id' in f:
                raw_gid = f.get('savings_goal_id')
                raw_gid_str = str(raw_gid).strip() if raw_gid is not None else ''
                if raw_gid_str.startswith('fixed:'):
                    fixed_name = raw_gid_str[len('fixed:'):].strip() or None
                    tags = toggle_from_savings_tag(tags, True, fixed_savings_name=fixed_name)
                elif raw_gid_str:
                    linked_goal_name = get_savings_goal_name_by_id(user_id=user_id, goal_id=raw_gid_str, db=db)
                    tags = toggle_from_savings_tag(tags, True, goal_name=linked_goal_name)
                else:
                    tags = toggle_from_savings_tag(tags, True)
            else:
                fixed_name = extract_fixed_savings_name_from_tags(tags)
                linked_goal_name = extract_savings_goal_name(tags) if not fixed_name else None
                tags = toggle_from_savings_tag(
                    tags,
                    True,
                    goal_name=linked_goal_name,
                    fixed_savings_name=fixed_name,
                )
        elif tx_type == 'savings' and 'savings_goal_id' in f:
            raw_gid = f.get('savings_goal_id')
            raw_gid_str = str(raw_gid).strip() if raw_gid is not None else ''
            linked_goal_name = (
                get_savings_goal_name_by_id(user_id=user_id, goal_id=raw_gid_str, db=db)
                if raw_gid_str and not raw_gid_str.startswith('fixed:')
                else None
            )
            tags = set_savings_goal_tag(tags, linked_goal_name)
        else:
            tags = toggle_from_savings_tag(tags, False)

        from_savings_category = (f.get('from_savings_category') or '').strip() if from_savings else None
        if from_savings and not from_savings_category:
            from_savings_category = fixed_name or linked_goal_name or f.get('category') or '储蓄'

        reconcile_savings_goal_for_transaction_edit(
            user_id=user_id,
            old_tx=current_tx,
            new_tx={
                'type': tx_type,
                'amount': amount,
                'from_savings': from_savings,
                'tags': tags,
            },
            db=db,
        )

        now_iso = datetime.now().isoformat()
        account_id_val = f.get('account_id')
        if account_id_val is not None and str(account_id_val).strip() != '':
            try:
                aid_int = int(account_id_val)
                db.execute(
                    'UPDATE transactions SET date=?, type=?, group_name=?, category=?, amount=?, note=?, from_savings=?, from_savings_category=?, tags=?, account_id=?, updated_at=?, last_edit_source=? WHERE id=? AND user_id=?',
                    (f.get('date'), tx_type, group_name, new_category, amount, f.get('note', ''), from_savings, from_savings_category, tags, aid_int, now_iso, 'web_edit', tx_id, user_id)
                )
            except (ValueError, TypeError):
                db.execute(
                    'UPDATE transactions SET date=?, type=?, group_name=?, category=?, amount=?, note=?, from_savings=?, from_savings_category=?, tags=?, updated_at=?, last_edit_source=? WHERE id=? AND user_id=?',
                    (f.get('date'), tx_type, group_name, new_category, amount, f.get('note', ''), from_savings, from_savings_category, tags, now_iso, 'web_edit', tx_id, user_id)
                )
        else:
            db.execute(
                'UPDATE transactions SET date=?, type=?, group_name=?, category=?, amount=?, note=?, from_savings=?, from_savings_category=?, tags=?, updated_at=?, last_edit_source=? WHERE id=? AND user_id=?',
                (f.get('date'), tx_type, group_name, new_category, amount, f.get('note', ''), from_savings, from_savings_category, tags, now_iso, 'web_edit', tx_id, user_id)
            )
        db.commit()
        bump_data_version('edit', {'id': tx_id, 'from_savings': from_savings, 'from_savings_category': from_savings_category}, user_id=user_id, db=db)

        budget_alert = None
        if tx_type == 'expense':
            budget_alert = check_and_record_budget_alerts(db, user_id, new_category, (f.get('date') or '')[:7])
            if budget_alert and not is_ajax_request():
                flash(budget_alert['message'], 'warning' if budget_alert['threshold'] < 100 else 'error')

        if is_ajax_request():
            return jsonify({'ok': True, 'message': t('transactions.record_updated', '记录已更新'), 'tags': tags, 'budget_alert': budget_alert})

        flash(t('transactions.record_updated', '记录已更新'), 'success')
        return redirect(url_for('records'))

    row = db.execute('SELECT * FROM transactions WHERE id=? AND user_id=?', (tx_id, user_id)).fetchone()
    if not row:
        if request.args.get('format') == 'json' or request.headers.get('Accept') == 'application/json':
            return jsonify({'ok': False, 'message': t('records.empty', '记录未找到')}), 404
        flash(t('records.empty', '记录未找到'), 'error')
        return redirect(url_for('records'))

    income_categories = {
        'main': get_categories(db, 'income', 'main', user_id),
        'side': get_categories(db, 'income', 'side', user_id),
    }
    expense_categories = get_categories(db, 'expense', None, user_id)
    savings_categories = get_categories(db, 'savings', None, user_id)
    savings_pool_by_category, total_savings_pool = get_savings_breakdown(db, user_id)

    if request.args.get('format') == 'json' or request.headers.get('Accept') == 'application/json':
        return jsonify({
            'ok': True,
            'row': dict(row),
            'income_categories': income_categories,
            'expense_categories': expense_categories,
            'savings_categories': savings_categories,
            'savings_pool_by_category': savings_pool_by_category,
        })

    return render_template(
        'edit_record.html', row=row,
        income_categories=income_categories,
        expense_categories=expense_categories,
        savings_categories=savings_categories,
        savings_pool_by_category=savings_pool_by_category,
        is_from_savings_tag=is_from_savings_tag,
        extract_savings_goal_name=extract_savings_goal_name,
        extract_fixed_savings_name_from_tags=extract_fixed_savings_name_from_tags,
    )


@transactions_bp.route('/records/<int:tx_id>/delete', methods=['POST'], endpoint='delete_record')
def delete_record(tx_id):
    user_id = get_current_user_id()
    db = get_db()
    row = db.execute('SELECT * FROM transactions WHERE id=? AND user_id=? AND deleted_at IS NULL', (tx_id, user_id)).fetchone()
    if not row:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('records.empty', '记录不存在或已在回收站')}), 404
        flash(t('records.empty', '记录不存在或已在回收站'), 'error')
        return redirect(url_for('records'))

    now_iso = datetime.now().isoformat()
    snapshot_items = [{
        'id': row['id'],
        'date': row['date'],
        'type': row['type'],
        'group_name': row['group_name'],
        'category': row['category'],
        'amount': row['amount'],
        'note': row['note'],
        'tags': row['tags'],
        'account_id': row['account_id'],
        'deleted_at': row['deleted_at']
    }]
    desc = f"删除记录: {row['date']} {row['category'] or ''} {row['amount']}"
    cur = db.execute(
        "INSERT INTO operation_snapshots (user_id, operation_type, description, snapshot_data, created_at) VALUES (?, ?, ?, ?, ?)",
        (str(user_id), 'single_delete', desc, json.dumps(snapshot_items), now_iso)
    )
    snapshot_id = cur.lastrowid

    reverse_savings_goal_for_transaction_delete(user_id=user_id, tx=row, db=db)
    db.execute('UPDATE transactions SET deleted_at=? WHERE id=? AND user_id=?', (now_iso, tx_id, user_id))
    db.commit()
    bump_data_version('delete', {'id': tx_id, 'snapshot_id': snapshot_id, 'recycle': True}, user_id=user_id, db=db)

    msg = t('transactions.record_recycled', '记录已移入回收站')
    if is_ajax_request():
        return jsonify({
            'ok': True,
            'message': msg,
            'id': tx_id,
            'snapshot_id': snapshot_id,
            'undo_url': url_for('transactions.undo_operation', snapshot_id=snapshot_id)
        })

    flash(msg, 'success')
    return redirect(url_for('records'))


@transactions_bp.route('/records/batch-delete', methods=['POST'], endpoint='batch_delete_records')
def batch_delete_records():
    user_id = get_current_user_id()
    db = get_db()
    ids = request.form.getlist('ids')
    if not ids and request.is_json:
        ids = request.json.get('ids', [])
    if not ids:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.no_records_selected', '未选中任何记录')}), 400
        flash(t('transactions.no_records_selected', '未选中任何记录'), 'error')
        return redirect(url_for('records'))

    # 安全地过滤数字 ID
    valid_ids = []
    for i in ids:
        try:
            valid_ids.append(int(i))
        except (ValueError, TypeError):
            pass

    if valid_ids:
        placeholders = ','.join('?' * len(valid_ids))
        rows = db.execute(
            f'SELECT * FROM transactions WHERE user_id = ? AND id IN ({placeholders}) AND deleted_at IS NULL',
            [user_id] + valid_ids
        ).fetchall()
        if not rows:
            if is_ajax_request():
                return jsonify({'ok': False, 'message': t('transactions.no_valid_records_selected', '未选中有效的记录或均已在回收站')}), 400
            flash(t('transactions.no_valid_records_selected', '未选中有效的记录或均已在回收站'), 'error')
            return redirect(url_for('records'))

        actual_ids = [r['id'] for r in rows]
        now_iso = datetime.now().isoformat()
        snapshot_items = [{
            'id': r['id'],
            'date': r['date'],
            'type': r['type'],
            'group_name': r['group_name'],
            'category': r['category'],
            'amount': r['amount'],
            'note': r['note'],
            'tags': r['tags'],
            'account_id': r['account_id'],
            'deleted_at': r['deleted_at']
        } for r in rows]
        desc = f"批量删除 {len(actual_ids)} 条记录"
        cur = db.execute(
            "INSERT INTO operation_snapshots (user_id, operation_type, description, snapshot_data, created_at) VALUES (?, ?, ?, ?, ?)",
            (str(user_id), 'batch_delete', desc, json.dumps(snapshot_items), now_iso)
        )
        snapshot_id = cur.lastrowid

        act_placeholders = ','.join('?' * len(actual_ids))
        db.execute(f'UPDATE transactions SET deleted_at = ? WHERE user_id = ? AND id IN ({act_placeholders})', [now_iso, user_id] + actual_ids)
        db.commit()
        bump_data_version('batch_delete', {'count': len(actual_ids), 'snapshot_id': snapshot_id, 'recycle': True}, user_id=user_id, db=db)

        msg = t('transactions.batch_recycled', '成功将 {count} 条记录移入回收站', count=len(actual_ids))
        if is_ajax_request():
            return jsonify({
                'ok': True,
                'message': msg,
                'deleted_ids': actual_ids,
                'snapshot_id': snapshot_id,
                'undo_url': url_for('transactions.undo_operation', snapshot_id=snapshot_id)
            })

        flash(msg, 'success')
    else:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.no_valid_records_selected', '未选中有效的记录')}), 400
        flash(t('transactions.no_valid_records_selected', '未选中有效的记录'), 'error')

    return redirect(url_for('records'))


@transactions_bp.route('/records/batch-edit', methods=['POST'], endpoint='batch_edit_records')
def batch_edit_records():
    """批量修改记录的分类与类型"""
    user_id = get_current_user_id()
    db = get_db()
    json_data = request.get_json(silent=True) if request.is_json else None
    if json_data:
        ids = json_data.get('ids', [])
        new_type = json_data.get('type')
        new_category = json_data.get('category')
        group_name = json_data.get('group_name') or None
    else:
        ids = request.form.getlist('ids')
        new_type = request.form.get('type')
        new_category = request.form.get('category')
        group_name = request.form.get('group_name') or None
    if new_type and new_type != 'income':
        group_name = None

    if not ids:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.no_records_selected', '未选中任何记录')}), 400
        flash(t('transactions.no_records_selected', '未选中任何记录'), 'error')
        return redirect(url_for('records'))

    valid_ids = []
    for i in ids:
        try:
            valid_ids.append(int(i))
        except ValueError:
            pass

    if not valid_ids:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.no_valid_records_selected', '未选中有效的记录')}), 400
        flash(t('transactions.no_valid_records_selected', '未选中有效的记录'), 'error')
        return redirect(url_for('records'))

    if not new_type and not new_category:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.no_edit_fields_specified', '未指定需要修改的分类或类型')}), 400
        flash(t('transactions.no_edit_fields_specified', '未指定需要修改的分类或类型'), 'warning')
        return redirect(url_for('records'))

    updates = []
    params = []
    if new_type:
        updates.append("type = ?")
        params.append(new_type)
        if new_type == 'income' and group_name:
            updates.append("group_name = ?")
            params.append(group_name)
        elif new_type != 'income':
            updates.append("group_name = NULL")

    if new_category:
        updates.append("category = ?")
        params.append(new_category)

    updates.append("updated_at = ?")
    params.append(datetime.now().isoformat())
    updates.append("last_edit_source = ?")
    params.append('web_batch_edit')

    set_clause = ", ".join(updates)
    placeholders = ','.join('?' * len(valid_ids))

    # 构建快照以便一键撤销批量修改
    rows = db.execute(
        f"SELECT id, type, group_name, category FROM transactions WHERE user_id = ? AND id IN ({placeholders}) AND deleted_at IS NULL",
        [user_id] + valid_ids
    ).fetchall()
    snapshot_items = [{
        'id': r['id'],
        'type': r['type'],
        'group_name': r['group_name'],
        'category': r['category']
    } for r in rows]
    desc = f"批量修改分类/类型 {len(rows)} 条记录"
    cur = db.execute(
        "INSERT INTO operation_snapshots (user_id, operation_type, description, snapshot_data, created_at) VALUES (?, ?, ?, ?, ?)",
        (str(user_id), 'batch_edit', desc, json.dumps(snapshot_items), datetime.now().isoformat())
    )
    snapshot_id = cur.lastrowid

    sql = f"UPDATE transactions SET {set_clause} WHERE user_id = ? AND id IN ({placeholders}) AND deleted_at IS NULL"
    db.execute(sql, params + [user_id] + valid_ids)
    db.commit()
    bump_data_version('batch_edit', {'count': len(valid_ids), 'snapshot_id': snapshot_id}, user_id=user_id, db=db)

    # 批量修改后，对涉及到的每个支出分类各检查一次是否需要发出超支提醒
    budget_alerts = []
    if new_type is None or new_type == 'expense':
        touched_cats = db.execute(
            f"SELECT DISTINCT category FROM transactions WHERE user_id = ? AND type = 'expense' AND id IN ({placeholders})",
            [user_id] + valid_ids
        ).fetchall()
        this_month = date.today().strftime('%Y-%m')
        for row in touched_cats:
            alert = check_and_record_budget_alerts(db, user_id, row['category'], this_month)
            if alert:
                budget_alerts.append(alert)
                if not is_ajax_request():
                    flash(alert['message'], 'warning' if alert['threshold'] < 100 else 'error')

    msg = t('transactions.batch_edited', '成功批量修改 {count} 条记录', count=len(valid_ids))
    if is_ajax_request():
        return jsonify({
            'ok': True,
            'message': msg,
            'edited_ids': valid_ids,
            'snapshot_id': snapshot_id,
            'undo_url': f'/records/undo/{snapshot_id}',
            'budget_alerts': budget_alerts
        })

    flash(msg, 'success')
    return redirect(url_for('records'))


# ---------------------------------------------------------------------------
# 自然语言快速记账
# ---------------------------------------------------------------------------

@transactions_bp.route('/nlp/parse', methods=['POST'], endpoint='nlp_parse')
def nlp_parse():
    text = request.form.get('text', '').strip()
    if not text:
        return {'ok': False, 'message': t('transactions.nlp_enter_content', '请输入内容后再点智能解析')}

    # 1. 优先调用 LLM 深度智能解析
    llm_parsed = parse_nlp_with_llm(text)
    if llm_parsed and llm_parsed.get('amount'):
        return {
            'ok': True,
            'parsed': llm_parsed,
            'source': 'llm',
            'warnings': [],
            'original_text': text
        }

    # 2. 回退到本地规则解析器
    parsed, warnings = parse_nlp_text(text)
    if parsed is None:
        return {'ok': False, 'message': '解析失败：' + '；'.join(warnings) + '。请改用下方快速录入表单手动填写。'}

    return {'ok': True, 'parsed': parsed, 'source': 'rule', 'warnings': warnings, 'original_text': text}


# ---------------------------------------------------------------------------
# 还款记录冲减与近期支出
# ---------------------------------------------------------------------------

@transactions_bp.route('/api/transactions/recent-expenses', methods=['GET'], endpoint='api_recent_expenses')
def api_recent_expenses():
    """获取用户近期支出列表，供还款记录手动冲抵选择"""
    user_id = get_current_user_id()
    if not user_id:
        return jsonify({'ok': False, 'message': t('common.unauthorized', '未登录')}), 401
    db = get_db()
    rows = db.execute('''
        SELECT id, date, category, amount, note, source 
        FROM transactions 
        WHERE user_id = ? AND type = 'expense' 
        ORDER BY date DESC, created_at DESC, id DESC LIMIT 15
    ''', (user_id,)).fetchall()
    expenses = [
        {
            'id': r['id'],
            'date': r['date'],
            'category': r['category'],
            'amount': float(r['amount']),
            'note': r['note'] or '',
            'source': r['source']
        }
        for r in rows
    ]
    return jsonify({'ok': True, 'expenses': expenses})


@transactions_bp.route('/api/transactions/<int:tx_id>/offset', methods=['POST'], endpoint='api_offset_transaction')
def api_offset_transaction(tx_id):
    """手动将某笔收入/朋友还款记录冲抵指定的一笔历史支出"""
    user_id = get_current_user_id()
    if not user_id:
        return jsonify({'ok': False, 'message': t('common.unauthorized', '未登录')}), 401

    db = get_db()
    income_tx = db.execute('SELECT * FROM transactions WHERE id = ? AND user_id = ?', (tx_id, user_id)).fetchone()
    if not income_tx:
        return jsonify({'ok': False, 'message': t('transactions.offset_income_not_found', '未找到该笔还款/收入记录')}), 404
    if income_tx['type'] != 'income':
        return jsonify({'ok': False, 'message': t('transactions.offset_only_income', '只有收入记录可以冲抵支出')}), 400

    data = request.get_json(silent=True) or request.form
    target_expense_id = data.get('target_expense_id')
    if not target_expense_id:
        return jsonify({'ok': False, 'message': t('transactions.offset_select_target', '请选择要冲抵的目标支出')}), 400

    target_expense = db.execute('SELECT * FROM transactions WHERE id = ? AND user_id = ?', (target_expense_id, user_id)).fetchone()
    if not target_expense:
        return jsonify({'ok': False, 'message': t('transactions.offset_target_not_found', '未找到目标支出记录')}), 404
    if target_expense['type'] != 'expense':
        return jsonify({'ok': False, 'message': t('transactions.offset_target_must_be_expense', '目标记录必须是支出类型')}), 400

    offset_amt = float(income_tx['amount'])
    old_amt = float(target_expense['amount'])
    new_amt = max(0.0, round(old_amt - offset_amt, 2))

    tag = t('transactions.offset_tag', '[收到还款冲抵 {amount}]', amount=money_filter(offset_amt))
    old_note = (target_expense['note'] or '').strip()
    new_note = f"{old_note} {tag}".strip()

    # 1. 更新目标支出金额与备注
    db.execute('UPDATE transactions SET amount = ?, note = ? WHERE id = ?', (new_amt, new_note, target_expense_id))
    # 2. 删除当前已冲抵的还款记录，彻底避免 duplicate
    db.execute('DELETE FROM transactions WHERE id = ?', (tx_id,))
    db.commit()

    bump_data_version('transaction_offset', {
        'offset_expense_id': target_expense_id,
        'deleted_income_id': tx_id,
        'new_amount': new_amt,
        'user_id': user_id
    })

    offset_msg = t(
        'transactions.offset_success',
        '成功冲抵！已从【{category}】支出中扣除 {offset_amt}（现为 {new_amt}）',
        category=target_expense['category'],
        offset_amt=money_filter(offset_amt),
        new_amt=money_filter(new_amt)
    )
    return jsonify({
        'ok': True,
        'message': offset_msg,
        'target_id': target_expense_id,
        'new_amount': new_amt,
        'deleted_id': tx_id
    })


# ---------------------------------------------------------------------------
# 分类与预算管理
# ---------------------------------------------------------------------------

@transactions_bp.route('/categories', endpoint='categories_page')
def categories_page():
    user_id = get_current_user_id()
    db = get_db()
    income_main = db.execute("SELECT * FROM categories WHERE user_id = ? AND type='income' AND group_name='main' ORDER BY id", (user_id,)).fetchall()
    income_side = db.execute("SELECT * FROM categories WHERE user_id = ? AND type='income' AND group_name='side' ORDER BY id", (user_id,)).fetchall()
    expense = db.execute("SELECT * FROM categories WHERE user_id = ? AND type='expense' ORDER BY id", (user_id,)).fetchall()
    savings = db.execute("SELECT * FROM categories WHERE user_id = ? AND type='savings' ORDER BY id", (user_id,)).fetchall()
    budget_status = get_category_budget_status(db, user_id)
    budget_map = {b['category']: b for b in budget_status}
    rules_res = get_category_rules(user_id=user_id, db=db, limit=200)
    category_rules = rules_res.get('rules', [])
    budget_overview = get_budget_overview(user_id=user_id, db=db)
    all_categories = sorted(list(set(
        [c['name'] for c in expense] +
        [c['name'] for c in income_main] +
        [c['name'] for c in income_side] +
        [c['name'] for c in savings]
    )))
    return render_template(
        'categories.html', income_main=income_main, income_side=income_side, expense=expense, savings=savings,
        budget_map=budget_map, budget_overview=budget_overview, category_rules=category_rules, all_categories=all_categories
    )



@transactions_bp.route('/categories/add', methods=['POST'], endpoint='add_category')
def add_category():
    user_id = get_current_user_id()
    db = get_db()
    f = request.form
    type_ = f.get('type')
    group_name = f.get('group_name') or None
    if type_ != 'income':
        group_name = None
    name = (f.get('name') or '').strip()
    if not name:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.category_name_required', '分类名称不能为空')}), 400
        flash(t('transactions.category_name_required', '分类名称不能为空'), 'error')
        return redirect(url_for('categories_page'))
    color = (f.get('color') or '').strip()
    if color and not re.match(r'^#[0-9a-fA-F]{3,8}$', color):
        color = None
    try:
        db.execute('INSERT INTO categories (user_id, type, group_name, name, color) VALUES (?,?,?,?,?)', (user_id, type_, group_name, name, color))
        db.commit()
        if is_ajax_request():
            return jsonify({'ok': True, 'message': t('transactions.category_added', '分类已添加')})
        flash(t('transactions.category_added', '分类已添加'), 'success')
    except sqlite3.IntegrityError:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.category_exists', '该分类已存在')}), 400
        flash(t('transactions.category_exists', '该分类已存在'), 'error')
    return redirect(url_for('categories_page'))


@transactions_bp.route('/categories/<int:cat_id>/edit', methods=['POST'], endpoint='edit_category')
def edit_category(cat_id):
    user_id = get_current_user_id()
    db = get_db()
    f = request.form
    new_name = (f.get('name') or '').strip()
    new_color = (f.get('color') or '').strip()

    cat = db.execute('SELECT * FROM categories WHERE id = ? AND user_id = ?', (cat_id, user_id)).fetchone()
    if not cat:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.category_not_found', '分类不存在')}), 404
        flash(t('transactions.category_not_found', '分类不存在'), 'error')
        return redirect(url_for('categories_page'))

    old_name = cat['name']
    if not new_name:
        new_name = old_name

    if new_color and not re.match(r'^#[0-9a-fA-F]{3,8}$', new_color):
        new_color = None

    try:
        db.execute(
            'UPDATE categories SET name = ?, color = ? WHERE id = ? AND user_id = ?',
            (new_name, new_color, cat_id, user_id)
        )
        if new_name != old_name:
            db.execute('UPDATE transactions SET category = ? WHERE user_id = ? AND category = ?', (new_name, user_id, old_name))
            db.execute('UPDATE category_budgets SET category = ? WHERE user_id = ? AND category = ?', (new_name, user_id, old_name))
            db.execute('UPDATE recurring_rules SET category = ? WHERE user_id = ? AND category = ?', (new_name, user_id, old_name))

        db.commit()
        bump_data_version('category_edit', {'category': new_name, 'user_id': user_id})
        if is_ajax_request():
            return jsonify({'ok': True, 'message': t('transactions.category_updated', '分类已更新'), 'id': cat_id, 'name': new_name, 'color': new_color})
        flash(t('transactions.category_updated', '分类已更新'), 'success')
    except sqlite3.IntegrityError:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.category_name_exists', '已存在同名分类')}), 400
        flash(t('transactions.category_name_exists', '已存在同名分类'), 'error')
    except Exception as e:
        logger.error('Failed to edit category %s: %s', cat_id, e, exc_info=True)
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.category_update_failed', '更新分类失败')}), 500
        flash(t('transactions.category_update_failed', '更新分类失败'), 'error')
    return redirect(url_for('categories_page'))


@transactions_bp.route('/categories/<int:cat_id>/delete', methods=['POST'], endpoint='delete_category')
def delete_category(cat_id):
    user_id = get_current_user_id()
    db = get_db()
    cat = db.execute('SELECT name FROM categories WHERE id = ? AND user_id = ?', (cat_id, user_id)).fetchone()
    db.execute('DELETE FROM categories WHERE id = ? AND user_id = ?', (cat_id, user_id))
    if cat:
        db.execute('DELETE FROM category_budgets WHERE user_id = ? AND category = ?', (user_id, cat['name']))
    db.commit()
    if is_ajax_request():
        return jsonify({'ok': True, 'message': t('transactions.category_deleted', '分类已删除（历史记录中的旧数据不受影响）'), 'id': cat_id})
    flash(t('transactions.category_deleted', '分类已删除（历史记录中的旧数据不受影响）'), 'success')
    return redirect(url_for('categories_page'))


@transactions_bp.route('/categories/<int:cat_id>/budget', methods=['POST'], endpoint='set_category_budget')
def set_category_budget(cat_id):
    """设置或取消某个支出分类的月度预算上限"""
    user_id = get_current_user_id()
    db = get_db()
    cat = db.execute("SELECT name FROM categories WHERE id = ? AND user_id = ? AND type = 'expense'", (cat_id, user_id)).fetchone()
    if not cat:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.category_not_found', '分类不存在')}), 404
        flash(t('transactions.category_not_found', '分类不存在'), 'error')
        return redirect(url_for('categories_page'))

    raw_limit = (request.form.get('monthly_limit') or '').strip()
    now = datetime.now().isoformat()

    if not raw_limit:
        db.execute('DELETE FROM category_budgets WHERE user_id = ? AND category = ?', (user_id, cat['name']))
        db.commit()
        bump_data_version('budget', {'category': cat['name'], 'user_id': user_id})
        msg = t('transactions.budget_cancelled', '已取消「{category}」的月度预算', category=cat['name'])
    else:
        try:
            limit = float(raw_limit)
        except ValueError:
            limit = -1
        if limit <= 0:
            if is_ajax_request():
                return jsonify({'ok': False, 'message': t('transactions.budget_amount_positive', '预算金额必须是大于 0 的数字')}), 400
            flash(t('transactions.budget_amount_positive', '预算金额必须是大于 0 的数字'), 'error')
            return redirect(url_for('categories_page'))

        existing = db.execute('SELECT id FROM category_budgets WHERE user_id = ? AND category = ?', (user_id, cat['name'])).fetchone()
        if existing:
            db.execute('UPDATE category_budgets SET monthly_limit = ?, updated_at = ? WHERE id = ?', (limit, now, existing['id']))
        else:
            db.execute(
                'INSERT INTO category_budgets (user_id, category, monthly_limit, created_at, updated_at) VALUES (?,?,?,?,?)',
                (user_id, cat['name'], limit, now, now)
            )
        db.commit()
        from flask import g
        sym = getattr(g, 'current_currency_symbol', 'RM') or 'RM'
        msg = t('transactions.budget_set', '已设置「{category}」的月度预算为 {amount}', category=cat['name'], amount=f'{sym}{limit:.2f}')

    if is_ajax_request():
        return jsonify({'ok': True, 'message': msg})
    flash(msg, 'success')
    return redirect(url_for('categories_page'))


# ---------------------------------------------------------------------------
# 商户分类规则与纠正记忆 Web 端 API
# ---------------------------------------------------------------------------

@transactions_bp.route('/api/category-rules', methods=['GET'], endpoint='api_category_rules_list')
def api_category_rules_list():
    user_id = get_current_user_id()
    db = get_db()
    search = request.args.get('search')
    page = request.args.get('page', 1, type=int)
    limit = request.args.get('limit', 100, type=int)
    res = get_category_rules(user_id=user_id, db=db, search=search, page=page, limit=limit)
    return jsonify(res)


@transactions_bp.route('/api/category-rules', methods=['POST'], endpoint='api_category_rules_save')
def api_category_rules_save():
    user_id = get_current_user_id()
    db = get_db()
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


@transactions_bp.route('/api/category-rules/delete', methods=['POST'], endpoint='api_category_rules_delete')
def api_category_rules_delete():
    user_id = get_current_user_id()
    db = get_db()
    data = request.get_json(silent=True) or request.form
    merchant_pattern = (data.get('merchant_pattern') or data.get('pattern') or '').strip()
    res = delete_rule(user_id=user_id, merchant_pattern=merchant_pattern, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@transactions_bp.route('/api/category-rules/toggle', methods=['POST'], endpoint='api_category_rules_toggle')
def api_category_rules_toggle():
    user_id = get_current_user_id()
    db = get_db()
    data = request.get_json(silent=True) or request.form
    merchant_pattern = (data.get('merchant_pattern') or data.get('pattern') or '').strip()
    res = toggle_rule_status(user_id=user_id, merchant_pattern=merchant_pattern, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@transactions_bp.route('/api/category-rules/apply-history', methods=['POST'], endpoint='api_category_rules_apply_history')
def api_category_rules_apply_history():
    user_id = get_current_user_id()
    db = get_db()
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


@transactions_bp.route('/api/category-rules/apply-all', methods=['POST'], endpoint='api_category_rules_apply_all')
def api_category_rules_apply_all():
    user_id = get_current_user_id()
    db = get_db()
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
# 预算管理 Web 端 API (Budget Management API)
# ---------------------------------------------------------------------------

@transactions_bp.route('/api/budgets', methods=['GET'], endpoint='api_budgets_overview')
def api_budgets_overview():
    user_id = get_current_user_id()
    db = get_db()
    month = request.args.get('month')
    res = get_budget_overview(user_id=user_id, month=month, db=db)
    return jsonify(res)


@transactions_bp.route('/api/budgets/overall', methods=['POST'], endpoint='api_budgets_overall')
def api_budgets_overall():
    user_id = get_current_user_id()
    db = get_db()
    data = request.get_json(silent=True) or request.form
    try:
        limit = float(data.get('monthly_limit') or data.get('limit') or 0.0)
    except (ValueError, TypeError):
        limit = 0.0
    res = set_overall_budget(user_id=user_id, monthly_limit=limit, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@transactions_bp.route('/api/budgets/category', methods=['POST'], endpoint='api_budgets_category')
def api_budgets_category():
    user_id = get_current_user_id()
    db = get_db()
    data = request.get_json(silent=True) or request.form
    category = (data.get('category') or '').strip()
    try:
        limit = float(data.get('monthly_limit') or data.get('limit') or 0.0)
    except (ValueError, TypeError):
        limit = 0.0
    res = set_category_budget_svc(user_id=user_id, category=category, monthly_limit=limit, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code


@transactions_bp.route('/api/budgets/delete', methods=['POST'], endpoint='api_budgets_delete')
def api_budgets_delete():
    user_id = get_current_user_id()
    db = get_db()
    data = request.get_json(silent=True) or request.form
    category = (data.get('category') or '').strip()
    res = delete_category_budget(user_id=user_id, category=category, db=db)
    status_code = 200 if res.get('ok') else 400
    return jsonify(res), status_code



# ---------------------------------------------------------------------------
# 固定 / 重复收支
# ---------------------------------------------------------------------------

@transactions_bp.route('/recurring', endpoint='recurring_page')
def recurring_page():
    user_id = get_current_user_id()
    db = get_db()
    rules = db.execute('SELECT * FROM recurring_rules WHERE user_id = ? ORDER BY id DESC', (user_id,)).fetchall()
    income_categories = {
        'main': get_categories(db, 'income', 'main', user_id),
        'side': get_categories(db, 'income', 'side', user_id),
    }
    expense_categories = get_categories(db, 'expense', None, user_id)
    savings_categories = get_categories(db, 'savings', None, user_id)
    return render_template(
        'recurring.html', rules=rules,
        income_categories=income_categories,
        expense_categories=expense_categories,
        savings_categories=savings_categories,
        current_month=date.today().strftime('%Y-%m'),
    )


@transactions_bp.route('/recurring/add', methods=['POST'], endpoint='add_recurring')
def add_recurring():
    user_id = get_current_user_id()
    db = get_db()
    f = request.form
    tx_type = f.get('type')
    group_name = f.get('group_name') or None
    if tx_type != 'income':
        group_name = None
    try:
        day = int(f.get('day_of_month') or 1)
    except ValueError:
        day = 1
    day = max(1, min(day, 31))
    try:
        amount = float(f.get('amount') or 0)
    except ValueError:
        amount = 0

    if amount <= 0:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.amount_must_be_positive', '金额必须是大于 0 的数字')}), 400
        flash(t('transactions.amount_must_be_positive', '金额必须是大于 0 的数字'), 'error')
        return redirect(url_for('recurring_page'))

    db.execute(
        'INSERT INTO recurring_rules '
        '(user_id, type, group_name, category, amount, note, day_of_month, is_active, last_generated_month, created_at) '
        'VALUES (?,?,?,?,?,?,?,1,NULL,?)',
        (user_id, tx_type, group_name, f.get('category'), amount, f.get('note', ''), day, datetime.now().isoformat())
    )
    db.commit()
    bump_data_version('recurring_add', {'type': tx_type, 'amount': amount, 'day_of_month': day, 'category': f.get('category'), 'user_id': user_id})
    if is_ajax_request():
        return jsonify({'ok': True, 'message': t('transactions.recurring_added', '固定收支规则已添加')})
    flash(t('transactions.recurring_added', '固定收支规则已添加'), 'success')
    return redirect(url_for('recurring_page'))


@transactions_bp.route('/recurring/<int:rule_id>/delete', methods=['POST'], endpoint='delete_recurring')
def delete_recurring(rule_id):
    user_id = get_current_user_id()
    db = get_db()
    db.execute('DELETE FROM recurring_rules WHERE id = ? AND user_id = ?', (rule_id, user_id))
    db.commit()
    bump_data_version('recurring_delete', {'id': rule_id, 'user_id': user_id})
    if is_ajax_request():
        return jsonify({'ok': True, 'message': t('transactions.recurring_deleted', '规则已删除'), 'id': rule_id})
    flash(t('transactions.recurring_deleted', '规则已删除'), 'success')
    return redirect(url_for('recurring_page'))


@transactions_bp.route('/recurring/<int:rule_id>/toggle', methods=['POST'], endpoint='toggle_recurring')
def toggle_recurring(rule_id):
    user_id = get_current_user_id()
    db = get_db()
    row = db.execute('SELECT is_active FROM recurring_rules WHERE id = ? AND user_id = ?', (rule_id, user_id)).fetchone()
    if row:
        new_active = 0 if row['is_active'] else 1
        db.execute('UPDATE recurring_rules SET is_active = ? WHERE id = ? AND user_id = ?', (new_active, rule_id, user_id))
        db.commit()
        bump_data_version('recurring_toggle', {'id': rule_id, 'user_id': user_id})
        msg = t('transactions.recurring_disabled', '规则已停用') if row['is_active'] else t('transactions.recurring_enabled', '规则已启用')
        if is_ajax_request():
            return jsonify({'ok': True, 'message': msg, 'id': rule_id, 'is_active': new_active})
        flash(msg, 'success')
    else:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.recurring_rule_not_found', '未找到对应规则')}), 404
    return redirect(url_for('recurring_page'))


@transactions_bp.route('/recurring/generate', methods=['POST'], endpoint='manual_generate_recurring')
def manual_generate_recurring():
    user_id = get_current_user_id()
    count = generate_due_recurring(user_id)
    if count:
        bump_data_version('recurring_generate', {'count': count, 'user_id': user_id})
        msg = t('transactions.recurring_generated', '已生成 {count} 条本月固定收支记录', count=count)
    else:
        msg = t('transactions.recurring_already_generated', '本月固定收支已全部生成，无需重复生成')
    if is_ajax_request():
        return jsonify({'ok': True, 'message': msg, 'count': count})
    flash(msg, 'success')
    return redirect(url_for('recurring_page'))


# ---------------------------------------------------------------------------
# 批量导入 (CSV / Excel)
# ---------------------------------------------------------------------------

def read_import_file(path):
    if path.lower().endswith('.csv'):
        return pd.read_csv(path, dtype=str)
    return pd.read_excel(path, dtype=str)


@transactions_bp.route('/import', endpoint='import_page')
def import_page():
    return render_template('import.html')


@transactions_bp.route('/import/upload', methods=['POST'], endpoint='import_upload')
def import_upload():
    file = request.files.get('file')
    if not file or file.filename == '':
        flash(t('transactions.import_select_file', '请选择要导入的文件'), 'error')
        return redirect(url_for('import_page'))

    ext = os.path.splitext(file.filename)[1].lower()
    if ext not in ('.csv', '.xlsx', '.xls'):
        flash(t('transactions.import_unsupported_format', '仅支持 .csv / .xlsx / .xls 文件'), 'error')
        return redirect(url_for('import_page'))

    token = uuid.uuid4().hex
    saved_path = os.path.join(UPLOAD_DIR, token + ext)
    file.save(saved_path)

    try:
        df = read_import_file(saved_path)
    except Exception as e:
        os.remove(saved_path)
        flash(t('transactions.import_read_failed', '文件读取失败：{error}', error=str(e)), 'error')
        return redirect(url_for('import_page'))

    if df.empty:
        os.remove(saved_path)
        flash(t('transactions.import_empty_file', '文件中没有数据'), 'error')
        return redirect(url_for('import_page'))

    columns = df.columns.tolist()
    preview_rows = df.head(10).fillna('').values.tolist()

    db = get_db()
    user_id = get_current_user_id()
    expense_categories = get_categories(db, 'expense', None, user_id)
    income_categories_flat = get_categories(db, 'income', 'main', user_id) + get_categories(db, 'income', 'side', user_id)
    orig_filename = os.path.basename(file.filename or 'statement.csv')

    return render_template(
        'import_preview.html',
        token=token, ext=ext, orig_filename=orig_filename, columns=columns, preview_rows=preview_rows, row_count=len(df),
        expense_categories=expense_categories, income_categories_flat=income_categories_flat,
    )


@transactions_bp.route('/import/confirm', methods=['POST'], endpoint='import_confirm')
def import_confirm():
    f = request.form
    token = f.get('token') or ''
    ext = f.get('ext') or ''
    is_valid_token = bool(re.fullmatch(r'[0-9a-f]{32}', token))
    is_valid_ext = ext in ('.csv', '.xlsx', '.xls')
    saved_path = os.path.join(UPLOAD_DIR, token + ext) if is_valid_token and is_valid_ext else None

    if not saved_path or not os.path.exists(saved_path):
        flash(t('transactions.import_session_expired', '导入会话已过期，请重新上传文件'), 'error')
        return redirect(url_for('import_page'))

    try:
        df = read_import_file(saved_path)
    except Exception as e:
        flash(t('transactions.import_read_failed', '文件读取失败：{error}', error=str(e)), 'error')
        return redirect(url_for('import_page'))

    date_col = f.get('date_col')
    amount_col = f.get('amount_col')
    type_mode = f.get('type_mode')  # sign / fixed_expense / fixed_income / column
    type_col = f.get('type_col')
    category_col = f.get('category_col')
    note_col = f.get('note_col')
    default_category = (f.get('default_category') or '未分类').strip()
    default_group = f.get('default_group') or 'main'
    date_format = f.get('date_format') or None

    user_id = get_current_user_id()
    db = get_db()
    inserted = 0
    skipped = 0
    now = datetime.now().isoformat()
    touched_expense_cat_months = set()

    orig_filename = f.get('orig_filename') or 'statement.csv'
    batch_id = record_import_batch(
        user_id=user_id,
        filename=orig_filename,
        row_count=len(df),
        file_type=ext.lstrip('.'),
        db=db
    )

    for _, row in df.iterrows():
        try:
            raw_date = str(row[date_col]).strip()
            if date_format:
                dt = datetime.strptime(raw_date, date_format)
            else:
                dt = pd.to_datetime(raw_date)
            tx_date = dt.strftime('%Y-%m-%d')

            raw_amount = str(row[amount_col])
            cleaned = re.sub(r'[^\d.\-]', '', raw_amount)
            amount = float(cleaned)

            if type_mode == 'fixed_expense':
                tx_type = 'expense'
            elif type_mode == 'fixed_income':
                tx_type = 'income'
            elif type_mode == 'column' and type_col:
                raw_type = str(row[type_col]).strip()
                tx_type = 'income' if ('收入' in raw_type or raw_type.lower() == 'income') else 'expense'
            else:  # sign
                tx_type = 'income' if amount >= 0 else 'expense'

            amount = abs(amount)
            if amount == 0:
                skipped += 1
                continue

            group_name = default_group if tx_type == 'income' else None
            category = default_category
            if category_col:
                raw_cat = str(row[category_col]).strip()
                if raw_cat:
                    category = raw_cat
            note = str(row[note_col]).strip() if note_col else ''

            db.execute(
                'INSERT INTO transactions (user_id, date, type, group_name, category, amount, note, source, import_batch_id, created_at) '
                'VALUES (?,?,?,?,?,?,?,?,?,?)',
                (user_id, tx_date, tx_type, group_name, category, amount, note, 'import', batch_id, now)
            )
            inserted += 1
            if tx_type == 'expense':
                touched_expense_cat_months.add((category, tx_date[:7]))
        except Exception:
            skipped += 1
            continue

    db.commit()
    os.remove(saved_path)

    for cat, cat_month in touched_expense_cat_months:
        alert = check_and_record_budget_alerts(db, user_id, cat, cat_month)
        if alert:
            flash(alert['message'], 'warning' if alert['threshold'] < 100 else 'error')

    flash(t('transactions.import_completed', '导入完成：成功 {inserted} 条，跳过 {skipped} 条', inserted=inserted, skipped=skipped), 'success')
    return redirect(url_for('records'))


@transactions_bp.route('/api/merchants/suggestions', methods=['GET'], endpoint='api_merchant_suggestions')
def api_merchant_suggestions():
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401

    q = request.args.get('q', '').strip()
    tx_type = request.args.get('type')
    if tx_type not in ('expense', 'income'):
        tx_type = None
    try:
        limit = int(request.args.get('limit', 10))
    except (ValueError, TypeError):
        limit = 10

    db = get_db()
    suggestions = get_merchant_suggestions(user_id=user_id, query=q, tx_type=tx_type, limit=limit, db=db)
    return jsonify({
        'ok': True,
        'suggestions': suggestions
    })


# -----------------------------------------------------------------------------
# 撤销中心与回收站路由 (Undo Snapshots & Recycle Bin)
# -----------------------------------------------------------------------------

@transactions_bp.route('/records/undo/<int:snapshot_id>', methods=['POST'], endpoint='undo_operation')
def undo_operation(snapshot_id):
    """撤销操作：根据快照数据原子恢复记录状态"""
    user_id = get_current_user_id()
    db = get_db()
    snap = db.execute(
        "SELECT * FROM operation_snapshots WHERE id = ? AND user_id = ?",
        (snapshot_id, str(user_id))
    ).fetchone()
    if not snap:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.snapshot_not_found', '未找到该操作快照')}), 404
        flash(t('transactions.snapshot_not_found', '未找到该操作快照'), 'error')
        return redirect(url_for('records'))

    if snap['is_reverted']:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.snapshot_already_reverted', '该操作已经撤销过，无需重复撤销')}), 400
        flash(t('transactions.snapshot_already_reverted', '该操作已经撤销过，无需重复撤销'), 'warning')
        return redirect(url_for('records'))

    try:
        items = json.loads(snap['snapshot_data'])
    except Exception as e:
        logger.error("Failed to parse snapshot data: %s", e)
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.snapshot_corrupted', '快照数据损坏，无法撤销')}), 500
        flash(t('transactions.snapshot_corrupted', '快照数据损坏，无法撤销'), 'error')
        return redirect(url_for('records'))

    op_type = snap['operation_type']
    if op_type in ('single_delete', 'batch_delete'):
        for item in items:
            db.execute(
                "UPDATE transactions SET deleted_at = ? WHERE id = ? AND user_id = ?",
                (item.get('deleted_at'), item['id'], str(user_id))
            )
    elif op_type == 'batch_edit':
        for item in items:
            db.execute(
                "UPDATE transactions SET type = ?, group_name = ?, category = ? WHERE id = ? AND user_id = ?",
                (item.get('type'), item.get('group_name'), item.get('category'), item['id'], str(user_id))
            )

    db.execute("UPDATE operation_snapshots SET is_reverted = 1 WHERE id = ?", (snapshot_id,))
    db.commit()
    bump_data_version('undo', {'snapshot_id': snapshot_id, 'operation_type': op_type}, user_id=user_id, db=db)

    msg = t('transactions.undo_success', '已成功撤销该操作')
    if is_ajax_request():
        return jsonify({'ok': True, 'message': msg, 'reverted_count': len(items)})
    flash(msg, 'success')
    return redirect(url_for('records'))


@transactions_bp.route('/recycle-bin', methods=['GET'], endpoint='recycle_bin_page')
def recycle_bin_page():
    """回收站主页：查看已删除的交易记录"""
    user_id = get_current_user_id()
    db = get_db()
    search = request.args.get('search', '').strip()
    page = request.args.get('page', 1, type=int)
    if page < 1:
        page = 1
    page_size = 25

    where_clauses = ['t.user_id = ?', 't.deleted_at IS NOT NULL']
    params = [str(user_id)]
    if search:
        term = f"%{search}%"
        where_clauses.append('(t.note LIKE ? OR t.category LIKE ? OR t.tags LIKE ?)')
        params.extend([term, term, term])

    where_sql = ' AND '.join(where_clauses)
    count_row = db.execute(f"SELECT COUNT(*) as cnt FROM transactions t WHERE {where_sql}", params).fetchone()
    total_count = count_row['cnt'] if count_row else 0

    offset = (page - 1) * page_size
    rows = db.execute(f'''
        SELECT t.*, a.name as account_name
        FROM transactions t
        LEFT JOIN accounts a ON t.account_id = a.id
        WHERE {where_sql}
        ORDER BY t.deleted_at DESC, t.id DESC
        LIMIT ? OFFSET ?
    ''', params + [page_size, offset]).fetchall()

    has_more = (offset + len(rows)) < total_count

    return render_template(
        'recycle_bin.html',
        rows=rows,
        total_count=total_count,
        search=search,
        page=page,
        has_more=has_more
    )


@transactions_bp.route('/recycle-bin/<int:tx_id>/restore', methods=['POST'], endpoint='restore_record')
def restore_record(tx_id):
    """恢复回收站中的单条记录"""
    user_id = get_current_user_id()
    db = get_db()
    row = db.execute('SELECT id FROM transactions WHERE id = ? AND user_id = ? AND deleted_at IS NOT NULL', (tx_id, str(user_id))).fetchone()
    if not row:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('recycle_bin.record_not_found', '记录未找到或未在回收站中')}), 404
        flash(t('recycle_bin.record_not_found', '记录未找到或未在回收站中'), 'error')
        return redirect(url_for('transactions.recycle_bin_page'))

    db.execute('UPDATE transactions SET deleted_at = NULL WHERE id = ? AND user_id = ?', (tx_id, str(user_id)))
    db.commit()
    bump_data_version('restore', {'id': tx_id}, user_id=user_id, db=db)

    msg = t('recycle_bin.restored_success', '已成功恢复 {count} 条记录', count=1)
    if is_ajax_request():
        return jsonify({'ok': True, 'message': msg, 'id': tx_id})
    flash(msg, 'success')
    return redirect(url_for('transactions.recycle_bin_page'))


@transactions_bp.route('/recycle-bin/batch-restore', methods=['POST'], endpoint='batch_restore_records')
def batch_restore_records():
    """批量恢复选中的回收站记录"""
    user_id = get_current_user_id()
    db = get_db()
    ids = request.form.getlist('ids')
    if not ids and request.is_json:
        ids = request.json.get('ids', [])

    valid_ids = []
    for i in ids:
        try:
            valid_ids.append(int(i))
        except (ValueError, TypeError):
            pass

    if not valid_ids:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('transactions.no_records_selected', '未选中任何记录')}), 400
        flash(t('transactions.no_records_selected', '未选中任何记录'), 'error')
        return redirect(url_for('transactions.recycle_bin_page'))

    placeholders = ','.join('?' * len(valid_ids))
    cur = db.execute(
        f'UPDATE transactions SET deleted_at = NULL WHERE user_id = ? AND id IN ({placeholders}) AND deleted_at IS NOT NULL',
        [str(user_id)] + valid_ids
    )
    restored_count = cur.rowcount
    db.commit()
    bump_data_version('restore', {'count': restored_count}, user_id=user_id, db=db)

    msg = t('recycle_bin.restored_success', '已成功恢复 {count} 条记录', count=restored_count)
    if is_ajax_request():
        return jsonify({'ok': True, 'message': msg, 'restored_count': restored_count})
    flash(msg, 'success')
    return redirect(url_for('transactions.recycle_bin_page'))


@transactions_bp.route('/recycle-bin/<int:tx_id>/permanent-delete', methods=['POST'], endpoint='permanent_delete_record')
def permanent_delete_record(tx_id):
    """彻底销毁单条记录"""
    user_id = get_current_user_id()
    db = get_db()
    cur = db.execute('DELETE FROM transactions WHERE id = ? AND user_id = ? AND deleted_at IS NOT NULL', (tx_id, str(user_id)))
    cnt = cur.rowcount
    db.commit()
    bump_data_version('permanent_delete', {'id': tx_id}, user_id=user_id, db=db)

    if cnt == 0:
        if is_ajax_request():
            return jsonify({'ok': False, 'message': t('recycle_bin.record_not_found', '记录未找到')}), 404
        flash(t('recycle_bin.record_not_found', '记录未找到'), 'error')
        return redirect(url_for('transactions.recycle_bin_page'))

    msg = t('recycle_bin.permanent_deleted', '记录已彻底销毁')
    if is_ajax_request():
        return jsonify({'ok': True, 'message': msg, 'id': tx_id})
    flash(msg, 'success')
    return redirect(url_for('transactions.recycle_bin_page'))


@transactions_bp.route('/recycle-bin/empty', methods=['POST'], endpoint='empty_recycle_bin')
def empty_recycle_bin():
    """清空回收站中属于当前用户的所有已删除记录"""
    user_id = get_current_user_id()
    db = get_db()
    cur = db.execute('DELETE FROM transactions WHERE user_id = ? AND deleted_at IS NOT NULL', (str(user_id),))
    cnt = cur.rowcount
    db.commit()
    bump_data_version('empty_recycle_bin', {'deleted_count': cnt}, user_id=user_id, db=db)

    msg = t('recycle_bin.empty_success', '回收站已清空')
    if is_ajax_request():
        return jsonify({'ok': True, 'message': msg, 'deleted_count': cnt})
    flash(msg, 'success')
    return redirect(url_for('transactions.recycle_bin_page'))


@transactions_bp.route('/api/recycle-bin', methods=['GET'], endpoint='api_recycle_bin')
def api_recycle_bin():
    """API 获取回收站数据及统计"""
    user_id = get_current_user_id()
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    db = get_db()
    page = request.args.get('page', 1, type=int)
    limit = request.args.get('limit', 50, type=int)
    search = request.args.get('search', '').strip() or None
    from services.native_api_service import get_native_recycle_bin
    res = get_native_recycle_bin(user_id=user_id, page=page, limit=limit, search=search, db=db)
    return jsonify(res)


@transactions_bp.route('/api/records/<int:tx_id>/source-details', methods=['GET'], endpoint='api_record_source_details')
def api_record_source_details(tx_id: int):
    """返回单笔交易详尽来源溯源证据元数据"""
    user_id = get_current_user_id()
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    db = get_db()
    details = get_transaction_source_details(user_id=user_id, tx_id=tx_id, db=db)
    if not details:
        return jsonify({'ok': False, 'message': '未找到对应的交易记录或来源详情'}), 404
    return jsonify({'ok': True, 'details': details})


