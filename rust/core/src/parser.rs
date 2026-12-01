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
    List(Vec<Val>),
}

impl Val {
    pub(crate) fn into_value(self) -> Value {
        match self {
            Val::Num(n) => Value::Number(n),
            Val::Text(t) => Value::Text(t),
            Val::Bool(b) => Value::Bool(b),
            Val::Err(e) => Value::Error(e),
            Val::List(_) => Value::Error("#VALUE!".into()),
        }
    }
}

type R<T> = Result<T, String>;
const MAX_NESTING: u32 = 200;

fn err<T>(code: &str) -> R<T> {
    Err(code.to_string())
}

pub(crate) struct Parser<'a> {
    s: Vec<char>,
    i: usize,
    nest: u32,
    sheet: &'a Sheet,
}

impl<'a> Parser<'a> {
    pub(crate) fn new(src: &str, sheet: &'a Sheet) -> Self {
        Parser { s: src.chars().collect(), i: 0, nest: 0, sheet }
    }

    pub(crate) fn run(&mut self) -> R<Val> {
        let v = self.cmp()?;
        self.ws();
        if self.i < self.s.len() {
            return err("#ERR!");
        }
        Ok(v)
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

    fn num(v: &Val) -> R<f64> {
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
            Val::List(_) => err("#VALUE!"),
        }
    }

    fn text(v: &Val) -> R<String> {
        match v {
            Val::Err(c) => Err(c.clone()),
            Val::Num(n) => Ok(numfmt::fmt(*n)),
            Val::Bool(b) => Ok(if *b { "TRUE" } else { "FALSE" }.to_string()),
            Val::Text(t) => Ok(t.clone()),
            Val::List(_) => err("#VALUE!"),
        }
    }

    fn truthy(v: &Val) -> bool {
        matches!(v, Val::Bool(true)) || matches!(v, Val::Num(n) if *n != 0.0)
    }

    fn cmp(&mut self) -> R<Val> {
        let mut l = self.cat()?;
        loop {
            let Some(op) = self.peek(&["<>", "<=", ">=", "=", "<", ">"]) else { return Ok(l) };
            self.i += op.len();
            let r = self.cat()?;
            let c = match (&l, &r) {
                (Val::Num(a), Val::Num(b)) => a.partial_cmp(b).unwrap_or(Ordering::Equal),
                _ => Self::text(&l)?.to_lowercase().cmp(&Self::text(&r)?.to_lowercase()),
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
        if ch.is_alphabetic() || ch == '$' {
            let st = self.i;
            while self.i < self.s.len() && (self.s[self.i].is_alphanumeric() || matches!(self.s[self.i], '$' | '_' | '.')) {
                self.i += 1;
            }
            let word: String = self.s[st..self.i].iter().collect();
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
            return Ok(match self.sheet.eval(r, c) {
                Val::Text(t) if t.is_empty() => Val::Num(0.0),
                v => v,
            });
        }
        err("#ERR!")
    }

    fn range(&self, a: &str, b: &str) -> R<Val> {
        let (r1, c1) = parse_ref(a).ok_or_else(|| "#REF!".to_string())?;
        let (r2, c2) = parse_ref(b).ok_or_else(|| "#REF!".to_string())?;
        let mut out = Vec::new();
        for r in r1.min(r2)..=r1.max(r2) {
            for c in c1.min(c2)..=c1.max(c2) {
                if !self.sheet.raw(r, c).is_empty() {
                    out.push(self.sheet.eval(r, c));
                }
            }
        }
        Ok(Val::List(out))
    }

    fn call(&mut self, name: &str) -> R<Val> {
        let mut args: Vec<Val> = Vec::new();
        self.ws();
        if self.peek(&[")"]).is_some() {
            self.i += 1;
        } else {
            loop {
                args.push(self.cmp()?);
                self.ws();
                let Some(op) = self.peek(&[",", ";", ")"]) else { return err("#ERR!") };
                self.i += 1;
                if op == ")" {
                    break;
                }
            }
        }
        let flat = || -> Vec<Val> {
            let mut o = Vec::new();
            for a in &args {
                match a {
                    Val::List(l) => o.extend(l.iter().cloned()),
                    x => o.push(x.clone()),
                }
            }
            o
        };
        let nums = || -> R<Vec<f64>> {
            let mut o = Vec::new();
            for v in flat() {
                match v {
                    Val::Num(n) => o.push(n),
                    Val::Err(c) => return Err(c),
                    _ => {}
                }
            }
            Ok(o)
        };
        let arg = |k: usize| -> R<&Val> { args.get(k).ok_or_else(|| "#ERR!".to_string()) };
        Ok(match name {
            "SUM" => Val::Num(nums()?.iter().sum()),
            "PRODUCT" => Val::Num(nums()?.iter().product()),
            "AVERAGE" | "AVG" => {
                let n = nums()?;
                if n.is_empty() {
                    return err("#DIV/0!");
                }
                Val::Num(n.iter().sum::<f64>() / n.len() as f64)
            }
            "MIN" => Val::Num(nums()?.into_iter().reduce(f64::min).unwrap_or(0.0)),
            "MAX" => Val::Num(nums()?.into_iter().reduce(f64::max).unwrap_or(0.0)),
            "COUNT" => Val::Num(nums()?.len() as f64),
            "COUNTA" => Val::Num(flat().len() as f64),
            "ABS" => Val::Num(Self::num(arg(0)?)?.abs()),
            "SQRT" => {
                let n = Self::num(arg(0)?)?;
                if n < 0.0 {
                    return err("#NUM!");
                }
                Val::Num(n.sqrt())
            }
            "ROUND" => {
                let x = Self::num(arg(0)?)?;
                let d = if args.len() > 1 { Self::num(arg(1)?)? as i32 } else { 0 };
                let m = 10f64.powf(d as f64);
                let scaled = x * m;
                if scaled.is_nan() {
                    return err("#ERR!");
                }
                let r = (scaled + 0.5).floor().clamp(i32::MIN as f64, i32::MAX as f64); // Kotlin roundToInt: ties toward +inf, saturating
                Val::Num(r / m)
            }
            "POWER" => Val::Num(Self::num(arg(0)?)?.powf(Self::num(arg(1)?)?)),
            "MOD" => Val::Num(Self::num(arg(0)?)? % Self::num(arg(1)?)?),
            "IF" => {
                let c = arg(0)?;
                let t = match c {
                    Val::Bool(b) => *b,
                    other => Self::num(other)? != 0.0,
                };
                let (a, b) = (arg(1)?.clone(), args.get(2).cloned().unwrap_or(Val::Bool(false)));
                if t { a } else { b }
            }
            "AND" => Val::Bool(flat().iter().all(Self::truthy)),
            "OR" => Val::Bool(flat().iter().any(Self::truthy)),
            "NOT" => Val::Bool(!Self::truthy(arg(0)?)),
            "LEN" => Val::Num(Self::text(arg(0)?)?.encode_utf16().count() as f64),
            "UPPER" => Val::Text(Self::text(arg(0)?)?.to_uppercase()),
            "LOWER" => Val::Text(Self::text(arg(0)?)?.to_lowercase()),
            "CONCAT" | "CONCATENATE" => {
                let mut s = String::new();
                for v in flat() {
                    s.push_str(&Self::text(&v)?);
                }
                Val::Text(s)
            }
            _ => return err("#NAME?"),
        })
    }
}
