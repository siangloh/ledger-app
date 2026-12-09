from calendar import monthrange
from datetime import date
from flask import Blueprint, request, jsonify, render_template, session

from core.db import get_db, get_current_user_id
from core.extensions import csrf
from core.utils import shift_month
from core.i18n import t, get_current_locale
from blueprints.auto_track import _resolve_native_user
from services.poster_service import get_monthly_poster_data, build_yearly_report
from services.savings_service import (
    is_tx_from_savings,
    list_savings_goals,
    create_savings_goal,
    update_savings_goal,
    delete_savings_goal,
    adjust_savings_goal_with_transaction,
    sync_savings_goals,
    get_fixed_savings_balances,
)
from services.cashflow_analysis_service import (
    get_monthly_cashflow_summary, update_bill_payment, update_bill, confirm_scheduled_transaction,
)
from services.trip_service import (
    list_trips,
    create_trip,
    update_trip,
    delete_trip,
    set_active_trip,
    get_trip_summary,
)

analytics_bp = Blueprint('analytics', __name__)


@analytics_bp.route('/analytics/cashflow')
def cashflow_page():
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    month = request.args.get('month') or date.today().strftime('%Y-%m')
    try:
        report = get_monthly_cashflow_summary(user_id, month, get_db(), request.args.get('currency'))
    except ValueError as error:
        return jsonify({'ok': False, 'message': str(error)}), 400
    return render_template('cashflow_analysis.html', report=report)


@analytics_bp.route('/api/analytics/cashflow', methods=['GET', 'POST'])
def cashflow_api():
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    db = get_db()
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


def get_category_insights_data(db, time_range='all', start_date=None, end_date=None, user_id=None):
    if not user_id:
        user_id = get_current_user_id()
    today = date.today()
    current_month = today.strftime('%Y-%m')
    prev_month = shift_month(current_month, -1)

    month_keys = []
    if time_range == '12m':
        start_month = shift_month(current_month, -11)
        start_date = f'{start_month}-01'
        last_day = monthrange(today.year, today.month)[1]
        end_date = f'{current_month}-{last_day:02d}'
        cur = start_month
        while cur <= current_month:
            month_keys.append(cur)
            cur = shift_month(cur, 1)
    elif time_range == 'ytd':
        start_date = f'{today.year}-01-01'
        last_day = monthrange(today.year, today.month)[1]
        end_date = f'{current_month}-{last_day:02d}'
        cur = f'{today.year}-01'
        while cur <= current_month:
            month_keys.append(cur)
            cur = shift_month(cur, 1)

    query = "SELECT date, category, amount FROM transactions WHERE user_id = ? AND type='expense' AND deleted_at IS NULL"
    params = [user_id]
    if start_date:
        query += " AND date >= ?"
        params.append(start_date)
    if end_date:
        query += " AND date <= ?"
        params.append(end_date)
    query += " ORDER BY date ASC"

    rows = db.execute(query, params).fetchall()

    if time_range in ('all', 'custom'):
        if rows:
            min_m = rows[0]['date'][:7]
            max_m = rows[-1]['date'][:7]
            if start_date and start_date[:7] < min_m:
                min_m = start_date[:7]
            if end_date and end_date[:7] > max_m:
                max_m = end_date[:7]
            cur = min_m
            while cur <= max_m:
                month_keys.append(cur)
                cur = shift_month(cur, 1)
        elif start_date and end_date and start_date[:7] <= end_date[:7]:
            cur = start_date[:7]
            while cur <= end_date[:7]:
                month_keys.append(cur)
                cur = shift_month(cur, 1)

    month_keys.sort()
    num_months = max(len(month_keys), 1)

    # 统计当月与上月的绝对支出
    cur_month_rows = db.execute(
        "SELECT category, SUM(amount) as total FROM transactions WHERE user_id = ? AND type='expense' AND date LIKE ? AND deleted_at IS NULL GROUP BY category",
        (user_id, f"{current_month}%")
    ).fetchall()
    cur_month_map = {r['category'] or '其他': float(r['total'] or 0) for r in cur_month_rows}

    prev_month_rows = db.execute(
        "SELECT category, SUM(amount) as total FROM transactions WHERE user_id = ? AND type='expense' AND date LIKE ? AND deleted_at IS NULL GROUP BY category",
        (user_id, f"{prev_month}%")
    ).fetchall()
    prev_month_map = {r['category'] or '其他': float(r['total'] or 0) for r in prev_month_rows}

    # 统计分类汇总及月度分布
    cat_stats = {}
    for r in rows:
        cat = r['category'] or '其他'
        amt = float(r['amount'] or 0)
        m = r['date'][:7]
        if cat not in cat_stats:
            cat_stats[cat] = {'total': 0.0, 'monthly': {mk: 0.0 for mk in month_keys}}
        cat_stats[cat]['total'] += amt
        if m in cat_stats[cat]['monthly']:
            cat_stats[cat]['monthly'][m] += amt
        else:
            cat_stats[cat]['monthly'][m] = amt

    cat_rows = db.execute("SELECT name, color FROM categories WHERE user_id = ?", (user_id,)).fetchall()
    cat_colors = {r['name']: r['color'] for r in cat_rows if r['color']}

    categories_list = []
    for cat, info in cat_stats.items():
        total_amt = round(info['total'], 2)
        avg_monthly = round(total_amt / num_months, 2)
        cur_amt = round(cur_month_map.get(cat, 0.0), 2)
        prev_amt = round(prev_month_map.get(cat, 0.0), 2)

        if prev_amt > 0:
            diff = cur_amt - prev_amt
            pct = round((diff / prev_amt) * 100, 1)
            if pct > 0:
                trend_dir = 'up'
                trend_text = f"+{pct}%"
            elif pct < 0:
                trend_dir = 'down'
                trend_text = f"{pct}%"
            else:
                trend_dir = 'flat'
                trend_text = t('insights.trend_flat', '持平 0%')
        else:
            if cur_amt > 0:
                trend_dir = 'up'
                trend_text = t('insights.trend_new', '本月新增')
            else:
                trend_dir = 'flat'
                trend_text = "—"

        sorted_months = sorted(info['monthly'].keys())
        monthly_values = [round(info['monthly'][mk], 2) for mk in sorted_months]

        categories_list.append({
            'category': cat,
            'color': cat_colors.get(cat, '#fb7185'),
            'total_amt': total_amt,
            'this_month': cur_amt,
            'last_month': prev_amt,
            'avg_monthly': avg_monthly,
            'trend_dir': trend_dir,
            'trend_text': trend_text,
            'months': sorted_months,
            'monthly_values': monthly_values,
        })

    categories_list.sort(key=lambda x: (x['this_month'], x['total_amt']), reverse=True)

    return {
        'ok': True,
        'range': time_range,
        'start_date': start_date,
        'end_date': end_date,
        'current_month': current_month,
        'prev_month': prev_month,
        'num_months': num_months,
        'categories': categories_list,
        'total_categories': len(categories_list),
        'total_expense': round(sum(c['total_amt'] for c in categories_list), 2)
    }


@analytics_bp.route('/api/category-insights', endpoint='api_category_insights')
def api_category_insights():
    user_id = get_current_user_id()
    db = get_db()
    time_range = request.args.get('range', 'all')
    start_date = (request.args.get('start') or '').strip() or None
    end_date = (request.args.get('end') or '').strip() or None
    data = get_category_insights_data(db, time_range, start_date, end_date, user_id=user_id)
    return jsonify(data)


@analytics_bp.route('/categories/insights', endpoint='category_insights_page')
def category_insights_page():
    user_id = get_current_user_id()
    db = get_db()
    time_range = request.args.get('range', 'all')
    start_date = (request.args.get('start') or '').strip() or None
    end_date = (request.args.get('end') or '').strip() or None
    insights_data = get_category_insights_data(db, time_range, start_date, end_date, user_id=user_id)
    return render_template(
        'category_insights.html',
        insights=insights_data,
        today=date.today().isoformat()
    )


@analytics_bp.route('/api/dashboard-charts', endpoint='api_dashboard_charts')
def api_dashboard_charts():
    user_id = get_current_user_id()
    month = (request.args.get('month') or '').strip()
    if not month or len(month.split('-')) != 2:
        month = date.today().strftime('%Y-%m')
    try:
        year, mon = map(int, month.split('-'))
        last_day = monthrange(year, mon)[1]
    except Exception:
        today = date.today()
        year, mon = today.year, today.month
        month = today.strftime('%Y-%m')
        last_day = monthrange(year, mon)[1]

    db = get_db()
    start = f'{month}-01'
    end = f'{month}-{last_day:02d}'

    rows = db.execute(
        'SELECT type, group_name, category, amount FROM transactions WHERE user_id = ? AND date BETWEEN ? AND ? AND deleted_at IS NULL',
        (user_id, start, end)
    ).fetchall()

    income_group = {'main': 0.0, 'side': 0.0}
    expense_by_category = {}
    for r in rows:
        if r['type'] == 'income':
            gname = r['group_name'] or 'main'
            income_group[gname] = income_group.get(gname, 0.0) + r['amount']
        elif r['type'] == 'expense':
            c = r['category'] or '其他'
            expense_by_category[c] = expense_by_category.get(c, 0.0) + r['amount']

    sorted_expenses = sorted(expense_by_category.items(), key=lambda x: x[1], reverse=True)

    return jsonify({
        'ok': True,
        'month': month,
        'income': {
            'labels': [t('dashboard.main_income', '主业收入'), t('dashboard.side_income', '副业收入')],
            'values': [round(income_group.get('main', 0.0), 2), round(income_group.get('side', 0.0), 2)]
        },
        'expense': {
            'labels': [k for k, _ in sorted_expenses],
            'values': [round(v, 2) for _, v in sorted_expenses]
        }
    })


@analytics_bp.route('/api/overview', endpoint='api_overview')
def api_overview():
    user_id = get_current_user_id()
    db = get_db()
    time_range = request.args.get('range', 'all')
    today = date.today()
    current_month = today.strftime('%Y-%m')

    start_date = None
    end_date = None
    month_keys = []

    if time_range == '12m':
        start_month = shift_month(current_month, -11)
        start_date = f'{start_month}-01'
        last_day = monthrange(today.year, today.month)[1]
        end_date = f'{current_month}-{last_day:02d}'
        cur = start_month
        while cur <= current_month:
            month_keys.append(cur)
            cur = shift_month(cur, 1)
    elif time_range == 'ytd':
        start_date = f'{today.year}-01-01'
        last_day = monthrange(today.year, today.month)[1]
        end_date = f'{current_month}-{last_day:02d}'
        cur = f'{today.year}-01'
        while cur <= current_month:
            month_keys.append(cur)
            cur = shift_month(cur, 1)
    elif time_range == 'custom':
        start_date = (request.args.get('start') or '').strip() or None
        end_date = (request.args.get('end') or '').strip() or None
    # 'all': start_date and end_date stay None

    query = "SELECT date, type, group_name, category, amount, COALESCE(from_savings, 0) as from_savings, COALESCE(tags, '') as tags FROM transactions WHERE user_id = ? AND deleted_at IS NULL"
    params = [user_id]
    if start_date:
        query += ' AND date >= ?'
        params.append(start_date)
    if end_date:
        query += ' AND date <= ?'
        params.append(end_date)
    query += ' ORDER BY date ASC'

    rows = db.execute(query, params).fetchall()

    # 如果是 all 或 custom，动态根据记录或参数生成连续月份
    if time_range in ('all', 'custom'):
        if rows:
            min_m = rows[0]['date'][:7]
            max_m = rows[-1]['date'][:7]
            if start_date and start_date[:7] < min_m:
                min_m = start_date[:7]
            if end_date and end_date[:7] > max_m:
                max_m = end_date[:7]
            cur = min_m
            while cur <= max_m:
                month_keys.append(cur)
                cur = shift_month(cur, 1)
        elif start_date and end_date and start_date[:7] <= end_date[:7]:
            cur = start_date[:7]
            while cur <= end_date[:7]:
                month_keys.append(cur)
                cur = shift_month(cur, 1)

    total_income = 0.0
    total_expense = 0.0
    regular_expense = 0.0
    savings_expense = 0.0
    total_savings = 0.0
    monthly_stats = {m: {'income': 0.0, 'expense': 0.0, 'regular_expense': 0.0, 'savings_expense': 0.0, 'savings': 0.0} for m in month_keys}
    expense_cats = {}
    savings_cats = {}
    income_group = {'main': 0.0, 'side': 0.0}

    for r in rows:
        amt = float(r['amount'] or 0)
        m = r['date'][:7]
        t = r['type']
        if m not in monthly_stats:
            monthly_stats[m] = {'income': 0.0, 'expense': 0.0, 'regular_expense': 0.0, 'savings_expense': 0.0, 'savings': 0.0}
            if m not in month_keys:
                month_keys.append(m)

        if t == 'income':
            total_income += amt
            monthly_stats[m]['income'] += amt
            gname = r['group_name'] or 'main'
            income_group[gname] = income_group.get(gname, 0.0) + amt
        elif t == 'expense':
            total_expense += amt
            monthly_stats[m]['expense'] += amt
            is_from_savings = is_tx_from_savings(t, r['tags'], r['from_savings'])
            if is_from_savings:
                savings_expense += amt
                monthly_stats[m]['savings_expense'] += amt
                total_savings -= amt
                monthly_stats[m]['savings'] = monthly_stats[m].get('savings', 0.0) - amt
            else:
                regular_expense += amt
                monthly_stats[m]['regular_expense'] += amt
            cat = r['category'] or '其他'
            expense_cats[cat] = expense_cats.get(cat, 0.0) + amt
        elif t == 'savings':
            total_savings += amt
            monthly_stats[m]['savings'] = monthly_stats[m].get('savings', 0.0) + amt
            cat = r['category'] or '储蓄'
            savings_cats[cat] = savings_cats.get(cat, 0.0) + amt

    month_keys.sort()
    monthly_trend = []
    for m in month_keys:
        inc = round(monthly_stats[m]['income'], 2)
        exp = round(monthly_stats[m]['expense'], 2)
        reg_exp = round(monthly_stats[m]['regular_expense'], 2)
        sav = round(monthly_stats[m].get('savings', 0.0), 2)
        monthly_trend.append({
            'month': m,
            'income': inc,
            'expense': exp,
            'regular_expense': reg_exp,
            'savings_expense': round(monthly_stats[m]['savings_expense'], 2),
            'savings': sav,
            'balance': round(inc - exp - sav, 2)
        })

    # 月均计算：有月份跨度按跨度算，否则按实际有记录的月份数，至少为 1
    num_months = max(len(month_keys), 1)
    avg_income = total_income / num_months
    avg_expense = total_expense / num_months
    avg_savings = total_savings / num_months
    net_savings = total_income - total_expense - total_savings

    # 支出分类按金额降序排序
    sorted_exp = sorted(expense_cats.items(), key=lambda x: x[1], reverse=True)
    exp_labels = [k for k, v in sorted_exp]
    exp_values = [round(v, 2) for k, v in sorted_exp]

    side_income = income_group.get('side', 0.0)
    side_ratio = round((side_income / total_income * 100), 1) if total_income > 0 else 0.0

    return jsonify({
        'ok': True,
        'has_data': len(rows) > 0,
        'range': time_range,
        'start_date': start_date,
        'end_date': end_date,
        'num_months': num_months,
        'metrics': {
            'total_income': round(total_income, 2),
            'total_expense': round(total_expense, 2),
            'total_savings': round(total_savings, 2),
            'net_savings': round(net_savings, 2),
            'avg_income': round(avg_income, 2),
            'avg_expense': round(avg_expense, 2),
            'avg_savings': round(avg_savings, 2),
        },
        'trend': monthly_trend,
        'expense_categories': {
            'labels': exp_labels,
            'values': exp_values
        },
        'savings_categories': {
            'labels': list(savings_cats.keys()),
            'values': [round(v, 2) for v in savings_cats.values()]
        },
        'income_group': {
            'main': round(income_group.get('main', 0.0), 2),
            'side': round(side_income, 2),
            'side_ratio': side_ratio
        }
    })


@analytics_bp.route('/api/reports/monthly_poster', methods=['GET'], endpoint='api_monthly_poster')
def api_monthly_poster():
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401

    month_str = request.args.get('month', '').strip()
    raw_lang = request.args.get('lang', '').strip()
    lang = raw_lang if raw_lang in ('zh', 'zh_TW', 'en', 'ms') else get_current_locale()
    db = get_db()
    data = get_monthly_poster_data(user_id=user_id, month_str=month_str, lang=lang, db=db)
    return jsonify(data)


# ---------------------------------------------------------------------------
# Savings Goals REST API (储蓄目标罐)
# ---------------------------------------------------------------------------

@analytics_bp.route('/api/savings-goals', methods=['GET'], endpoint='api_savings_goals_list')
def api_savings_goals_list():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        msg, code = err
        return jsonify({'ok': False, 'message': msg}), code
    goals = list_savings_goals(user_id=user_id, db=db)
    fixed_savings = get_fixed_savings_balances(user_id=user_id, db=db)
    total_saved = round(sum(g['current_amount'] for g in goals), 2)
    total_target = round(sum(g['target_amount'] for g in goals), 2)
    return jsonify({
        'ok': True,
        'goals': goals,
        'fixed_savings': fixed_savings,
        'total_saved': total_saved,
        'total_target': total_target,
    })


@analytics_bp.route('/api/savings-goals/sync', methods=['POST'], endpoint='api_savings_goals_sync')
@csrf.exempt
def api_savings_goals_sync():
    db = get_db()
    user_id, err = _resolve_native_user(db)
    if err:
        msg, code = err
        return jsonify({'ok': False, 'message': msg}), code

    payload = request.get_json(silent=True)
    if payload is None:
        incoming_goals = []
    elif isinstance(payload, dict):
        incoming_goals = payload.get('goals', [])
    elif isinstance(payload, list):
        incoming_goals = payload
    else:
        return jsonify({'ok': False, 'message': '请求数据格式无效'}), 400

    try:
        goals = sync_savings_goals(user_id=user_id, incoming_goals=incoming_goals, db=db)
        total_saved = round(sum(g['current_amount'] for g in goals), 2)
        total_target = round(sum(g['target_amount'] for g in goals), 2)
        return jsonify({
            'ok': True,
            'goals': goals,
            'total_saved': total_saved,
            'total_target': total_target,
        })
    except ValueError as exc:
        return jsonify({'ok': False, 'message': str(exc)}), 400


@analytics_bp.route('/api/savings-goals', methods=['POST'], endpoint='api_savings_goals_create')
def api_savings_goals_create():
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    payload = request.get_json(silent=True) or {}
    if not isinstance(payload, dict):
        return jsonify({'ok': False, 'message': '请求数据格式无效'}), 400
    db = get_db()
    try:
        goal = create_savings_goal(
            user_id=user_id,
            name=payload.get('name', ''),
            target_amount=payload.get('target_amount'),
            current_amount=payload.get('current_amount', 0.0),
            emoji=payload.get('emoji', '🎯'),
            deadline=payload.get('deadline', ''),
            db=db,
        )
        return jsonify({'ok': True, 'goal': goal}), 201
    except ValueError as err:
        return jsonify({'ok': False, 'message': str(err)}), 400


@analytics_bp.route('/api/savings-goals/<int:goal_id>', methods=['PUT'], endpoint='api_savings_goals_update')
def api_savings_goals_update(goal_id: int):
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    payload = request.get_json(silent=True) or {}
    if not isinstance(payload, dict):
        return jsonify({'ok': False, 'message': '请求数据格式无效'}), 400
    db = get_db()
    try:
        goal = update_savings_goal(
            user_id=user_id,
            goal_id=goal_id,
            name=payload.get('name') if 'name' in payload else None,
            target_amount=payload.get('target_amount') if 'target_amount' in payload else None,
            current_amount=payload.get('current_amount') if 'current_amount' in payload else None,
            emoji=payload.get('emoji') if 'emoji' in payload else None,
            deadline=payload.get('deadline') if 'deadline' in payload else None,
            db=db,
        )
        if goal is None:
            return jsonify({'ok': False, 'message': '未找到该储蓄目标'}), 404
        return jsonify({'ok': True, 'goal': goal})
    except ValueError as err:
        return jsonify({'ok': False, 'message': str(err)}), 400


@analytics_bp.route('/api/savings-goals/<int:goal_id>', methods=['DELETE'], endpoint='api_savings_goals_delete')
def api_savings_goals_delete(goal_id: int):
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    db = get_db()
    deleted = delete_savings_goal(user_id=user_id, goal_id=goal_id, db=db)
    if not deleted:
        return jsonify({'ok': False, 'message': '未找到该储蓄目标'}), 404
    return jsonify({'ok': True})


@analytics_bp.route('/api/savings-goals/<int:goal_id>/adjust', methods=['POST'], endpoint='api_savings_goals_adjust')
def api_savings_goals_adjust(goal_id: int):
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    payload = request.get_json(silent=True) or {}
    if not isinstance(payload, dict):
        return jsonify({'ok': False, 'message': '请求数据格式无效'}), 400
    if 'delta' not in payload:
        return jsonify({'ok': False, 'message': '请提供存入或支取金额'}), 400

    record_tx = payload.get('record_tx') in (True, 1, '1', 'true', 'True')
    account_id = payload.get('account_id')
    try:
        account_id = int(account_id) if account_id else None
    except (ValueError, TypeError):
        account_id = None

    db = get_db()
    try:
        res = adjust_savings_goal_with_transaction(
            user_id=user_id,
            goal_id=goal_id,
            delta=payload.get('delta'),
            record_tx=record_tx,
            tx_date=payload.get('date'),
            note=payload.get('note'),
            account_id=account_id,
            db=db,
        )
        if res is None:
            return jsonify({'ok': False, 'message': '未找到该储蓄目标'}), 404
        return jsonify({
            'ok': True,
            'goal': res['goal'],
            'transaction_id': res['transaction_id'],
        })
    except ValueError as err:
        return jsonify({'ok': False, 'message': str(err)}), 400


# ---------------------------------------------------------------------------
# Monthly & Yearly Financial Report + Printable View
# ---------------------------------------------------------------------------

def _build_report_payload(user_id: int, mode: str, period: str, lang: str, db):
    norm_mode = (mode or 'month').strip().lower()
    if norm_mode not in ('month', 'year'):
        norm_mode = 'month'
    clean_period = (period or '').strip()
    if norm_mode == 'year':
        year_arg = clean_period[:4] if len(clean_period) >= 4 else str(date.today().year)
        return build_yearly_report(user_id=user_id, year=year_arg, db=db, lang=lang)
    month_arg = clean_period if len(clean_period) >= 7 else date.today().strftime('%Y-%m')
    data = get_monthly_poster_data(user_id=user_id, month_str=month_arg, lang=lang, db=db)
    if data.get('ok'):
        data['mode'] = 'month'
        data['period'] = data.get('month', month_arg)
        data['display_title'] = data.get('month_display_title', month_arg)
    return data


@analytics_bp.route('/api/report', methods=['GET'], endpoint='api_financial_report')
def api_financial_report():
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    mode = request.args.get('mode', 'month')
    period = request.args.get('period', '')
    raw_lang = (request.args.get('lang') or '').strip()
    lang = raw_lang if raw_lang in ('zh', 'zh_TW', 'en', 'ms') else get_current_locale()
    db = get_db()
    data = _build_report_payload(user_id=user_id, mode=mode, period=period, lang=lang, db=db)
    status_code = 200 if data.get('ok') else 400
    return jsonify(data), status_code


@analytics_bp.route('/report', methods=['GET'], endpoint='financial_report_page')
def financial_report_page():
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    mode = (request.args.get('mode') or 'month').strip().lower()
    if mode not in ('month', 'year'):
        mode = 'month'
    today = date.today()
    period = (request.args.get('period') or '').strip()
    if not period:
        period = str(today.year) if mode == 'year' else today.strftime('%Y-%m')
    raw_lang = (request.args.get('lang') or '').strip()
    lang = raw_lang if raw_lang in ('zh', 'zh_TW', 'en', 'ms') else get_current_locale()
    db = get_db()
    report = _build_report_payload(user_id=user_id, mode=mode, period=period, lang=lang, db=db)
    return render_template(
        'report.html',
        report=report,
        mode=mode,
        period=report.get('period', period),
        current_month=today.strftime('%Y-%m'),
        current_year=today.year,
    )


# ---------------------------------------------------------------------------
# Trip Mode (旅行账本 / Travel Pocket)
# ---------------------------------------------------------------------------

@analytics_bp.route('/trips', methods=['GET'], endpoint='trips_page')
def trips_page():
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    db = get_db()
    trips = list_trips(user_id=user_id, db=db)
    active_trip = next((item for item in trips if item.get('is_active')), None)
    return render_template(
        'trips.html',
        trips=trips,
        active_trip=active_trip,
        today=date.today().isoformat(),
    )


@analytics_bp.route('/api/trips', methods=['GET'], endpoint='api_trips_list')
def api_trips_list():
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    db = get_db()
    trips = list_trips(user_id=user_id, db=db)
    active_trip = next((item for item in trips if item.get('is_active')), None)
    return jsonify({
        'ok': True,
        'trips': trips,
        'active_trip': active_trip,
    })


@analytics_bp.route('/api/trips', methods=['POST'], endpoint='api_trips_create')
def api_trips_create():
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    payload = request.get_json(silent=True) or {}
    if not isinstance(payload, dict):
        return jsonify({'ok': False, 'message': '请求数据格式无效'}), 400
    db = get_db()
    try:
        trip = create_trip(
            user_id=user_id,
            name=payload.get('name', ''),
            emoji=payload.get('emoji', '✈️'),
            budget=payload.get('budget', 0.0),
            start_date=payload.get('start_date', ''),
            end_date=payload.get('end_date', ''),
            currency=payload.get('currency', 'MYR'),
            exchange_rate=payload.get('exchange_rate', 1.0),
            is_active=payload.get('is_active') in (True, 1, '1', 'true', 'True'),
            db=db,
        )
        return jsonify({'ok': True, 'trip': trip}), 201
    except ValueError as err:
        return jsonify({'ok': False, 'message': str(err)}), 400


@analytics_bp.route('/api/trips/<int:trip_id>', methods=['PUT'], endpoint='api_trips_update')
def api_trips_update(trip_id: int):
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    payload = request.get_json(silent=True) or {}
    if not isinstance(payload, dict):
        return jsonify({'ok': False, 'message': '请求数据格式无效'}), 400
    db = get_db()
    try:
        is_active_arg = None
        if 'is_active' in payload:
            is_active_arg = payload.get('is_active') in (True, 1, '1', 'true', 'True')
        trip = update_trip(
            user_id=user_id,
            trip_id=trip_id,
            name=payload.get('name') if 'name' in payload else None,
            emoji=payload.get('emoji') if 'emoji' in payload else None,
            budget=payload.get('budget') if 'budget' in payload else None,
            start_date=payload.get('start_date') if 'start_date' in payload else None,
            end_date=payload.get('end_date') if 'end_date' in payload else None,
            currency=payload.get('currency') if 'currency' in payload else None,
            exchange_rate=payload.get('exchange_rate') if 'exchange_rate' in payload else None,
            is_active=is_active_arg,
            db=db,
        )
        if trip is None:
            return jsonify({'ok': False, 'message': '未找到该行程'}), 404
        return jsonify({'ok': True, 'trip': trip})
    except ValueError as err:
        return jsonify({'ok': False, 'message': str(err)}), 400


@analytics_bp.route('/api/trips/<int:trip_id>', methods=['DELETE'], endpoint='api_trips_delete')
def api_trips_delete(trip_id: int):
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    db = get_db()
    deleted = delete_trip(user_id=user_id, trip_id=trip_id, db=db)
    if not deleted:
        return jsonify({'ok': False, 'message': '未找到该行程'}), 404
    return jsonify({'ok': True})


@analytics_bp.route('/api/trips/<int:trip_id>/activate', methods=['POST'], endpoint='api_trips_activate')
def api_trips_activate(trip_id: int):
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    db = get_db()
    trip = set_active_trip(user_id=user_id, trip_id=trip_id, db=db)
    if trip is None:
        return jsonify({'ok': False, 'message': '未找到该行程'}), 404
    return jsonify({'ok': True, 'trip': trip})


@analytics_bp.route('/api/trips/deactivate', methods=['POST'], endpoint='api_trips_deactivate')
def api_trips_deactivate():
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    db = get_db()
    set_active_trip(user_id=user_id, trip_id=None, db=db)
    return jsonify({'ok': True, 'active_trip': None})


@analytics_bp.route('/api/trips/<int:trip_id>/summary', methods=['GET'], endpoint='api_trips_summary')
def api_trips_summary(trip_id: int):
    user_id = session.get('user_id')
    if not user_id:
        return jsonify({'ok': False, 'message': 'Unauthorized'}), 401
    db = get_db()
    summary = get_trip_summary(user_id=user_id, trip_id=trip_id, db=db)
    if summary is None:
        return jsonify({'ok': False, 'message': '未找到该行程'}), 404
    return jsonify({'ok': True, **summary})



