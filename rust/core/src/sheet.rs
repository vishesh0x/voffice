//! A sheet of raw cell strings with lazy formula evaluation.

use crate::parser::{Parser, Val};
use crate::value::{parse_number, Value};
use std::cell::{Cell, RefCell};
use std::cmp::Ordering;
use std::collections::{HashMap, HashSet};

/// Cell appearance: number format (0 General, 1 "0.00", 2 percent, 3 "#,##0", 4 "#,##0.00", 5 date), alignment (0 auto, 1 left, 2 centre, 3 right), fill as ARGB (0 = none).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default)]
pub struct CellFmt {
    pub bold: bool,
    pub italic: bool,
    pub align: u8,
    pub num: u8,
    pub fill: u32,
    /// Underlined text.
    pub underline: bool,
    /// Text colour as ARGB (0 = automatic).
    pub color: u32,
}

impl CellFmt {
    pub fn is_plain(&self) -> bool {
        *self == CellFmt::default()
    }
}

/// An AutoFilter over columns c1..=c2 with its header on `row`. `cols` lists the filtered columns and the shown texts allowed in
/// each ("" allows empty cells); columns not listed show every row.
#[derive(Debug, Clone, PartialEq, Default)]
pub struct AutoFilter {
    pub row: u32,
    pub c1: u32,
    pub c2: u32,
    pub cols: Vec<(u32, Vec<String>)>,
}

/// A conditional format: cells in r1..=r2 × c1..=c2 whose value meets the condition are drawn with `fill`, `color` (ARGB, 0 = unchanged)
/// and `bold`. `op`: 0 >, 1 <, 2 >=, 3 <=, 4 =, 5 <>, 6 between v1 and v2, 7 not between, 8 text contains v1, 9 blank, 10 not blank.
/// v1 / v2 are constants as typed (a number, or text); rules earlier in the list win.
#[derive(Debug, Clone, PartialEq, Default)]
pub struct CondRule {
    pub r1: u32,
    pub c1: u32,
    pub r2: u32,
    pub c2: u32,
    pub op: u8,
    pub v1: String,
    pub v2: String,
    pub fill: u32,
    pub color: u32,
    pub bold: bool,
}

/// Data validation on r1..=r2 × c1..=c2. `kind`: 0 list, 1 whole number, 2 decimal, 3 text length. For a list, `items` holds the
/// choices, or `v1` a range of cells that holds them ("=$F$1:$F$3"); otherwise the value is compared with `op` (0 >, 1 <, 2 >=, 3 <=,
/// 4 =, 5 <>, 6 between, 7 not between) against v1 (and v2). `error` is the message shown when an entry is refused.
#[derive(Debug, Clone, PartialEq, Default)]
pub struct Validation {
    pub r1: u32,
    pub c1: u32,
    pub r2: u32,
    pub c2: u32,
    pub kind: u8,
    pub op: u8,
    pub v1: String,
    pub v2: String,
    pub items: Vec<String>,
    pub allow_blank: bool,
    pub error_title: String,
    pub error: String,
}

/// A chart over a cell range. `kind`: 0 column, 1 line, 2 pie, 3 bar, 4 area, 5 doughnut. With several columns the first one holds the category labels.
#[derive(Debug, Clone, PartialEq)]
pub struct ChartSpec {
    pub kind: u8,
    pub r1: u32,
    pub c1: u32,
    pub r2: u32,
    pub c2: u32,
    pub header: bool,
    pub title: String,
}

impl ChartSpec {
    pub fn range(&self) -> String {
        format!("{}:{}", crate::refs::ref_name(self.r1, self.c1), crate::refs::ref_name(self.r2, self.c2))
    }
}

/// Data behind a chart: category labels and named series.
#[derive(Debug, Clone, PartialEq)]
pub struct ChartData {
    pub categories: Vec<String>,
    pub series: Vec<(String, Vec<f64>)>,
}

#[derive(Default, Clone)]
pub struct Sheet {
    pub name: String,
    cells: HashMap<(u32, u32), String>,
    fmts: HashMap<(u32, u32), CellFmt>,
    pub charts: Vec<ChartSpec>,
    /// Column widths that differ from the default, in characters of the default font (Excel's unit).
    col_widths: HashMap<u32, f32>,
    /// Frozen rows at the top and columns at the left (they stay in view while scrolling).
    pub freeze_rows: u32,
    pub freeze_cols: u32,
    /// An AutoFilter: rows below its header row are shown only when they match every column's allowed values.
    pub filter: Option<AutoFilter>,
    /// Merged ranges as [r1, c1, r2, c2] (inclusive, r1 <= r2, c1 <= c2); the top-left cell holds the value and is drawn over the range.
    pub merges: Vec<[u32; 4]>,
    /// Conditional formats, first match wins.
    pub cond: Vec<CondRule>,
    /// Data validations.
    pub validations: Vec<Validation>,
    // Evaluation cache (see `eval`): memoised formula values, cells being evaluated (cycle detection), warm-up flag and the
    // current nesting depth. Cleared by every change to the cells.
    memo: RefCell<HashMap<(u32, u32), Val>>,
    evaluating: RefCell<HashSet<(u32, u32)>>,
    warm: Cell<bool>,
    /// Whether the memoised values were computed with the workbook in reach (a sheet alone sees no other sheets).
    memo_book: Cell<bool>,
}

thread_local! {
    /// Formulas being evaluated on this thread, across all sheets (a chain through several sheets is one chain). Same as Kotlin.
    static DEPTH: Cell<u32> = const { Cell::new(0) };
}

/// Deepest chain of not-yet-evaluated formulas followed at once. Only a stack guard: after the row-major warm-up, chains that point up
/// or left resolve one level deep, so only long chains pointing down or right can reach it. Same value as Sheet.MAX_DEPTH in Kotlin.
pub const MAX_DEPTH: u32 = 256;

impl Sheet {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn named(name: &str) -> Self {
        Sheet { name: name.to_string(), ..Default::default() }
    }

    pub fn fmt_of(&self, r: u32, c: u32) -> CellFmt {
        self.fmts.get(&(r, c)).copied().unwrap_or_default()
    }

    /// Sets a cell format; the default format clears it.
    pub fn set_fmt(&mut self, r: u32, c: u32, f: CellFmt) {
        if f.is_plain() {
            self.fmts.remove(&(r, c));
        } else {
            self.fmts.insert((r, c), f);
        }
    }

    /// Every non-default format as (row, col, format).
    pub fn fmt_entries(&self) -> Vec<(u32, u32, CellFmt)> {
        let mut v: Vec<_> = self.fmts.iter().map(|(&(r, c), &f)| (r, c, f)).collect();
        v.sort_by_key(|e| (e.0, e.1));
        v
    }

    /// Text as shown in the grid: the number format is applied to numbers.
    pub fn shown(&self, r: u32, c: u32) -> String {
        match self.value(r, c) {
            Value::Number(n) => crate::numfmt::fmt_num(n, self.fmt_of(r, c).num as i32),
            v => v.display(),
        }
    }

    pub fn chart_data(&self, spec: &ChartSpec) -> ChartData {
        let first = spec.r1 + u32::from(spec.header);
        let multi = spec.c2 > spec.c1;
        let ser_cols: Vec<u32> = if multi { (spec.c1 + 1..=spec.c2).collect() } else { vec![spec.c1] };
        let cats = (first..=spec.r2).map(|r| if multi { self.shown(r, spec.c1) } else { format!("{}", r - first + 1) }).collect();
        let series = ser_cols
            .iter()
            .enumerate()
            .map(|(k, &c)| {
                let name = if spec.header {
                    let n = self.shown(spec.r1, c);
                    if n.trim().is_empty() { format!("Series {}", k + 1) } else { n }
                } else {
                    format!("Series {}", k + 1)
                };
                let vals = (first..=spec.r2).map(|r| if let Value::Number(n) = self.value(r, c) { n } else { 0.0 }).collect();
                (name, vals)
            })
            .collect();
        ChartData { categories: cats, series }
    }

    /// Raw text of a cell ("" when empty). Formulas start with '='.
    pub fn raw(&self, r: u32, c: u32) -> String {
        self.cells.get(&(r, c)).cloned().unwrap_or_default()
    }

    /// Sets a cell; an empty string clears it.
    pub fn set(&mut self, r: u32, c: u32, v: &str) {
        self.changed();
        if v.is_empty() {
            self.cells.remove(&(r, c));
        } else {
            self.cells.insert((r, c), v.to_string());
        }
    }

    pub fn rows(&self) -> u32 {
        self.cells.keys().map(|k| k.0 + 1).max().unwrap_or(0)
    }

    pub fn cols(&self) -> u32 {
        self.cells.keys().map(|k| k.1 + 1).max().unwrap_or(0)
    }

    /// The columns that hold a value or a format, row by row, sorted: lets writers skip the empty grid (a single cell at XFD1048576
    /// must not make them visit seventeen billion empty cells).
    pub fn used_cells(&self) -> std::collections::BTreeMap<u32, Vec<u32>> {
        let mut m: std::collections::BTreeMap<u32, Vec<u32>> = std::collections::BTreeMap::new();
        for &(r, c) in self.cells.keys().chain(self.fmts.keys()) {
            m.entry(r).or_default().push(c);
        }
        for v in m.values_mut() {
            v.sort_unstable();
            v.dedup();
        }
        m
    }

    /// Every non-empty cell as (row, col, raw).
    pub fn entries(&self) -> Vec<(u32, u32, String)> {
        let mut v: Vec<_> = self.cells.iter().map(|(&(r, c), s)| (r, c, s.clone())).collect();
        v.sort();
        v
    }

    fn changed(&mut self) {
        self.memo.get_mut().clear();
        self.warm.set(false);
    }

    /// Evaluates a cell. Formula results are memoised until the next change; a cell that refers back to itself (directly or through
    /// others) is `#CIRC!`, found with the set of cells being evaluated, so a long legitimate chain such as a running total is fine.
    pub(crate) fn eval(&self, r: u32, c: u32) -> Val {
        self.eval_in(r, c, None)
    }

    /// Evaluates a cell with the other sheets of its workbook in reach ("Sales!B2"); without them such references are #REF!.
    pub(crate) fn eval_in(&self, r: u32, c: u32, book: Option<&[Sheet]>) -> Val {
        let t = self.raw(r, c);
        if let Some(f) = t.strip_prefix('=') {
            if self.memo_book.get() != book.is_some() {
                self.memo.borrow_mut().clear();
                self.warm.set(false);
                self.memo_book.set(book.is_some());
            }
            let d = DEPTH.with(Cell::get);
            if !self.warm.get() && d == 0 {
                self.warm_up(book);
            }
            if let Some(v) = self.memo.borrow().get(&(r, c)) {
                return v.clone();
            }
            if d >= MAX_DEPTH || self.evaluating.borrow().contains(&(r, c)) {
                return Val::Err("#CIRC!".into());
            }
            self.evaluating.borrow_mut().insert((r, c));
            DEPTH.with(|x| x.set(d + 1));
            let out = Parser::new(f, self, book).run();
            DEPTH.with(|x| x.set(d));
            self.evaluating.borrow_mut().remove(&(r, c));
            let v = match out {
                Ok(v) => v,
                Err(code) => Val::Err(code),
            };
            self.memo.borrow_mut().insert((r, c), v.clone());
            return v;
        }
        if let Some(n) = parse_number(&t) {
            return Val::Num(n);
        }
        match t.to_lowercase().as_str() {
            "true" => Val::Bool(true),
            "false" => Val::Bool(false),
            _ => Val::Text(t),
        }
    }

    /// First evaluation after a change: every formula in row-major order, so references to cells above or to the left are cached.
    fn warm_up(&self, book: Option<&[Sheet]>) {
        self.warm.set(true);
        let mut keys: Vec<(u32, u32)> = self.cells.iter().filter(|(_, v)| v.starts_with('=')).map(|(&k, _)| k).collect();
        keys.sort_unstable();
        for (r, c) in keys {
            self.eval_in(r, c, book);
        }
    }

    /// Evaluated value of a cell, with the other sheets of its workbook in reach.
    pub fn value_in(&self, r: u32, c: u32, book: &[Sheet]) -> Value {
        self.eval_in(r, c, Some(book)).into_value()
    }

    /// Text as shown in the grid (number format applied), with the other sheets of its workbook in reach.
    pub fn shown_in(&self, r: u32, c: u32, book: &[Sheet]) -> String {
        match self.value_in(r, c, book) {
            Value::Number(n) => crate::numfmt::fmt_num(n, self.fmt_of(r, c).num as i32),
            v => v.display(),
        }
    }

    /// Evaluated value of a cell.
    pub fn value(&self, r: u32, c: u32) -> Value {
        self.eval(r, c).into_value()
    }

    /// Text as shown with the General number format.
    pub fn display(&self, r: u32, c: u32) -> String {
        self.value(r, c).display()
    }

    /// Structural edits keep formulas pointing at the same cells: references at or after the change move, a range grows or shrinks
    /// when the change falls inside it, a reference to a deleted cell becomes #REF!. Charts move the same way. Same rules as Kotlin.
    fn shift(&mut self, by_row: bool, at: u32, insert: bool) {
        self.changed();
        let mv = |r: u32, c: u32| -> Option<(u32, u32)> {
            let v = if by_row { r } else { c };
            let nv = if insert { if v >= at { v + 1 } else { v } } else if v == at { return None } else if v > at { v - 1 } else { v };
            Some(if by_row { (nv, c) } else { (r, nv) })
        };
        let span = |a: u32, b: u32| -> Option<(u32, u32)> {
            if insert {
                Some((if a >= at { a + 1 } else { a }, if b >= at { b + 1 } else { b }))
            } else {
                let na = if a > at { a - 1 } else { a };
                if b < at { return Some((na, b)); }
                if b == 0 { return None; }
                let nb = b - 1;
                if nb < na || (a == at && b == at) { None } else { Some((na, nb)) }
            }
        };
        let old = std::mem::take(&mut self.cells);
        for ((r, c), v) in old {
            if let Some(k) = mv(r, c) {
                let nv = if v.starts_with('=') {
                    crate::refs::rewrite_refs(&v, |r1, c1, r2, c2| {
                        if by_row { span(r1, r2).map(|(a, b)| [a, c1, b, c2]) } else { span(c1, c2).map(|(a, b)| [r1, a, r2, b]) }
                    })
                } else {
                    v
                };
                self.cells.insert(k, nv);
            }
        }
        let old = std::mem::take(&mut self.fmts);
        for ((r, c), v) in old {
            if let Some(k) = mv(r, c) {
                self.fmts.insert(k, v);
            }
        }
        // The filter moves with its header row / columns; deleting its header row or all its columns removes it.
        if let Some(mut f) = self.filter.take() {
            let mv1 = |v: u32| -> Option<u32> { if insert { Some(if v >= at { v + 1 } else { v }) } else if v == at { None } else { Some(if v > at { v - 1 } else { v }) } };
            let keep = if by_row {
                mv1(f.row).map(|r| f.row = r).is_some()
            } else {
                f.cols = f.cols.into_iter().filter_map(|(c, v)| mv1(c).map(|nc| (nc, v))).collect();
                match (mv1(f.c1).or(if f.c1 < f.c2 { Some(f.c1) } else { None }), mv1(f.c2).or(if f.c2 > f.c1 { Some(f.c2 - 1) } else { None })) {
                    (Some(a), Some(b)) if a <= b => { f.c1 = a; f.c2 = b; true }
                    _ => false,
                }
            };
            if keep {
                self.filter = Some(f);
            }
        }
        if !by_row {
            // Column widths move with their columns; a deleted column's width goes.
            let old = std::mem::take(&mut self.col_widths);
            for (c, w) in old {
                let nc = if insert { if c >= at { Some(c + 1) } else { Some(c) } } else if c == at { None } else if c > at { Some(c - 1) } else { Some(c) };
                if let Some(nc) = nc {
                    self.col_widths.insert(nc, w);
                }
            }
        }
        // Merged ranges grow, shrink and move like ranges in formulas; one that shrinks to a single cell is dropped.
        let old = std::mem::take(&mut self.merges);
        for m in old {
            let moved = if by_row { span(m[0], m[2]).map(|(a, b)| [a, m[1], b, m[3]]) } else { span(m[1], m[3]).map(|(a, b)| [m[0], a, m[2], b]) };
            if let Some(n) = moved.filter(|n| n[0] != n[2] || n[1] != n[3]) {
                self.merges.push(n);
            }
        }
        // Conditional formats grow, shrink and move with their range; one whose rows or columns are all deleted goes.
        let old = std::mem::take(&mut self.cond);
        for mut cr in old {
            let moved = if by_row { span(cr.r1, cr.r2).map(|(a, b)| { cr.r1 = a; cr.r2 = b; }) } else { span(cr.c1, cr.c2).map(|(a, b)| { cr.c1 = a; cr.c2 = b; }) };
            if moved.is_some() {
                self.cond.push(cr);
            }
        }
        let old = std::mem::take(&mut self.validations);
        for mut v in old {
            let moved = if by_row { span(v.r1, v.r2).map(|(a, b)| { v.r1 = a; v.r2 = b; }) } else { span(v.c1, v.c2).map(|(a, b)| { v.c1 = a; v.c2 = b; }) };
            if moved.is_some() {
                self.validations.push(v);
            }
        }
        let old = std::mem::take(&mut self.charts);
        for mut ch in old {
            let moved = if by_row { span(ch.r1, ch.r2).map(|(a, b)| { ch.r1 = a; ch.r2 = b; }) } else { span(ch.c1, ch.c2).map(|(a, b)| { ch.c1 = a; ch.c2 = b; }) };
            if moved.is_some() {
                self.charts.push(ch);
            }
        }
    }

    /// Whether row `r` is shown under the sheet's filter (always true without one, and for the header row and the rows above).
    pub fn row_visible(&self, r: u32) -> bool {
        let Some(f) = &self.filter else { return true };
        // Rows below the used range stay shown (new rows can be typed in), as in Excel.
        r <= f.row || r >= self.rows() || f.cols.iter().all(|(c, allowed)| allowed.iter().any(|v| *v == self.shown(r, *c)))
    }

    /// Width of column `c` in characters, when it is not the default.
    pub fn col_width(&self, c: u32) -> Option<f32> {
        self.col_widths.get(&c).copied()
    }
    /// Sets (or with None clears) the width of column `c`; widths are kept between 0.5 and 255 characters, as in Excel.
    pub fn set_col_width(&mut self, c: u32, w: Option<f32>) {
        match w {
            Some(w) if w.is_finite() && w > 0.0 => {
                self.col_widths.insert(c, w.clamp(0.5, 255.0));
            }
            _ => {
                self.col_widths.remove(&c);
            }
        }
    }
    /// Every non-default column width as (column, width), by column.
    pub fn col_width_entries(&self) -> Vec<(u32, f32)> {
        let mut v: Vec<_> = self.col_widths.iter().map(|(&c, &w)| (c, w)).collect();
        v.sort_by_key(|e| e.0);
        v
    }

    pub fn insert_row(&mut self, at: u32) {
        self.shift(true, at, true);
    }

    pub fn delete_row(&mut self, at: u32) {
        self.shift(true, at, false);
    }

    pub fn insert_col(&mut self, at: u32) {
        self.shift(false, at, true);
    }

    pub fn delete_col(&mut self, at: u32) {
        self.shift(false, at, false);
    }

    /// Sorts data rows by a column; row 0 stays in place when `header` is true. Rows are compared by their evaluated values (numbers
    /// before text, text case-insensitively, blanks last in both directions) and move whole: values, formats, and formulas, whose
    /// relative references move with their row. Same rules as Kotlin.
    pub fn sort_by(&mut self, col: u32, asc: bool, header: bool) {
        let n = self.rows();
        let start = if header { 1 } else { 0 };
        if n < start + 2 {
            return;
        }
        let cols = self.cols();
        struct RowData { r: u32, key: Value, raw: Vec<String>, fmt: Vec<Option<CellFmt>> }
        let mut data: Vec<RowData> = (start..n)
            .map(|r| RowData { r, key: self.value(r, col), raw: (0..cols).map(|c| self.raw(r, c)).collect(), fmt: (0..cols).map(|c| self.fmts.get(&(r, c)).copied()).collect() })
            .collect();
        fn blank(v: &Value) -> bool { matches!(v, Value::Text(t) if t.is_empty()) }
        data.sort_by(|a, b| {
            if blank(&a.key) != blank(&b.key) {
                return if blank(&a.key) { Ordering::Greater } else { Ordering::Less };
            }
            let o = match (&a.key, &b.key) {
                (Value::Number(x), Value::Number(y)) => x.partial_cmp(y).unwrap_or(Ordering::Equal),
                (Value::Number(_), _) => Ordering::Less,
                (_, Value::Number(_)) => Ordering::Greater,
                (x, y) => x.display().to_lowercase().cmp(&y.display().to_lowercase()),
            };
            if asc { o } else { o.reverse() }
        });
        self.changed();
        for (i, row) in data.iter().enumerate() {
            let target = start + i as u32;
            let d = target as i64 - row.r as i64;
            for c in 0..cols {
                let v = &row.raw[c as usize];
                if v.is_empty() { self.cells.remove(&(target, c)); } else {
                    let nv = if v.starts_with('=') && d != 0 { crate::refs::offset_rows(v, d) } else { v.clone() };
                    self.cells.insert((target, c), nv);
                }
                match row.fmt[c as usize] { Some(f) => { self.fmts.insert((target, c), f); } None => { self.fmts.remove(&(target, c)); } }
            }
        }
    }

}
