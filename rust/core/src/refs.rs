//! Cell references: "A1", "$B$7", column letters.

/// 0-based column index -> letters (0 -> "A", 26 -> "AA").
pub fn col_name(c: u32) -> String {
    let mut n = c as u64 + 1;
    let mut out = Vec::new();
    while n > 0 {
        let r = ((n - 1) % 26) as u8;
        out.push(b'A' + r);
        n = (n - 1) / 26;
    }
    out.reverse();
    String::from_utf8(out).unwrap()
}

/// Column letters -> 0-based index. Letters must be A-Z (case-insensitive); other characters are ignored like the Kotlin version never produces them.
pub fn col_index(s: &str) -> u32 {
    let mut n: u32 = 0;
    for ch in s.chars() {
        let up = ch.to_ascii_uppercase();
        n = n.wrapping_mul(26).wrapping_add((up as u32).wrapping_sub('A' as u32) + 1);
    }
    n.wrapping_sub(1)
}

/// "B3" -> (row 2, col 1). Accepts optional `$` before letters and digits, 1-3 letters, 1-7 digits. Row 0 ("A0") is rejected.
pub fn parse_ref(s: &str) -> Option<(u32, u32)> {
    let up = s.to_uppercase();
    let b = up.as_bytes();
    let mut i = 0;
    if i < b.len() && b[i] == b'$' {
        i += 1;
    }
    let ls = i;
    while i < b.len() && b[i].is_ascii_uppercase() {
        i += 1;
    }
    let letters = i - ls;
    if !(1..=3).contains(&letters) {
        return None;
    }
    let col = col_index(&up[ls..i]);
    if i < b.len() && b[i] == b'$' {
        i += 1;
    }
    let ds = i;
    while i < b.len() && b[i].is_ascii_digit() {
        i += 1;
    }
    let digits = i - ds;
    if !(1..=7).contains(&digits) || i != b.len() {
        return None;
    }
    let row: u32 = up[ds..i].parse().ok()?;
    if row == 0 {
        return None;
    }
    Some((row - 1, col))
}

/// (row 6, col 2) -> "C7".
pub fn ref_name(r: u32, c: u32) -> String {
    format!("{}{}", col_name(c), r + 1)
}
