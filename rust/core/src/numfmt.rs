//! Number formatting with the exact rounding rules of the Kotlin app (Java's `String.format`): the shortest decimal
//! representation of the double is rounded half-up, so 2.675 formats as "2.68" and 0.125 as "0.13".

/// Shortest decimal digits of a finite value > 0: value = d0.d1d2... x 10^exp.
fn shortest(v: f64) -> (Vec<u8>, i32) {
    let s = format!("{:e}", v);
    let (m, e) = s.split_once('e').unwrap_or((&s, "0"));
    let digits: Vec<u8> = m.bytes().filter(|b| b.is_ascii_digit()).map(|b| b - b'0').collect();
    (digits, e.parse().unwrap_or(0))
}

/// Rounds the digit string half-up so that `keep` digits remain (keep may be <= 0).
fn round_digits(d: &[u8], e: i32, keep: i32) -> (Vec<u8>, i32) {
    let n = d.len() as i32;
    if keep >= n {
        return (d.to_vec(), e);
    }
    if keep < 0 {
        return (vec![0], 0);
    }
    if keep == 0 {
        return if d[0] >= 5 { (vec![1], e + 1) } else { (vec![0], 0) };
    }
    let k = keep as usize;
    let mut out: Vec<u8> = d[..k].to_vec();
    if d[k] >= 5 {
        let mut i = k;
        loop {
            if i == 0 {
                out.insert(0, 1);
                return (out, e + 1);
            }
            i -= 1;
            if out[i] == 9 {
                out[i] = 0;
            } else {
                out[i] += 1;
                break;
            }
        }
    }
    (out, e)
}

fn nonfinite(v: f64) -> Option<String> {
    if v.is_nan() {
        Some("NaN".into())
    } else if v.is_infinite() {
        Some(if v > 0.0 { "Infinity" } else { "-Infinity" }.into())
    } else {
        None
    }
}

/// `%.{decimals}f` with Java's half-up rounding.
pub fn fixed(v: f64, decimals: usize) -> String {
    if let Some(s) = nonfinite(v) {
        return s;
    }
    let neg = v.is_sign_negative();
    let a = v.abs();
    let (d, e) = if a == 0.0 {
        (vec![0u8], 0)
    } else {
        let (d0, e0) = shortest(a);
        round_digits(&d0, e0, e0 + 1 + decimals as i32)
    };
    let digit = |i: i32| -> char { if i < 0 { '0' } else { d.get(i as usize).map_or('0', |x| (b'0' + x) as char) } };
    let mut out = String::new();
    if neg {
        out.push('-');
    }
    for exp in (0..=e.max(0)).rev() {
        out.push(digit(e - exp));
    }
    if decimals > 0 {
        out.push('.');
        for k in 0..decimals as i32 {
            out.push(digit(e + 1 + k));
        }
    }
    out
}

fn group(s: &str) -> String {
    let (sign, rest) = if let Some(r) = s.strip_prefix('-') { ("-", r) } else { ("", s) };
    let (int, frac) = match rest.split_once('.') {
        Some((i, f)) => (i, Some(f)),
        None => (rest, None),
    };
    if !int.bytes().all(|b| b.is_ascii_digit()) {
        return s.to_string(); // NaN / Infinity
    }
    let mut g = String::new();
    for (i, ch) in int.chars().enumerate() {
        if i > 0 && (int.len() - i) % 3 == 0 {
            g.push(',');
        }
        g.push(ch);
    }
    format!("{}{}{}", sign, g, frac.map(|f| format!(".{}", f)).unwrap_or_default())
}

/// Java's `Double.toString` for values that need scientific notation ("1.0E20", "1.5E-7").
fn java_sci(v: f64) -> String {
    let (d, e) = shortest(v.abs());
    let mut m = String::new();
    m.push((b'0' + d[0]) as char);
    m.push('.');
    if d.len() > 1 {
        m.extend(d[1..].iter().map(|x| (b'0' + x) as char));
    } else {
        m.push('0');
    }
    format!("{}{}E{}", if v < 0.0 { "-" } else { "" }, m, e)
}

/// General format of a number: integers print without decimals, other values with up to 10 significant digits.
pub fn fmt(v: f64) -> String {
    if v.is_finite() && v == v.trunc() && v.abs() < 1e15 {
        return format!("{}", v as i64);
    }
    if let Some(s) = nonfinite(v) {
        return s;
    }
    let (d0, e0) = shortest(v.abs());
    let (_, e) = round_digits(&d0, e0, 10);
    if !(-4..10).contains(&e) {
        return java_sci(v);
    }
    let s = fixed(v, (9 - e).max(0) as usize);
    if s.contains('.') {
        s.trim_end_matches('0').trim_end_matches('.').to_string()
    } else {
        s
    }
}

/// Cell number format: 0 General, 1 "0.00", 2 percent, 3 "#,##0", 4 "#,##0.00".
pub fn fmt_num(v: f64, code: i32) -> String {
    match code {
        5 => date_text(v).unwrap_or_else(|| fmt(v)),
        1 => fixed(v, 2),
        2 => format!("{}%", fixed(v * 100.0, 0)),
        3 => group(&fixed(v, 0)),
        4 => group(&fixed(v, 2)),
        _ => fmt(v),
    }
}

/// Days from 1970-01-01 to a civil date (proleptic Gregorian), and back.
pub(crate) fn days_from_civil(y0: i64, m: i64, d: i64) -> i64 {
    let y = if m <= 2 { y0 - 1 } else { y0 };
    let era = y.div_euclid(400);
    let yoe = y - era * 400;
    let doy = (153 * (if m > 2 { m - 3 } else { m + 9 }) + 2) / 5 + d - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146097 + doe - 719468
}
pub(crate) fn civil(z0: i64) -> (i64, i64, i64) {
    let z = z0 + 719468;
    let era = z.div_euclid(146097);
    let doe = z - era * 146097;
    let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    (yoe + era * 400 + if m <= 2 { 1 } else { 0 }, m, d)
}
/// Spreadsheet day 0 (1899-12-30), so that 1900-03-01 is day 61 as in Excel and LibreOffice.
pub(crate) fn epoch() -> i64 {
    days_from_civil(1899, 12, 30)
}
/// A day number as "YYYY-MM-DD" (the Date format), or None outside 0..=2958465 (year 9999).
pub fn date_text(v: f64) -> Option<String> {
    if !(0.0..=2_958_465.0).contains(&v) {
        return None;
    }
    let (y, m, d) = civil(v.floor() as i64 + epoch());
    Some(format!("{y:04}-{m:02}-{d:02}"))
}
/// "YYYY-MM-DD" (optionally followed by a time, which is kept as a fraction of the day) as a day number.
pub fn date_serial(s: &str) -> Option<f64> {
    let (date, time) = s.split_once('T').unwrap_or((s, ""));
    let mut it = date.splitn(3, '-');
    let (y, m, d): (i64, i64, i64) = (it.next()?.parse().ok()?, it.next()?.parse().ok()?, it.next()?.parse().ok()?);
    if !(1..=12).contains(&m) || !(1..=31).contains(&d) {
        return None;
    }
    let mut v = (days_from_civil(y, m, d) - epoch()) as f64;
    if !time.is_empty() {
        let p: Vec<f64> = time.split(':').filter_map(|x| x.parse().ok()).collect();
        v += (p.first().copied().unwrap_or(0.0) * 3600.0 + p.get(1).copied().unwrap_or(0.0) * 60.0 + p.get(2).copied().unwrap_or(0.0)) / 86400.0;
    }
    Some(v)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn general_format() {
        assert_eq!(fmt(7.0), "7");
        assert_eq!(fmt(-0.0), "0");
        assert_eq!(fmt(2.5), "2.5");
        assert_eq!(fmt(0.1 + 0.2), "0.3");
        assert_eq!(fmt(1.0 / 3.0), "0.3333333333");
        assert_eq!(fmt(123456.789), "123456.789");
        assert_eq!(fmt(1e20), "1.0E20");
        assert_eq!(fmt(1.5e-7), "1.5E-7");
        assert_eq!(fmt(f64::NAN), "NaN");
    }

    #[test]
    fn half_up_like_java() {
        assert_eq!(fmt_num(2.675, 1), "2.68");
        assert_eq!(fmt_num(0.125, 1), "0.13");
        assert_eq!(fmt_num(0.005, 1), "0.01");
        assert_eq!(fmt_num(1.005, 1), "1.01");
        assert_eq!(fmt_num(9.999, 1), "10.00");
    }

    #[test]
    fn percent_and_thousands() {
        assert_eq!(fmt_num(0.256, 2), "26%");
        assert_eq!(fmt_num(1234.5, 4), "1,234.50");
        assert_eq!(fmt_num(1234567.0, 3), "1,234,567");
        assert_eq!(fmt_num(-1234.5, 4), "-1,234.50");
        assert_eq!(fmt_num(999.0, 4), "999.00");
        assert_eq!(fmt_num(3.0, 0), "3");
        assert_eq!(fmt_num(1e-7, 1), "0.00");
    }
}
