//! A sheet of raw cell strings with lazy formula evaluation.

use crate::parser::{Parser, Val};
use crate::value::{parse_number, Value};
use std::cell::{Cell, RefCell};
use std::cmp::Ordering;
use std::collections::{HashMap, HashSet};

/// Cell appearance: number format (0 General, 1 "0.00", 2 percent, 3 "#,##0", 4 "#,##0.00"), alignment (0 auto, 1 left, 2 centre, 3 right), fill as ARGB (0 = none).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default)]
pub struct CellFmt {
    pub bold: bool,
    pub italic: bool,
    pub align: u8,
    pub num: u8,
    pub fill: u32,
}

impl CellFmt {
    pub fn is_plain(&self) -> bool {
        *self == CellFmt::default()
    }
}

/// A chart over a cell range. `kind`: 0 column, 1 line, 2 pie. With several columns the first one holds the category labels.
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
    // Evaluation cache (see `eval`): memoised formula values, cells being evaluated (cycle detection), warm-up flag and the
    // current nesting depth. Cleared by every change to the cells.
    memo: RefCell<HashMap<(u32, u32), Val>>,
    evaluating: RefCell<HashSet<(u32, u32)>>,
    warm: Cell<bool>,
    depth: Cell<u32>,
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
        let t = self.raw(r, c);
        if let Some(f) = t.strip_prefix('=') {
            if !self.warm.get() && self.depth.get() == 0 {
                self.warm_up();
            }
            if let Some(v) = self.memo.borrow().get(&(r, c)) {
                return v.clone();
            }
            let d = self.depth.get();
            if d >= MAX_DEPTH || self.evaluating.borrow().contains(&(r, c)) {
                return Val::Err("#CIRC!".into());
            }
            self.evaluating.borrow_mut().insert((r, c));
            self.depth.set(d + 1);
            let out = Parser::new(f, self).run();
            self.depth.set(d);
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
    fn warm_up(&self) {
        self.warm.set(true);
        let mut keys: Vec<(u32, u32)> = self.cells.iter().filter(|(_, v)| v.starts_with('=')).map(|(&k, _)| k).collect();
        keys.sort_unstable();
        for (r, c) in keys {
            self.eval(r, c);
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

    fn shift(&mut self, f: impl Fn(u32, u32) -> Option<(u32, u32)>) {
        self.changed();
        let old = std::mem::take(&mut self.cells);
        for ((r, c), v) in old {
            if let Some(k) = f(r, c) {
                self.cells.insert(k, v);
            }
        }
        let old = std::mem::take(&mut self.fmts);
        for ((r, c), v) in old {
            if let Some(k) = f(r, c) {
                self.fmts.insert(k, v);
            }
        }
    }

    pub fn insert_row(&mut self, at: u32) {
        self.shift(|r, c| Some(if r >= at { (r + 1, c) } else { (r, c) }));
    }

    pub fn delete_row(&mut self, at: u32) {
        self.shift(|r, c| if r == at { None } else { Some(if r > at { (r - 1, c) } else { (r, c) }) });
    }

    pub fn insert_col(&mut self, at: u32) {
        self.shift(|r, c| Some(if c >= at { (r, c + 1) } else { (r, c) }));
    }

    pub fn delete_col(&mut self, at: u32) {
        self.shift(|r, c| if c == at { None } else { Some(if c > at { (r, c - 1) } else { (r, c) }) });
    }

    /// Sorts data rows by a column; row 0 stays in place when `header` is true. Numbers compare numerically, other text case-insensitively.
    pub fn sort_by(&mut self, col: u32, asc: bool, header: bool) {
        let n = self.rows();
        let start = if header { 1 } else { 0 };
        let cols = self.cols();
        let mut data: Vec<Vec<String>> = (start..n).map(|r| (0..cols).map(|c| self.raw(r, c)).collect()).collect();
        data.sort_by(|a, b| {
            let x = a.get(col as usize).cloned().unwrap_or_default();
            let y = b.get(col as usize).cloned().unwrap_or_default();
            let o = match (parse_number(&x), parse_number(&y)) {
                (Some(p), Some(q)) => p.partial_cmp(&q).unwrap_or(Ordering::Equal),
                _ => x.to_lowercase().cmp(&y.to_lowercase()),
            };
            if asc { o } else { o.reverse() }
        });
        for (i, vals) in data.iter().enumerate() {
            for (c, v) in vals.iter().enumerate() {
                self.set(start + i as u32, c as u32, v);
            }
        }
    }
}
