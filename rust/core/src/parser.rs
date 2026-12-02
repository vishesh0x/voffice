//! Formula parser + evaluator (port of the Kotlin `Parser`). Evaluation is eager: IF evaluates every argument.

use crate::numfmt;
use crate::refs::parse_ref;
use crate::sheet::Sheet;
use crate::value::{parse_number, Value};
use std::cmp::Ordering;

#[derive(Clone, Debug)]
pub(crate) enum Val {
    Num(f64),
    Text(String),
    Bool(bool),
    Err(String),
    /// A reference to an empty cell: 0 in arithmetic, "" in text, equal to both in comparisons (as in Excel).
    Blank,
    /// A range argument with its shape (rows x cols, row by row); None is an empty cell.
    Grid(Grid),
}

#[derive(Clone, Debug)]
pub(crate) struct Grid {
    pub(crate) rows: usize,
    pub(crate) cols: usize,
    pub(crate) cells: Vec<Option<Val>>,
}

impl Grid {
    pub(crate) fn at(&self, r: usize, c: usize) -> &Option<Val> {
        &self.cells[r * self.cols + c]
    }
    pub(crate) fn is_line(&self) -> bool {
        self.rows == 1 || self.cols == 1
    }
}

const MAX_RANGE: u64 = 4_000_000;

impl Val {
    pub(crate) fn into_value(self) -> Value {
        match self {
            Val::Num(n) => Value::Number(n),
            Val::Text(t) => Value::Text(t),
            Val::Bool(b) => Value::Bool(b),
            Val::Err(e) => Value::Error(e),
            Val::Grid(_) => Value::Error("#VALUE!".into()),
            Val::Blank => Value::Number(0.0),
        }
    }
}

pub(crate) type R<T> = Result<T, String>;
const MAX_NESTING: u32 = 200;

fn err<T>(code: &str) -> R<T> {
    Err(code.to_string())
}

pub(crate) struct Parser<'a> {
    s: Vec<char>,
    i: usize,
    nest: u32,
    sheet: &'a Sheet,
    book: Option<&'a [Sheet]>,
}

impl<'a> Parser<'a> {
    pub(crate) fn new(src: &str, sheet: &'a Sheet, book: Option<&'a [Sheet]>) -> Self {
        Parser { s: src.chars().collect(), i: 0, nest: 0, sheet, book }
    }

    /// A reference after "Sheet!": a cell or a range on that sheet of the workbook (#REF! when there is no such sheet).
    fn sheet_ref(&mut self, name: &str) -> R<Val> {
        let st = self.i;
        while self.i < self.s.len() && (self.s[self.i].is_alphanumeric() || self.s[self.i] == '$') {
            self.i += 1;
        }
        let a: String = self.s[st..self.i].iter().collect();
        let low = name.to_lowercase();
        let Some(target) = self.book.and_then(|b| b.iter().find(|s| s.name.to_lowercase() == low)) else { return err("#REF!") };
        if self.peek(&[":"]).is_some() {
            self.i += 1;
            let st2 = self.i;
            while self.i < self.s.len() && (self.s[self.i].is_alphanumeric() || self.s[self.i] == '$') {
                self.i += 1;
            }
            let b: String = self.s[st2..self.i].iter().collect();
            return self.range_on(&a, &b, target);
        }
        let Some((r, c)) = parse_ref(&a) else { return err("#REF!") };
        Ok(if target.raw(r, c).is_empty() { Val::Blank } else { target.eval_in(r, c, self.book) })
    }

    pub(crate) fn run(&mut self) -> R<Val> {
        let v = self.cmp()?;
        self.ws();
        if self.i < self.s.len() {
            return err("#ERR!");
        }
        match v {
            Val::Grid(_) => err("#VALUE!"),
            Val::Blank => Ok(Val::Num(0.0)),
            v => Ok(v),
        }
    }

    fn ws(&mut self) {
        while self.i < self.s.len() && self.s[self.i] == ' ' {
            self.i += 1;
        }
    }

    fn starts(&self, op: &str) -> bool {
        op.chars().enumerate().all(|(k, c)| self.s.get(self.i + k) == Some(&c))
    }

    fn peek(&mut self, ops: &[&'static str]) -> Option<&'static str> {
        self.ws();
        ops.iter().copied().find(|op| self.starts(op))
    }

    pub(crate) fn num(v: &Val) -> R<f64> {
        match v {
            Val::Num(n) => Ok(*n),
            Val::Bool(b) => Ok(if *b { 1.0 } else { 0.0 }),
            Val::Text(t) => {
                if t.is_empty() {
                    Ok(0.0)
                } else {
                    parse_number(t).ok_or_else(|| "#VALUE!".to_string())
                }
            }
            Val::Err(c) => Err(c.clone()),
            Val::Grid(_) => err("#VALUE!"),
            Val::Blank => Ok(0.0),
        }
    }

    pub(crate) fn text(v: &Val) -> R<String> {
        match v {
            Val::Err(c) => Err(c.clone()),
            Val::Num(n) => Ok(numfmt::fmt(*n)),
            Val::Bool(b) => Ok(if *b { "TRUE" } else { "FALSE" }.to_string()),
            Val::Text(t) => Ok(t.clone()),
            Val::Grid(_) => err("#VALUE!"),
            Val::Blank => Ok(String::new()),
        }
    }


    fn cmp(&mut self) -> R<Val> {
        let mut l = self.cat()?;
        loop {
            let Some(op) = self.peek(&["<>", "<=", ">=", "=", "<", ">"]) else { return Ok(l) };
            self.i += op.len();
            let r = self.cat()?;
            // An empty cell is 0 next to a number, FALSE next to TRUE / FALSE and "" next to text. Same as Kotlin.
            let side = |v: &Val, o: &Val| -> Val {
                match (v, o) {
                    (Val::Blank, Val::Num(_)) => Val::Num(0.0),
                    (Val::Blank, Val::Bool(_)) => Val::Bool(false),
                    (Val::Blank, _) => Val::Text(String::new()),
                    _ => v.clone(),
                }
            };
            let (a, b) = (side(&l, &r), side(&r, &l));
            let c = match (&a, &b) {
                (Val::Num(x), Val::Num(y)) => x.partial_cmp(y).unwrap_or(Ordering::Equal),
                (Val::Bool(x), Val::Bool(y)) => x.cmp(y),
                _ => Self::text(&a)?.to_lowercase().cmp(&Self::text(&b)?.to_lowercase()),
            };
            l = Val::Bool(match op {
                "=" => c == Ordering::Equal,
                "<>" => c != Ordering::Equal,
                "<" => c == Ordering::Less,
                ">" => c == Ordering::Greater,
                "<=" => c != Ordering::Greater,
                _ => c != Ordering::Less,
            });
        }
    }

    fn cat(&mut self) -> R<Val> {
        let mut l = self.add()?;
        while self.peek(&["&"]).is_some() {
            self.i += 1;
            let r = self.add()?;
            l = Val::Text(Self::text(&l)? + &Self::text(&r)?);
        }
        Ok(l)
    }

    fn add(&mut self) -> R<Val> {
        let mut l = self.mul()?;
        loop {
            let Some(op) = self.peek(&["+", "-"]) else { return Ok(l) };
            self.i += 1;
            let r = self.mul()?;
            let (a, b) = (Self::num(&l)?, Self::num(&r)?);
            l = Val::Num(if op == "+" { a + b } else { a - b });
        }
    }

    fn mul(&mut self) -> R<Val> {
        let mut l = self.pow()?;
        loop {
            let Some(op) = self.peek(&["*", "/"]) else { return Ok(l) };
            self.i += 1;
            let r = self.pow()?;
            l = if op == "*" {
                Val::Num(Self::num(&l)? * Self::num(&r)?)
            } else {
                let d = Self::num(&r)?;
                if d == 0.0 {
                    return err("#DIV/0!");
                }
                Val::Num(Self::num(&l)? / d)
            };
        }
    }

    fn pow(&mut self) -> R<Val> {
        let mut l = self.unary()?;
        while self.peek(&["^"]).is_some() {
            self.i += 1;
            let r = self.unary()?;
            l = Val::Num(Self::num(&l)?.powf(Self::num(&r)?));
        }
        Ok(l)
    }

    fn unary(&mut self) -> R<Val> {
        self.ws();
        if self.peek(&["-"]).is_some() {
            self.i += 1;
            self.enter()?;
            let v = self.unary();
            self.nest -= 1;
            return Ok(Val::Num(-Self::num(&v?)?));
        }
        if self.peek(&["+"]).is_some() {
            self.i += 1;
            self.enter()?;
            let v = self.unary();
            self.nest -= 1;
            return v;
        }
        self.prim()
    }

    fn enter(&mut self) -> R<()> {
        self.nest += 1;
        if self.nest > MAX_NESTING {
            self.nest -= 1;
            return err("#ERR!");
        }
        Ok(())
    }

    fn prim(&mut self) -> R<Val> {
        self.ws();
        let Some(&ch) = self.s.get(self.i) else { return err("#ERR!") };
        if ch == '(' {
            self.i += 1;
            self.enter()?;
            let v = self.cmp();
            self.nest -= 1;
            let v = v?;
            self.ws();
            if self.peek(&[")"]).is_none() {
                return err("#ERR!");
            }
            self.i += 1;
            return Ok(v);
        }
        if ch == '"' {
            let Some(rel) = self.s[self.i + 1..].iter().position(|&c| c == '"') else { return err("#ERR!") };
            let j = self.i + 1 + rel;
            let t: String = self.s[self.i + 1..j].iter().collect();
            self.i = j + 1;
            return Ok(Val::Text(t));
        }
        if ch.is_ascii_digit() || ch == '.' {
            let st = self.i;
            while self.i < self.s.len() && (self.s[self.i].is_ascii_digit() || self.s[self.i] == '.') {
                self.i += 1;
            }
            if self.i < self.s.len() && (self.s[self.i] == 'e' || self.s[self.i] == 'E') && self.i + 1 < self.s.len() && (self.s[self.i + 1].is_ascii_digit() || self.s[self.i + 1] == '-') {
                self.i += 2;
                while self.i < self.s.len() && self.s[self.i].is_ascii_digit() {
                    self.i += 1;
                }
            }
            let t: String = self.s[st..self.i].iter().collect();
            return t.parse::<f64>().map(Val::Num).or_else(|_| err("#ERR!"));
        }
        if ch == '\'' {
            // 'Sheet name'!A1
            let mut name = String::new();
            self.i += 1;
            loop {
                let Some(&c) = self.s.get(self.i) else { return err("#ERR!") };
                if c == '\'' {
                    if self.s.get(self.i + 1) == Some(&'\'') {
                        name.push('\'');
                        self.i += 2;
                        continue;
                    }
                    self.i += 1;
                    break;
                }
                name.push(c);
                self.i += 1;
            }
            if self.s.get(self.i) != Some(&'!') {
                return err("#ERR!");
            }
            self.i += 1;
            return self.sheet_ref(&name);
        }
        if ch.is_alphabetic() || ch == '$' {
            let st = self.i;
            while self.i < self.s.len() && (self.s[self.i].is_alphanumeric() || matches!(self.s[self.i], '$' | '_' | '.')) {
                self.i += 1;
            }
            let word: String = self.s[st..self.i].iter().collect();
            if self.s.get(self.i) == Some(&'!') {
                self.i += 1;
                return self.sheet_ref(&word);
            }
            if self.peek(&["("]).is_some() {
                self.i += 1;
                self.enter()?;
                let v = self.call(&word.to_uppercase());
                self.nest -= 1;
                return v;
            }
            if self.peek(&[":"]).is_some() {
                self.i += 1;
                let st2 = self.i;
                while self.i < self.s.len() && (self.s[self.i].is_alphanumeric() || self.s[self.i] == '$') {
                    self.i += 1;
                }
                let b: String = self.s[st2..self.i].iter().collect();
                return self.range(&word, &b);
            }
            let up = word.to_uppercase();
            if up == "TRUE" {
                return Ok(Val::Bool(true));
            }
            if up == "FALSE" {
                return Ok(Val::Bool(false));
            }
            let Some((r, c)) = parse_ref(&word) else { return err("#NAME?") };
            return Ok(if self.sheet.raw(r, c).is_empty() { Val::Blank } else { self.sheet.eval_in(r, c, self.book) });
        }
        err("#ERR!")
    }

    fn range(&self, a: &str, b: &str) -> R<Val> {
        self.range_on(a, b, self.sheet)
    }

    fn range_on(&self, a: &str, b: &str, on: &Sheet) -> R<Val> {
        let (r1, c1) = parse_ref(a).ok_or_else(|| "#REF!".to_string())?;
        let (r2, c2) = parse_ref(b).ok_or_else(|| "#REF!".to_string())?;
        let rows = (r1.max(r2) - r1.min(r2) + 1) as usize;
        let cols = (c1.max(c2) - c1.min(c2) + 1) as usize;
        if rows as u64 * cols as u64 > MAX_RANGE {
            return err("#REF!");
        }
        let mut cells = Vec::with_capacity(rows * cols);
        for r in r1.min(r2)..=r1.max(r2) {
            for c in c1.min(c2)..=c1.max(c2) {
                cells.push(if on.raw(r, c).is_empty() { None } else { Some(on.eval_in(r, c, self.book)) });
            }
        }
        Ok(Val::Grid(Grid { rows, cols, cells }))
    }

    /// After an error inside an argument, moves to the end of that argument (the next top-level "," / ";" / ")") from its `start`.
    fn skip_arg(&mut self, start: usize) {
        self.i = start;
        let mut depth = 0;
        while self.i < self.s.len() {
            let ch = self.s[self.i];
            if ch == '"' {
                match self.s[self.i + 1..].iter().position(|&c| c == '"') {
                    Some(rel) => self.i += rel + 2,
                    None => self.i = self.s.len(),
                }
                continue;
            }
            if ch == '(' {
                depth += 1;
            } else if ch == ')' {
                if depth == 0 {
                    return;
                }
                depth -= 1;
            } else if (ch == ',' || ch == ';') && depth == 0 {
                return;
            }
            self.i += 1;
        }
    }

    fn call(&mut self, name: &str) -> R<Val> {
        let mut args: Vec<Val> = Vec::new();
        self.ws();
        if self.peek(&[")"]).is_some() {
            self.i += 1;
        } else {
            loop {
                // An error in one argument is that argument's value (IF / IFERROR / ISERROR can use it); a syntax error stays fatal.
                let start = self.i;
                match self.cmp() {
                    Ok(v) => args.push(v),
                    Err(c) if c == "#ERR!" => return Err(c),
                    Err(c) => {
                        self.skip_arg(start);
                        args.push(Val::Err(c));
                    }
                }
                self.ws();
                let Some(op) = self.peek(&[",", ";", ")"]) else { return err("#ERR!") };
                self.i += 1;
                if op == ")" {
                    break;
                }
            }
        }
        crate::funcs::call(name, &args)
    }
}
