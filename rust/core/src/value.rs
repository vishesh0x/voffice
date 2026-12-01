//! Public cell value type and number parsing shared by the engine.

/// An evaluated cell.
#[derive(Debug, Clone, PartialEq)]
pub enum Value {
    Number(f64),
    Text(String),
    Bool(bool),
    /// Error code such as "#DIV/0!", "#NAME?", "#VALUE!", "#REF!", "#NUM!", "#CIRC!", "#ERR!".
    Error(String),
}

impl Value {
    /// Text as shown in a grid cell with "General" format.
    pub fn display(&self) -> String {
        match self {
            Value::Number(n) => crate::numfmt::fmt(*n),
            Value::Text(t) => t.clone(),
            Value::Bool(b) => if *b { "TRUE" } else { "FALSE" }.to_string(),
            Value::Error(e) => e.clone(),
        }
    }
}

/// Parses a number like the Kotlin `toDoubleOrNull`, minus the quirks of Java's parser (hex floats and a trailing `f`/`d` suffix are not accepted).
pub fn parse_number(s: &str) -> Option<f64> {
    let t = s.trim();
    match t {
        "" => return None,
        "NaN" => return Some(f64::NAN),
        "Infinity" | "+Infinity" => return Some(f64::INFINITY),
        "-Infinity" => return Some(f64::NEG_INFINITY),
        _ => {}
    }
    if !t.chars().all(|c| matches!(c, '0'..='9' | '+' | '-' | '.' | 'e' | 'E')) {
        return None;
    }
    t.parse::<f64>().ok()
}
