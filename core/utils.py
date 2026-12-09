from calendar import monthrange
from datetime import date, datetime, timedelta
from core.db import get_db, get_current_user_id, bump_data_version


import zoneinfo
import logging

logger = logging.getLogger(__name__)


def get_billing_cycle_dates(month=None, start_day=1):
    """
    根据给定的年月（YYYY-MM）及用户设定的起始日（1-31），计算账单周期的起始与结束日期。
    返回 (start_date_str, end_date_str, range_label)
    例如:
      month='2026-09', start_day=1 -> ('2026-09-01', '2026-09-30', '09-01 ~ 09-30')
      month='2026-09', start_day=15 -> ('2026-09-15', '2026-10-14', '09-15 ~ 10-14')
    边界处理:
      若某月天数不足 start_day（如2月遇到 30），自动 clamp 为当月最后一天。
      结束日期为下个周期起始日的前一天。
    """
    if not month:
        month = date.today().strftime('%Y-%m')
    try:
        start_day = int(start_day)
    except (ValueError, TypeError):
        start_day = 1
    start_day = max(1, min(start_day, 31))

    year, mon = map(int, month.split('-'))
    last_day = monthrange(year, mon)[1]

    if start_day == 1:
        start_date = date(year, mon, 1)
        end_date = date(year, mon, last_day)
    else:
        actual_start_day = min(start_day, last_day)
        start_date = date(year, mon, actual_start_day)
        if mon == 12:
            next_year, next_mon = year + 1, 1
        else:
            next_year, next_mon = year, mon + 1
        next_last_day = monthrange(next_year, next_mon)[1]
        next_actual_start_day = min(start_day, next_last_day)
        next_start_date = date(next_year, next_mon, next_actual_start_day)
        end_date = next_start_date - timedelta(days=1)

    start_str = start_date.strftime('%Y-%m-%d')
    end_str = end_date.strftime('%Y-%m-%d')
    range_label = f"{start_date.strftime('%m-%d')} ~ {end_date.strftime('%m-%d')}"
    return start_str, end_str, range_label


def money_filter(value, symbol=None, number_format=None):
    """格式化金额，支持动态货币符号与千分位规范，如 RM 3,900.00 或 $ 3,900.00"""
    try:
        value = float(value)
    except (TypeError, ValueError):
        value = 0.0

    if symbol is None:
        try:
            from flask import g, has_request_context
            if has_request_context() and hasattr(g, 'current_currency_symbol') and g.current_currency_symbol:
                symbol = g.current_currency_symbol
        except Exception:
            pass
    if not symbol:
        symbol = 'RM'

    if number_format is None:
        try:
            from flask import g, has_request_context
            if has_request_context() and hasattr(g, 'current_number_format') and g.current_number_format:
                number_format = g.current_number_format
        except Exception:
            pass
    if not number_format:
        number_format = 'comma'

    if number_format == 'space':
        formatted = f"{value:,.2f}".replace(',', ' ')
    elif number_format == 'none':
        formatted = f"{value:.2f}"
    else:
        formatted = f"{value:,.2f}"

    return f"{symbol} {formatted}"


def date_filter(date_val, fmt=None):
    """格式化日期，支持 YYYY-MM-DD, DD/MM/YYYY, MM/DD/YYYY, YYYY/MM/DD"""
    if not date_val:
        return ''
    try:
        if isinstance(date_val, (datetime, date)):
            d = date_val
        else:
            s = str(date_val).strip()
            if len(s) >= 10 and s[4] in ('-', '/') and s[7] in ('-', '/'):
                d = datetime.strptime(s[:10].replace('/', '-'), '%Y-%m-%d').date()
            else:
                d = datetime.fromisoformat(s).date()
    except Exception:
        return str(date_val)

    if fmt is None:
        try:
            from flask import g, has_request_context
            if has_request_context() and hasattr(g, 'current_date_format') and g.current_date_format:
                fmt = g.current_date_format
        except Exception:
            pass
    if not fmt:
        fmt = 'YYYY-MM-DD'

    if fmt == 'DD/MM/YYYY':
        return d.strftime('%d/%m/%Y')
    elif fmt == 'MM/DD/YYYY':
        return d.strftime('%m/%d/%Y')
    elif fmt == 'YYYY/MM/DD':
        return d.strftime('%Y/%m/%d')
    return d.strftime('%Y-%m-%d')


def get_user_now(user_id=None, db=None):
    """根据用户配置的时区返回当前带时区的 datetime（默认 Asia/Kuala_Lumpur）"""
    tz_name = 'Asia/Kuala_Lumpur'
    if user_id:
        try:
            from core.db import get_user_settings
            s = get_user_settings(user_id, db=db)
            if s and s.get('timezone'):
                tz_name = s['timezone']
        except Exception as e:
            logger.debug("Failed to read user timezone: %s", e)
    try:
        tz = zoneinfo.ZoneInfo(tz_name)
        return datetime.now(tz)
    except Exception:
        return datetime.now()


def shift_month(month_str, delta):
    y, m = map(int, month_str.split('-'))
    m += delta
    while m < 1:
        m += 12
        y -= 1
    while m > 12:
        m -= 12
        y += 1
    return f'{y:04d}-{m:02d}'


def get_savings_breakdown(db, user_id=None):
    """
    计算当前用户所有历史储蓄分类的累计结余（储蓄资金池）：
    各分类累计存入 - 从该分类扣除的历史支出
    返回: (savings_pool_by_category: dict, total_savings_pool: float)
    """
    if not user_id:
        user_id = get_current_user_id()
    in_rows = db.execute(
        "SELECT category, SUM(amount) as total FROM transactions WHERE user_id=? AND type='savings' AND deleted_at IS NULL GROUP BY category",
        (user_id,)
    ).fetchall()
    savings_in = {}
    for r in in_rows:
        cat = r['category'] or '储蓄'
        savings_in[cat] = savings_in.get(cat, 0.0) + float(r['total'] or 0.0)

    out_rows = db.execute(
        "SELECT COALESCE(NULLIF(from_savings_category, ''), category, '其他') as scat, SUM(amount) as total "
        "FROM transactions WHERE user_id=? AND type='expense' AND COALESCE(from_savings, 0)=1 AND deleted_at IS NULL GROUP BY scat",
        (user_id,)
    ).fetchall()
    savings_out = {}
    for r in out_rows:
        scat = r['scat'] or '其他'
        savings_out[scat] = savings_out.get(scat, 0.0) + float(r['total'] or 0.0)

    configured_cats = [c['name'] for c in db.execute("SELECT name FROM categories WHERE user_id=? AND type='savings'", (user_id,)).fetchall()]
    all_cats = list(dict.fromkeys(list(savings_in.keys()) + list(savings_out.keys()) + configured_cats))

    savings_pool = {}
    for c in all_cats:
        c_in = savings_in.get(c, 0.0)
        c_out = savings_out.get(c, 0.0)
        bal = c_in - c_out
        if c_in > 0 or c_out > 0:
            savings_pool[c] = round(bal, 2)

    sorted_pool = dict(sorted(savings_pool.items(), key=lambda item: item[1], reverse=True))

    all_in_total = sum(savings_in.values())
    all_out_total = sum(savings_out.values())
    total_savings_pool = max(all_in_total - all_out_total, 0.0)

    return sorted_pool, round(total_savings_pool, 2)


def get_category_budget_status(db, user_id=None, month=None, start_day=None):
    """
    返回当前用户每个已设置月度预算的支出分类的花费进度：
    [{category, limit, spent, remaining, pct, level}], 按 pct 从高到低排序。
    支持账单周期起始日（默认读取用户配置 budget_start_day）。
    """
    if not user_id:
        user_id = get_current_user_id()
    if not month:
        month = date.today().strftime('%Y-%m')

    if start_day is None:
        try:
            from core.db import get_user_settings
            s = get_user_settings(user_id, db=db)
            start_day = s.get('budget_start_day', 1)
        except Exception:
            start_day = 1

    budgets = db.execute(
        "SELECT category, monthly_limit FROM category_budgets WHERE user_id = ? AND category != '__OVERALL__'", (user_id,)
    ).fetchall()
    if not budgets:
        return []

    start, end, _ = get_billing_cycle_dates(month, start_day)

    spent_rows = db.execute(
        "SELECT category, SUM(amount) as total FROM transactions "
        "WHERE user_id = ? AND type = 'expense' AND date BETWEEN ? AND ? AND deleted_at IS NULL GROUP BY category",
        (user_id, start, end)
    ).fetchall()
    spent_by_category = {(r['category'] or '其他'): float(r['total'] or 0.0) for r in spent_rows}

    result = []
    for b in budgets:
        cat = b['category']
        limit = float(b['monthly_limit'])
        spent = spent_by_category.get(cat, 0.0)
        pct = (spent / limit * 100.0) if limit > 0 else 0.0
        diff = round(spent - limit, 2)
        if diff > 0 or pct > 100.0:
            level = 'over'
        elif (diff == 0 or pct == 100.0) and limit > 0:
            level = 'reached'
        elif pct >= 70.0:
            level = 'warn'
        else:
            level = 'ok'
        result.append({
            'category': cat,
            'limit': round(limit, 2),
            'spent': round(spent, 2),
            'remaining': round(limit - spent, 2),
            'pct': round(pct, 1),
            'level': level,
        })
    result.sort(key=lambda x: x['pct'], reverse=True)
    return result


def check_and_record_budget_alerts(db, user_id, category, month=None, start_day=None):
    """
    检查某个分类本月花费是否新跨越了一个提醒阈值（70% / 100% / 150%）。
    支持账单周期起始日（默认读取用户配置 budget_start_day）。
    """
    if not category:
        return None
    if not month:
        month = date.today().strftime('%Y-%m')

    if start_day is None:
        try:
            from core.db import get_user_settings
            s = get_user_settings(user_id, db=db)
            start_day = s.get('budget_start_day', 1)
        except Exception:
            start_day = 1

    budget = db.execute(
        'SELECT monthly_limit FROM category_budgets WHERE user_id = ? AND category = ?',
        (user_id, category)
    ).fetchone()
    if not budget:
        return None
    limit = float(budget['monthly_limit'])
    if limit <= 0:
        return None

    start, end, _ = get_billing_cycle_dates(month, start_day)
    spent_row = db.execute(
        "SELECT SUM(amount) as total FROM transactions "
        "WHERE user_id = ? AND type = 'expense' AND category = ? AND date BETWEEN ? AND ? AND deleted_at IS NULL",
        (user_id, category, start, end)
    ).fetchone()
    spent = float(spent_row['total'] or 0.0) if spent_row else 0.0
    pct = spent / limit * 100.0

    crossed = None
    for threshold in (150, 100, 70):
        if pct >= threshold:
            crossed = threshold
            break
    if crossed is None:
        return None

    already_alerted = db.execute(
        'SELECT 1 FROM category_budget_alerts WHERE user_id = ? AND category = ? AND month = ? AND threshold = ?',
        (user_id, category, month, crossed)
    ).fetchone()
    if already_alerted:
        return None

    db.execute(
        'INSERT INTO category_budget_alerts (user_id, category, month, threshold, created_at) VALUES (?,?,?,?,?)',
        (user_id, category, month, crossed, datetime.now().isoformat())
    )
    db.commit()

    return {
        'category': category,
        'month': month,
        'threshold': crossed,
        'limit': round(limit, 2),
        'spent': round(spent, 2),
        'pct': round(pct, 1),
        'message': f'预算提醒：「{category}」本月已花 RM{spent:.2f} / RM{limit:.2f}（{round(pct)}%）',
    }


def generate_due_recurring(user_id=None):
    """按当前真实月份生成到期的固定收支记录（每个规则每月只生成一次）。"""
    db = get_db()
    current_month = date.today().strftime('%Y-%m')
    year, mon = map(int, current_month.split('-'))
    last_day = monthrange(year, mon)[1]

    if user_id:
        rules = db.execute('SELECT * FROM recurring_rules WHERE user_id=? AND is_active=1', (user_id,)).fetchall()
    else:
        rules = db.execute('SELECT * FROM recurring_rules WHERE is_active=1').fetchall()

    count = 0
    for r in rules:
        if r['last_generated_month'] == current_month:
            continue
        day = min(r['day_of_month'], last_day)
        tx_date = f'{current_month}-{day:02d}'
        r_uid = r['user_id'] if ('user_id' in r.keys() and r['user_id']) else (user_id or get_current_user_id())
        rec_acc_id = r['account_id'] if ('account_id' in r.keys() and r['account_id']) else None
        rec_tags = None
        if str(r['type'] or '').strip().lower() == 'savings':
            raw_cat = str(r['category'] or '').strip()
            note_part = str(r['note'] or '').strip()
            cat_name = raw_cat or '储蓄'
            fixed_name = cat_name if not note_part else f'{cat_name} - {note_part}'
            rec_tags = f'#fixed_savings, 固定储蓄:{fixed_name}'
        db.execute(
            'INSERT INTO transactions (user_id, date, type, group_name, category, amount, note, source, account_id, tags, created_at) '
            'VALUES (?,?,?,?,?,?,?,?,?,?,?)',
            (r_uid, tx_date, r['type'], r['group_name'], r['category'], r['amount'], r['note'] or '',
             'recurring', rec_acc_id, rec_tags, datetime.now().isoformat())
        )
        db.execute('UPDATE recurring_rules SET last_generated_month=? WHERE id=?', (current_month, r['id']))
        count += 1
    db.commit()
    if count > 0:
        bump_data_version('recurring_generate', {'count': count})
    return count
